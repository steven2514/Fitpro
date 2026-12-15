package com.proyecto.fitpro.tenant;

import tools.jackson.databind.ObjectMapper;
import com.proyecto.fitpro.model.Cliente;
import com.proyecto.fitpro.model.Ejercicio;
import com.proyecto.fitpro.model.Rutina;
import com.proyecto.fitpro.repository.ClienteRepository;
import com.proyecto.fitpro.repository.EjercicioRepository;
import com.proyecto.fitpro.repository.RutinaRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import com.proyecto.fitpro.MySqlTestImage;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.proyecto.fitpro.tenant.TenantMembership.Role.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers
@ActiveProfiles("prod")
@SpringBootTest(properties = {
    "spring.flyway.enabled=true",
    "spring.config.import=optional:classpath:/workouts-it-inexistente.properties"
})
@AutoConfigureMockMvc
class TenantWorkoutsIT {

    @Container
    private static final MySQLContainer MYSQL = new MySQLContainer(MySqlTestImage.name())
        .withDatabaseName("fortiva_workouts")
        .withUsername("fortiva_test")
        .withPassword(UUID.randomUUID().toString())
        .withUrlParam("sslMode", "DISABLED")
        .withUrlParam("allowPublicKeyRetrieval", "true");

    private static final String AUTH = "/api/v1/auth";
    private static final String WORKOUTS = "/api/v1/workouts";
    private static final String PASSWORD = "clave-ficticia-rutinas";

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
    }

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private TenantRepository tenants;
    @Autowired private GlobalIdentityRepository identities;
    @Autowired private TenantMembershipRepository memberships;
    @Autowired private ClienteRepository legacyClients;
    @Autowired private RutinaRepository legacyWorkouts;
    @Autowired private EjercicioRepository legacyExercises;
    @Autowired private PasswordEncoder encoder;
    @Autowired private JdbcTemplate jdbc;

    private Tenant north;
    private Tenant south;
    private MockHttpSession northStaff;
    private MockHttpSession southStaff;

    @BeforeEach
    void twoGyms() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        north = tenants.saveAndFlush(new Tenant("Gimnasio Norte", "norte-" + suffix, ZoneId.of("America/Bogota")));
        south = tenants.saveAndFlush(new Tenant("Gimnasio Sur", "sur-" + suffix, ZoneId.of("America/Lima")));
        northStaff = login(identity(north, GYM_OWNER), north);
        southStaff = login(identity(south, GYM_ADMIN), south);
    }

    @Test
    void propietariosYAdministradoresGestionanRutinasYSusEjerciciosDentroDelGimnasio() throws Exception {
        int northClient = client(northStaff, identity(north, MEMBER));
        int southClient = client(southStaff, identity(south, MEMBER));
        int own = createWorkout(northStaff, northClient, "Fuerza Norte");
        int foreign = createWorkout(southStaff, southClient, "Fuerza Sur");
        int other = createWorkout(northStaff, northClient, "Movilidad");
        int reps = createExercise(northStaff, own);
        int foreignExercise = createExercise(southStaff, foreign);

        mvc.perform(get(WORKOUTS).session(northStaff).param("size", "1")).andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(2)).andExpect(jsonPath("$.items[0].id").value(other));
        mvc.perform(get(workout(foreign)).session(northStaff)).andExpect(status().isNotFound());
        write(post(WORKOUTS), northStaff, Map.of("clienteId", southClient, "tenantId", south.getId(),
            "rutina", Map.of("nombre", "Rutina cruzada"))).andExpect(status().isNotFound());
        write(put(workout(foreign)), northStaff, Map.of("nombre", "Cruce")).andExpect(status().isNotFound());
        write(delete(workout(foreign)), northStaff, Map.of()).andExpect(status().isNotFound());
        write(post(exercises(foreign)), northStaff, exercise("Cruce", 3)).andExpect(status().isNotFound());
        write(put(exercises(own) + "/" + foreignExercise), northStaff, exercise("Cruce", 3))
            .andExpect(status().isNotFound());
        write(delete(exercises(other) + "/" + reps), northStaff, Map.of()).andExpect(status().isNotFound());

        write(put(workout(own)), northStaff, Map.of("nombre", "Fuerza editada", "objetivo", "Técnica", "nivel", "Inicial",
                "clienteId", southClient, "tenantId", south.getId()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.clienteId").value(northClient))
            .andExpect(jsonPath("$.objetivo").value("Técnica"));
        write(put(exercises(own) + "/" + reps), northStaff, exercise("Sentadilla editada", 4))
            .andExpect(status().isOk()).andExpect(jsonPath("$.series").value(4))
            .andExpect(jsonPath("$.repeticiones").value(10)).andExpect(jsonPath("$.descansoSegundos").value(45))
            .andExpect(jsonPath("$.instrucciones").value("Mantén una postura neutra"));
        write(post(exercises(own)), northStaff, exercise("Inválido", 0)).andExpect(status().isBadRequest());
        write(delete(exercises(own) + "/" + reps), northStaff, Map.of()).andExpect(status().isNoContent());
        int remaining = createExercise(northStaff, own);
        write(delete(workout(own)), northStaff, Map.of()).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ejercicio WHERE idEjercicio = ?", Integer.class, remaining))
            .isZero();
        mvc.perform(get(exercises(foreign) + "/" + foreignExercise).session(southStaff)).andExpect(status().isOk());
    }

    @Test
    void entrenadoresSoloPersonalizanRutinasPropiasDeAlumnosAutorizadosEnElMomento() throws Exception {
        GlobalIdentity coach = identity(north, TRAINER);
        GlobalIdentity secondCoach = identity(north, TRAINER);
        int trainer = trainer(northStaff, coach);
        int otherTrainer = trainer(northStaff, secondCoach);
        GlobalIdentity student = identity(north, MEMBER);
        int client = client(northStaff, student);
        int unassigned = client(northStaff, identity(north, MEMBER));
        int foreignTrainer = trainer(southStaff, identity(south, TRAINER));
        int plan = created(write(post("/api/v1/plans"), northStaff, Map.of(
            "nombre", "Plan con clases", "precioContrato", 1000, "duracionDias", 30, "incluyeClases", true)));
        created(write(post("/api/v1/subscriptions"), northStaff, Map.of("clienteId", client, "planId", plan)));
        int classId = enroll(northStaff, trainer, client);
        enroll(northStaff, otherTrainer, client);

        var coachSession = login(coach, north);
        var otherSession = login(secondCoach, north);
        write(post(WORKOUTS), coachSession, Map.of("clienteId", unassigned, "rutina", Map.of("nombre", "No autorizado")))
            .andExpect(status().isNotFound());
        write(post(WORKOUTS), coachSession, Map.of("clienteId", client, "entrenadorId", otherTrainer,
            "rutina", Map.of("nombre", "Suplantación"))).andExpect(status().isForbidden());
        write(post(WORKOUTS), northStaff, Map.of("clienteId", client, "entrenadorId", foreignTrainer,
            "rutina", Map.of("nombre", "Otro gimnasio"))).andExpect(status().isNotFound());
        int routine = createWorkout(coachSession, client, "Rutina de clase");
        int id = createExercise(coachSession, routine);
        write(put(exercises(routine) + "/" + id), coachSession, exercise("Ajuste individual", 5))
            .andExpect(status().isOk());
        mvc.perform(get(workout(routine)).session(coachSession)).andExpect(status().isOk())
            .andExpect(jsonPath("$.entrenadorId").value(trainer));
        write(put(workout(routine)), otherSession, Map.of("nombre", "Otro entrenador")).andExpect(status().isNotFound());

        write(delete("/api/v1/classes/" + classId + "/enrollments/" + client), northStaff, Map.of())
            .andExpect(status().isNoContent());
        mvc.perform(get(WORKOUTS).session(coachSession)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get(exercises(routine)).session(coachSession)).andExpect(status().isNotFound());
        write(put(exercises(routine) + "/" + id), coachSession, exercise("Sin autorización", 2))
            .andExpect(status().isNotFound());
        mvc.perform(get(exercises(routine)).session(login(student, north))).andExpect(status().isOk())
            .andExpect(jsonPath("$.items[0].series").value(5));
    }

    @Test
    void sociosVenSusEjerciciosPeroNoLosDeOtrosNiPuedenModificarlos() throws Exception {
        GlobalIdentity member = identity(north, MEMBER);
        int ownClient = client(northStaff, member);
        int peer = client(northStaff, identity(north, MEMBER));
        int own = createWorkout(northStaff, ownClient, "Mi rutina");
        int other = createWorkout(northStaff, peer, "Otra rutina");
        int ownExercise = createExercise(northStaff, own);
        int peerExercise = createExercise(northStaff, other);
        var memberSession = login(member, north);

        mvc.perform(get(WORKOUTS).session(memberSession)).andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].id").value(own));
        mvc.perform(get(WORKOUTS).session(memberSession).param("clienteId", Integer.toString(peer)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get(exercises(other)).session(memberSession)).andExpect(status().isNotFound());
        mvc.perform(get(exercises(own) + "/" + peerExercise).session(memberSession)).andExpect(status().isNotFound());
        mvc.perform(get(exercises(own) + "/" + ownExercise).session(memberSession)).andExpect(status().isOk());
        write(put(exercises(own) + "/" + ownExercise), memberSession, exercise("No autorizado", 3))
            .andExpect(status().isForbidden());
        write(delete(workout(own)), memberSession, Map.of()).andExpect(status().isForbidden());
    }

    @Test
    void catalogoAisladoConservaCopiasEnRutinasYRespetaElOrden() throws Exception {
        String catalog = WORKOUTS + "/catalog";
        Map<String, Object> data = Map.of("nombre", "Sentadilla frontal", "grupoMuscular", "Piernas",
            "descripcion", "Con carga anterior", "instrucciones", "Mantén el tronco vertical");
        int template = created(write(post(catalog), northStaff, data));
        int foreign = created(write(post(catalog), southStaff, data));
        mvc.perform(get(catalog).session(northStaff).param("q", "carga").param("grupo", "piernas").param("size", "1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].id").value(template));
        mvc.perform(get(catalog + "/" + foreign).session(northStaff)).andExpect(status().isNotFound());
        write(put(catalog + "/" + foreign), northStaff, data).andExpect(status().isNotFound());
        write(delete(catalog + "/" + foreign), northStaff, Map.of()).andExpect(status().isNotFound());

        var student = identity(north, MEMBER);
        int workout = createWorkout(northStaff, client(northStaff, student), "Fuerza en casa");
        var copy = Map.of("nombre", "Nombre de formulario", "series", 4, "repeticiones", 10, "descansoSegundos", 45,
            "orden", 2, "catalogoId", template);
        int item = created(write(post(exercises(workout)), northStaff, copy));
        write(post(exercises(workout)), northStaff, Map.of("nombre", "Ajeno", "series", 3, "repeticiones", 10,
            "descansoSegundos", 45, "catalogoId", foreign)).andExpect(status().isNotFound());
        int first = created(write(post(exercises(workout)), northStaff, Map.of("nombre", "Preparación", "series", 1,
            "repeticiones", 8, "descansoSegundos", 30, "orden", 1)));
        write(delete(catalog + "/" + template), northStaff, Map.of()).andExpect(status().isNoContent());
        var memberSession = login(student, north);
        mvc.perform(get(exercises(workout)).session(memberSession))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(first))
            .andExpect(jsonPath("$.items[1].id").value(item)).andExpect(jsonPath("$.items[1].nombre").value("Sentadilla frontal"))
            .andExpect(jsonPath("$.items[1].grupoMuscular").value("Piernas"))
            .andExpect(jsonPath("$.items[1].instrucciones").value("Mantén el tronco vertical"));
        mvc.perform(get(catalog).session(memberSession)).andExpect(status().isForbidden());
        mvc.perform(get(WORKOUTS).session(memberSession).param("q", "fuerza"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1));
    }

    @Test
    void entrenadoresPuedenConsultarCatalogoSinAdministrarlo() throws Exception {
        var coach = identity(north, TRAINER);
        var coachSession = login(coach, north);
        mvc.perform(get(WORKOUTS + "/catalog").session(coachSession)).andExpect(status().isOk());
        write(post(WORKOUTS + "/catalog"), coachSession, Map.of("nombre", "Remo", "grupoMuscular", "Espalda"))
            .andExpect(status().isForbidden());
    }

    @Test
    void elLegadoConservaSusRutinasYMySQLImpideVincularlasFueraDelAmbito() throws Exception {
        int northClient = client(northStaff, identity(north, MEMBER));
        int southTrainer = trainer(southStaff, identity(south, TRAINER));
        int scoped = createWorkout(northStaff, northClient, "RutinaReservada");
        int scopedExercise = createExercise(northStaff, scoped);
        var legacyClient = new Cliente();
        legacyClient.setNombre("Cliente");
        legacyClient.setApellido("Histórico");
        legacyClients.saveAndFlush(legacyClient);
        var historical = new Rutina();
        historical.setNombre("RutinaHistorica");
        historical.setCliente(legacyClient);
        int oldWorkout = legacyWorkouts.saveAndFlush(historical).getIdRutina();
        var exercise = new Ejercicio();
        exercise.setNombre("Ejercicio histórico");
        exercise.setRutina(historical);
        int oldExercise = legacyExercises.saveAndFlush(exercise).getIdEjercicio();

        assertThatThrownBy(() -> jdbc.update("INSERT INTO rutina (nombre,idCliente) VALUES ('Cruce',?)", northClient))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO rutina (nombre,tenant_id,idCliente) VALUES ('Cruce',?,?)",
            north.getId(), legacyClient.getIdCliente())).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE rutina SET Entrenador_idEntrenador = ? WHERE idRutina = ?",
            southTrainer, scoped)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE ejercicio SET Rutina_idRutina = ? WHERE idEjercicio = ?",
            scoped, oldExercise)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE ejercicio SET Rutina_idRutina = ? WHERE idEjercicio = ?",
            oldWorkout, scopedExercise)).isInstanceOf(DataIntegrityViolationException.class);

        String adminEmail = "admin-rutinas-" + UUID.randomUUID() + "@example.test";
        jdbc.update("INSERT INTO administrador (nombre,email,password) VALUES ('Admin legado',?,?)",
            adminEmail, encoder.encode(PASSWORD));
        var oldSession = new MockHttpSession();
        mvc.perform(post("/login").with(csrf()).session(oldSession).param("username", adminEmail).param("password", PASSWORD))
            .andExpect(redirectedUrl("/admin/panel"));
        mvc.perform(get("/admin/rutinas").session(oldSession)).andExpect(status().isOk())
            .andExpect(content().string(containsString("RutinaHistorica")))
            .andExpect(content().string(not(containsString("RutinaReservada"))));
        mvc.perform(post("/admin/rutina/eliminar/" + scoped).with(csrf()).session(oldSession))
            .andExpect(status().is3xxRedirection());
        mvc.perform(post("/admin/ejercicio/eliminar/" + scopedExercise).with(csrf()).session(oldSession))
            .andExpect(status().is3xxRedirection());
        assertThat(legacyWorkouts.findById(scoped)).isEmpty();
        assertThat(legacyExercises.findById(scopedExercise)).isEmpty();
        assertThat(legacyExercises.findById(oldExercise)).isPresent();
        mvc.perform(get(exercises(scoped) + "/" + scopedExercise).session(northStaff)).andExpect(status().isOk());
    }

    @Test
    void rutinasPersonalesSonPrivadasParaElSocioYParaElGimnasio() throws Exception {
        String personal = "/api/v1/personal-workouts";
        var identity = identity(north, TenantMembership.Role.MEMBER);
        var member = login(identity, north);
        var other = login(identity(north, TenantMembership.Role.MEMBER), north);
        memberships.saveAndFlush(new TenantMembership(identity, south, TenantMembership.Role.MEMBER,
            TenantMembership.Status.ACTIVE));
        var southSession = login(identity, south);
        var sets = List.of(Map.of("type", "WORKING", "minReps", 8, "maxReps", 12, "restSeconds", 90));
        var exercise = Map.of("name", "Sentadilla", "notes", "Pausa breve", "sets", sets);
        var training = Map.of("title", "Pierna", "type", "TRAINING", "exercises", List.of(exercise));
        var rest = Map.of("title", "Descanso", "type", "REST", "exercises", List.of());
        var days = List.of(training, rest, rest, rest, rest, rest, rest);
        var input = Map.of("name", "Rutina privada", "method", "STRENGTH", "days", days);
        int id = created(write(post(personal), member, input));
        String record = personal + "/" + id;
        mvc.perform(get(record).session(member)).andExpect(status().isOk())
            .andExpect(jsonPath("$.days[0].exercises[0].sets[0].minReps").value(8));
        mvc.perform(get(record).session(other)).andExpect(status().isNotFound());
        mvc.perform(get(record).session(southSession)).andExpect(status().isNotFound());
        mvc.perform(get(record).session(northStaff)).andExpect(status().isForbidden());
        mvc.perform(get(record).session(member).header("X-Fortiva-Tenant", south.getSlug()))
            .andExpect(status().isConflict());
        write(put(record), other, input).andExpect(status().isNotFound());
        write(delete(record), other, Map.of()).andExpect(status().isNotFound());
        write(post(record + "/duplicate"), other, Map.of()).andExpect(status().isNotFound());
        write(post(personal), member, Map.of("name", "Inválida", "method", "CUSTOM", "days", List.of(rest)))
            .andExpect(status().isBadRequest());
        mvc.perform(get(WORKOUTS).session(northStaff)).andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void dosSesionesCompitenPorLaMismaRevisionSinPerderLosIdentificadores() throws Exception {
        String personal = "/api/v1/personal-workouts";
        var owner = identity(north, TenantMembership.Role.MEMBER);
        var first = login(owner, north);
        var second = login(owner, north);
        var rest = new PersonalWorkoutPlan.Day("Descanso", PersonalWorkoutPlan.DayType.REST, List.of());
        var timed = new PersonalWorkoutPlan.Series(PersonalWorkoutPlan.SetType.WORKING,
            null, null, 35, null, 90, null, null);
        var plank = new PersonalWorkoutPlan.Exercise(null, null, "Plancha", "",
            PersonalWorkoutPlan.Measurement.DURATION, List.of(timed));
        var training = new PersonalWorkoutPlan.Day("Core", PersonalWorkoutPlan.DayType.TRAINING, List.of(plank));
        var draft = new PersonalWorkoutPlan("Sesiones", PersonalWorkoutPlan.Method.CUSTOM, null,
            List.of(training, rest, rest, rest, rest, rest, rest));
        int id = created(write(post(personal), first, draft));
        String url = personal + "/" + id;
        String initial = mvc.perform(get(url).session(first)).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        String secondSnapshot = mvc.perform(get(url).session(second)).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        assertThat(secondSnapshot).isEqualTo(initial);
        var parsed = json.readTree(initial);
        var exerciseId = java.util.UUID.fromString(parsed.path("days").get(0).path("exercises").get(0).path("id").asText());
        var renamed = new PersonalWorkoutPlan.Exercise(exerciseId, null, "Plancha lateral", "", plank.measurement(), plank.sets());
        var edited = new PersonalWorkoutPlan.Day(training.title(), training.type(), List.of(renamed));
        var start = new java.util.concurrent.CountDownLatch(1);
        try (var writers = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var jobs = List.of(first, second).stream().map(session -> writers.submit(() -> {
                start.await();
                return write(put(url), session, new PersonalWorkoutPlan("Cambio " + session.getId(), draft.method(), 1,
                    List.of(edited, rest, rest, rest, rest, rest, rest))).andReturn().getResponse().getStatus();
            })).toList();
            start.countDown();
            assertThat(List.of(jobs.get(0).get(20, java.util.concurrent.TimeUnit.SECONDS),
                jobs.get(1).get(20, java.util.concurrent.TimeUnit.SECONDS))).containsExactlyInAnyOrder(200, 409);
        }
        mvc.perform(get(url).session(second)).andExpect(status().isOk())
            .andExpect(jsonPath("$.revision").value(2))
            .andExpect(jsonPath("$.days[0].exercises[0].id").value(exerciseId.toString()))
            .andExpect(jsonPath("$.days[0].exercises[0].name").value("Plancha lateral"))
            .andExpect(jsonPath("$.days[0].exercises[0].sets[0].durationSeconds").value(35));
        write(post(url + "/duplicate"), first, Map.of()).andExpect(status().isCreated())
            .andExpect(jsonPath("$.days[0].exercises[0].id").value(exerciseId.toString()));
        write(post(personal), first, new PersonalWorkoutPlan("ID ajeno", draft.method(), null,
            List.of(edited, rest, rest, rest, rest, rest, rest))).andExpect(status().isBadRequest());
        var invalid = new PersonalWorkoutPlan.Exercise(null, null, "Incompleto", "",
            PersonalWorkoutPlan.Measurement.REPS, List.of(timed));
        write(post(personal), first, new PersonalWorkoutPlan("Medida incoherente", draft.method(), null,
            List.of(new PersonalWorkoutPlan.Day("Core", training.type(), List.of(invalid)), rest, rest, rest, rest, rest, rest)))
            .andExpect(status().isBadRequest());
    }

    @Test
    void sesionesActivasAisladasSonIdempotentesYRetienenLaRutinaOriginal() throws Exception {
        String api = "/api/v1/workout-sessions";
        var member = identity(north, TenantMembership.Role.MEMBER);
        var first = login(member, north);
        var second = login(member, north);
        var other = login(identity(north, TenantMembership.Role.MEMBER), north);
        var trainer = login(identity(north, TenantMembership.Role.TRAINER), north);
        var admin = login(identity(north, TenantMembership.Role.GYM_ADMIN), north);
        var rest = Map.of("title", "Descanso", "type", "REST", "exercises", List.of());
        var training = Map.of("title", "Core", "type", "TRAINING", "exercises", List.of(
            Map.of("name", "Plancha", "notes", "Objetivo estable", "measurement", "DURATION",
                "sets", List.of(Map.of("type", "WORKING", "durationSeconds", 30, "restSeconds", 90)))));
        int routine = created(write(post("/api/v1/personal-workouts"), first, Map.of(
            "name", "Original", "method", "CUSTOM", "days", List.of(rest, training, rest, rest, rest, rest, rest))));
        var requestKey = UUID.randomUUID();
        var input = Map.of("requestKey", requestKey, "source", "PERSONAL", "routineId", routine, "day", 1);
        var gate = new java.util.concurrent.CountDownLatch(1);
        int id;
        try (var devices = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var one = devices.submit(() -> { gate.await(); return write(post(api), first, input).andReturn(); });
            var two = devices.submit(() -> {
                gate.await();
                return write(post(api), second, Map.of("requestKey", UUID.randomUUID(), "source", "FREE")).andReturn();
            });
            gate.countDown();
            var results = List.of(one.get(20, java.util.concurrent.TimeUnit.SECONDS), two.get(20, java.util.concurrent.TimeUnit.SECONDS));
            assertThat(results.stream().map(result -> result.getResponse().getStatus()).toList()).containsExactlyInAnyOrder(201, 409);
            if (results.get(0).getResponse().getStatus() != 201) {
                var free = json.readTree(results.get(1).getResponse().getContentAsString());
                write(post(api + "/" + free.path("id").asLong() + "/commands"), second, Map.of(
                    "requestKey", UUID.randomUUID(), "revision", 1, "action", "CANCEL")).andExpect(status().isOk());
            }
            id = created(write(post(api), first, input));
        }
        String url = api + "/" + id;
        int copy = created(write(post("/api/v1/personal-workouts/" + routine + "/duplicate"), first, Map.of()));
        String commands = url + "/commands";
        mvc.perform(get(api + "/current").session(second)).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));
        write(delete("/api/v1/personal-workouts/" + routine), first, Map.of()).andExpect(status().isNoContent());
        mvc.perform(get(url).session(first)).andExpect(jsonPath("$.planned.sourceRevision").value(1))
            .andExpect(jsonPath("$.planned.exercises[0].sets[0].durationSeconds").value(30));
        mvc.perform(get(url).session(other)).andExpect(status().isNotFound());
        for (var staff : List.of(northStaff, admin, trainer)) {
            mvc.perform(get(url).session(staff)).andExpect(status().isForbidden());
        }
        memberships.saveAndFlush(new TenantMembership(member, south, TenantMembership.Role.MEMBER, TenantMembership.Status.ACTIVE));
        var otherGym = login(member, south);
        mvc.perform(get(url).session(otherGym)).andExpect(status().isNotFound());

        var pauseKey = UUID.randomUUID();
        var pause = Map.of("requestKey", pauseKey, "revision", 1, "action", "PAUSE");
        write(post(commands), first, pause).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PAUSED"));
        write(post(commands), second, pause).andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(2));
        write(post(commands), second, Map.of("requestKey", UUID.randomUUID(), "revision", 1, "action", "RESUME"))
            .andExpect(status().isConflict());
        write(post(commands), second, Map.of("requestKey", UUID.randomUUID(), "revision", 2, "action", "RESUME"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"));
        var view = json.readTree(mvc.perform(get(url).session(second)).andReturn().getResponse().getContentAsString());
        String plankId = view.path("journal").path("exercises").get(0).path("id").asText();
        var done = Map.of("id", UUID.randomUUID(), "type", "WORKING", "completed", true, "durationSeconds", 35, "loadKg", 12);
        var unfinished = Map.of("id", UUID.randomUUID(), "type", "WARMUP", "completed", false, "durationSeconds", 25);
        var journal = Map.of("notes", "Nota local", "symptoms", "Molestia ficticia", "exercises", List.of(Map.of(
            "id", plankId, "name", "Plancha", "measurement", "DURATION", "notes", "Control", "sets", List.of(done, unfinished))));
        var finish = Map.of("requestKey", UUID.randomUUID(), "revision", 3, "action", "END_EARLY", "journal", journal);
        write(post(commands), second, finish).andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("ENDED_EARLY"))
            .andExpect(jsonPath("$.summary.workingSets").value(1))
            .andExpect(jsonPath("$.summary.warmups").value(0))
            .andExpect(jsonPath("$.summary.workingVolume").value(0));
        write(post(commands), first, finish).andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(4));
        mvc.perform(get(api + "/current").session(first)).andExpect(status().isNoContent());
        mvc.perform(get(api).session(first)).andExpect(jsonPath("$[0].id").value(id));
        mvc.perform(get(api).session(other)).andExpect(jsonPath("$.length()").value(0));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM workout_exercise_history WHERE session_id=?", Integer.class, id)).isEqualTo(1);
        var next = json.readTree(write(post(api), first, Map.of(
            "requestKey", UUID.randomUUID(), "source", "PERSONAL", "routineId", copy, "day", 1))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        String attempt = api + "/" + next.path("id").asLong();
        String nextPlank = next.path("journal").path("exercises").get(0).path("id").asText();
        mvc.perform(get(attempt + "/previous/" + nextPlank).session(first)).andExpect(status().isOk())
            .andExpect(jsonPath("$.occurrences[0][0].durationSeconds").value(35));
        write(post(attempt + "/commands"), first, Map.of("requestKey", UUID.randomUUID(), "revision", 1, "action", "CANCEL"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));

        int profile = client(northStaff, member);
        int assignment = createWorkout(northStaff, profile, "Rutina de entrenador");
        createExercise(northStaff, assignment);
        write(post(api), first, Map.of("requestKey", UUID.randomUUID(), "source", "ASSIGNED", "routineId", assignment))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.planned.source").value("ASSIGNED"))
            .andExpect(jsonPath("$.planned.exercises[0].sets[0].count").value(3))
            .andExpect(jsonPath("$.journal.exercises[0].sets.length()").value(3));
    }

    private int enroll(MockHttpSession staff, int trainer, int client) throws Exception {
        int classId = created(write(post("/api/v1/classes"), staff, Map.of(
            "nombre", "Clase de alumnos", "capacidad", 5, "diaSemana", "MONDAY", "hora", "07:30",
            "duracionMinutos", 30, "entrenadorId", trainer)));
        write(post("/api/v1/classes/" + classId + "/enrollments"), staff, Map.of("clienteId", client))
            .andExpect(status().isCreated());
        return classId;
    }

    private GlobalIdentity identity(Tenant gym, TenantMembership.Role role) {
        var identity = new GlobalIdentity(UUID.randomUUID() + "@example.test");
        identity.replacePasswordHash(encoder.encode(PASSWORD));
        identities.saveAndFlush(identity);
        memberships.saveAndFlush(new TenantMembership(identity, gym, role, TenantMembership.Status.ACTIVE));
        return identity;
    }

    private MockHttpSession login(GlobalIdentity identity, Tenant gym) throws Exception {
        var session = new MockHttpSession();
        write(post(AUTH + "/login"), session, Map.of("email", identity.getEmail(), "password", PASSWORD))
            .andExpect(status().isNoContent());
        write(post(AUTH + "/gym"), session, Map.of("slug", gym.getSlug())).andExpect(status().isOk());
        return session;
    }

    private int client(MockHttpSession staff, GlobalIdentity identity) throws Exception {
        return created(write(post("/api/v1/clients"), staff, Map.of("email", identity.getEmail(),
            "profile", Map.of("nombre", "Cliente", "apellido", "Demo"))));
    }

    private int trainer(MockHttpSession staff, GlobalIdentity identity) throws Exception {
        return created(write(post("/api/v1/trainers"), staff, Map.of("email", identity.getEmail(),
            "profile", Map.of("nombre", "Entrenador Demo"))));
    }

    private int createWorkout(MockHttpSession session, int client, String name) throws Exception {
        return created(write(post(WORKOUTS), session, Map.of("clienteId", client, "rutina", Map.of("nombre", name))));
    }

    private int createExercise(MockHttpSession session, int workout) throws Exception {
        return created(write(post(exercises(workout)), session, exercise("Sentadilla", 3)));
    }

    private Map<String, Object> exercise(String name, int sets) {
        return Map.of("nombre", name, "series", sets, "repeticiones", 10, "descansoSegundos", 45,
            "instrucciones", "Mantén una postura neutra");
    }

    private String workout(int id) {
        return WORKOUTS + "/" + id;
    }

    private String exercises(int id) {
        return workout(id) + "/exercises";
    }

    private int created(ResultActions actions) throws Exception {
        return json.readTree(actions.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
            .path("id").asInt();
    }

    private ResultActions write(MockHttpServletRequestBuilder request, MockHttpSession session, Object body)
            throws Exception {
        var csrfResponse = mvc.perform(get(AUTH + "/csrf").session(session)).andExpect(status().isOk()).andReturn();
        var token = json.readTree(csrfResponse.getResponse().getContentAsString());
        return mvc.perform(request.session(session).contentType("application/json")
            .header(token.path("headerName").asText(), token.path("token").asText()).content(json.writeValueAsString(body)));
    }
}
