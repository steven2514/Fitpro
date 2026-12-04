package com.proyecto.fitpro.tenant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.proyecto.fitpro.exception.NegocioException;
import com.proyecto.fitpro.model.Clase;
import com.proyecto.fitpro.model.Cliente;
import com.proyecto.fitpro.repository.ClaseRepository;
import com.proyecto.fitpro.repository.ClienteRepository;
import com.proyecto.fitpro.service.ClienteService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static com.proyecto.fitpro.tenant.TenantMembership.Role.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.doNothing;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers
@ActiveProfiles("prod")
@SpringBootTest(properties = {
    "spring.flyway.enabled=true",
    "spring.config.import=optional:classpath:/classes-it-inexistente.properties"
})
@AutoConfigureMockMvc
class TenantClassesIT {

    @Container
    private static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
        .withDatabaseName("fortiva_classes")
        .withUsername("fortiva_test")
        .withPassword(UUID.randomUUID().toString())
        .withUrlParam("sslMode", "DISABLED")
        .withUrlParam("allowPublicKeyRetrieval", "true");

    private static final String AUTH = "/api/v1/auth";
    private static final String CLASSES = "/api/v1/classes";
    private static final String PASSWORD = "clave-ficticia-clases";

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
    @Autowired private ClaseRepository legacyClasses;
    @Autowired private ClienteRepository legacyClients;
    @Autowired private ClienteService legacyService;
    @Autowired private PasswordEncoder encoder;
    @Autowired private JdbcTemplate jdbc;
    @MockitoSpyBean private TenantEnrollmentEligibility eligibility;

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
    void horariosEntrenadoresYParticipantesSeLimitanAlGimnasioYAsignacion() throws Exception {
        GlobalIdentity trainer = identity(north, TRAINER);
        int assigned = trainer(northStaff, trainer);
        int foreignTrainer = trainer(southStaff, identity(south, TRAINER));
        var trainerSession = login(trainer, north);
        int own = createClass(northStaff, schedule("Fuerza Norte", 2, assigned));
        int unassigned = createClass(northStaff, schedule("Sin asignar", 4, null));
        int foreign = createClass(southStaff, schedule("Fuerza Sur", 4, foreignTrainer));
        GlobalIdentity member = identity(north, MEMBER);
        int client = client(northStaff, member);
        var memberSession = login(member, north);
        seedEnrollment(north, own, client);

        mvc.perform(get(CLASSES).session(trainerSession).param("diaSemana", "MONDAY"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].id").value(own));
        mvc.perform(get(CLASSES + "/" + own + "/enrollments").session(trainerSession))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].clienteId").value(client));
        mvc.perform(get(CLASSES + "/" + unassigned + "/enrollments").session(trainerSession))
            .andExpect(status().isNotFound());
        mvc.perform(get(CLASSES + "/" + foreign).session(northStaff)).andExpect(status().isNotFound());
        write(put(CLASSES + "/" + foreign), northStaff, schedule("Ajena", 4, assigned)).andExpect(status().isNotFound());
        write(delete(CLASSES + "/" + foreign), northStaff, Map.of()).andExpect(status().isNotFound());
        write(post(CLASSES), northStaff, schedule("Otro entrenador", 4, foreignTrainer)).andExpect(status().isNotFound());
        write(post(CLASSES), trainerSession, schedule("Sin permisos", 4, assigned)).andExpect(status().isForbidden());
        mvc.perform(get(CLASSES + "/" + own + "/enrollments").session(memberSession)).andExpect(status().isForbidden());
        mvc.perform(get(CLASSES).session(memberSession).param("disponibles", "true"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(2));
        mvc.perform(get(CLASSES + "/" + own + "/enrollment").session(memberSession))
            .andExpect(status().isOk()).andExpect(jsonPath("$.inscrito").value(true));
        write(delete(CLASSES + "/" + own), northStaff, Map.of()).andExpect(status().isConflict());

        write(delete(CLASSES + "/" + own + "/enrollment"), memberSession, Map.of("clienteId", Integer.MAX_VALUE))
            .andExpect(status().isNoContent());
        write(put(CLASSES + "/" + own), northStaff, schedule("Fuerza adaptada", 1, assigned))
            .andExpect(status().isOk()).andExpect(jsonPath("$.nombre").value("Fuerza adaptada"));
        write(delete(CLASSES + "/" + own), northStaff, Map.of()).andExpect(status().isNoContent());
    }

    @Test
    void lasAltasFallanSiNoExisteUnaSuscripcionVerificableDelGimnasio() throws Exception {
        GlobalIdentity member = identity(north, MEMBER);
        int client = client(northStaff, member);
        int foreignClient = client(southStaff, identity(south, MEMBER));
        int own = createClass(northStaff, schedule("Clase cerrada", 2, null));
        var memberSession = login(member, north);

        write(post(CLASSES + "/" + own + "/enrollment"), memberSession, Map.of())
            .andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value(containsString("suscripción")));
        write(post(CLASSES + "/" + own + "/enrollments"), northStaff, Map.of("clienteId", client, "eligible", true))
            .andExpect(status().isConflict());
        write(post(CLASSES + "/" + own + "/enrollments"), northStaff, Map.of("clienteId", foreignClient))
            .andExpect(status().isNotFound());
        assertThat(enrolled(own)).isZero();
    }

    @Test
    void solicitudesConcurrentesNoExcedenCuposNiDuplicanInscripciones() throws Exception {
        GlobalIdentity first = identity(north, MEMBER);
        GlobalIdentity second = identity(north, MEMBER);
        int firstId = client(northStaff, first);
        int secondId = client(northStaff, second);
        int id = createClass(northStaff, schedule("Último cupo", 1, null));
        doNothing().when(eligibility).requireVerified(north.getId(), firstId);
        doNothing().when(eligibility).requireVerified(north.getId(), secondId);

        String route = CLASSES + "/" + id + "/enrollment";
        MockHttpSession firstSession = login(first, north);
        MockHttpSession secondSession = login(second, north);
        assertThat(race(() -> result(post(route), firstSession), () -> result(post(route), secondSession)))
            .containsExactlyInAnyOrder(201, 409);
        assertThat(enrolled(id)).isOne();

        write(put(CLASSES + "/" + id), northStaff, schedule("Último cupo", 2, null))
            .andExpect(status().isOk());
        boolean firstWon = Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM cliente_has_clase WHERE Clase_idClase = ? AND Cliente_idCliente = ?)
            """, Boolean.class, id, firstId));
        int winner = firstWon ? firstId : secondId;
        MockHttpSession waiting = firstWon ? secondSession : firstSession;
        assertThatThrownBy(() -> seedEnrollment(north, id, winner)).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(race(() -> result(post(route), waiting), () -> result(post(route), waiting)))
            .containsExactlyInAnyOrder(201, 409);
        assertThat(enrolled(id)).isEqualTo(2);
        write(put(CLASSES + "/" + id), northStaff, schedule("Capacidad inválida", 1, null))
            .andExpect(status().isConflict());
    }

    @Test
    void mysqlYLasRutasLegadasBloqueanRelacionesCruzadasEnAmbasDirecciones() throws Exception {
        int scopedTrainer = trainer(northStaff, identity(north, TRAINER));
        int foreignTrainer = trainer(southStaff, identity(south, TRAINER));
        int northClient = client(northStaff, identity(north, MEMBER));
        int southClient = client(southStaff, identity(south, MEMBER));
        int scopedClass = createClass(northStaff, schedule("ClaseReservada", 2, scopedTrainer));
        int legacyClass = legacyClass(2);
        int legacyClient = legacyClient();
        jdbc.update("INSERT INTO entrenador (nombre) VALUES ('Entrenador histórico')");
        int oldTrainer = jdbc.queryForObject("SELECT MAX(idEntrenador) FROM entrenador WHERE tenant_id IS NULL", Integer.class);

        assertThatThrownBy(() -> jdbc.update("INSERT INTO cliente_has_clase (Cliente_idCliente, Clase_idClase) VALUES (?,?)",
            legacyClient, scopedClass)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO cliente_has_clase (Cliente_idCliente, Clase_idClase) VALUES (?,?)",
            northClient, legacyClass)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> seedEnrollment(north, scopedClass, southClient)).isInstanceOf(DataIntegrityViolationException.class);
        for (int incompatibleTrainer : List.of(oldTrainer, foreignTrainer)) {
            assertThatThrownBy(() -> jdbc.update("UPDATE clase SET Entrenador_idEntrenador = ? WHERE idClase = ?",
                incompatibleTrainer, scopedClass)).isInstanceOf(DataIntegrityViolationException.class);
        }
        assertThatThrownBy(() -> jdbc.update("UPDATE clase SET Entrenador_idEntrenador = ? WHERE idClase = ?",
            scopedTrainer, legacyClass)).isInstanceOf(DataIntegrityViolationException.class);

        String adminEmail = "admin-" + UUID.randomUUID() + "@example.test";
        jdbc.update("INSERT INTO administrador (nombre, email, password) VALUES ('Admin legado',?,?)",
            adminEmail, encoder.encode(PASSWORD));
        var legacy = new MockHttpSession();
        mvc.perform(post("/login").with(csrf()).session(legacy).param("username", adminEmail).param("password", PASSWORD))
            .andExpect(redirectedUrl("/admin/panel"));
        mvc.perform(get("/admin/clases").session(legacy)).andExpect(status().isOk())
            .andExpect(content().string(not(containsString("ClaseReservada"))));
        mvc.perform(post("/admin/clase/inscribir").with(csrf()).session(legacy)
                .param("idCliente", Integer.toString(legacyClient)).param("idClase", Integer.toString(scopedClass)))
            .andExpect(status().is3xxRedirection());
        mvc.perform(post("/admin/clase/eliminar/" + scopedClass).with(csrf()).session(legacy))
            .andExpect(status().is3xxRedirection());
        assertThat(legacyClasses.findById(scopedClass)).isEmpty();
        mvc.perform(get(CLASSES + "/" + scopedClass).session(northStaff)).andExpect(status().isOk());
        assertThat(enrolled(scopedClass)).isZero();
    }

    @Test
    void elFlujoHistoricoTambienSerializaDosAltasParaElUltimoCupo() throws Exception {
        int id = legacyClass(1);
        int first = legacyClient();
        int second = legacyClient();
        assertThat(race(() -> enrollLegacy(id, first), () -> enrollLegacy(id, second)))
            .containsExactlyInAnyOrder(201, 409);
        assertThat(enrolled(id)).isOne();
    }

    private int result(MockHttpServletRequestBuilder request, MockHttpSession session) throws Exception {
        return write(request, session, Map.of()).andReturn().getResponse().getStatus();
    }

    private List<Integer> race(Callable<Integer> first, Callable<Integer> second) throws Exception {
        var gate = new CountDownLatch(1);
        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            var a = threads.submit(() -> { gate.await(); return first.call(); });
            var b = threads.submit(() -> { gate.await(); return second.call(); });
            gate.countDown();
            return List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
        }
    }

    private int enrollLegacy(int id, int client) {
        try {
            legacyService.inscribirEnClase(client, id);
            return 201;
        } catch (NegocioException e) {
            return 409;
        }
    }

    private int legacyClass(int capacity) {
        var clase = new Clase();
        clase.setNombre("Clase histórica");
        clase.setCapacidad(capacity);
        return legacyClasses.saveAndFlush(clase).getIdClase();
    }

    private int legacyClient() {
        var client = new Cliente();
        client.setNombre("Cliente");
        client.setApellido("Histórico");
        return legacyClients.saveAndFlush(client).getIdCliente();
    }

    private int enrolled(int id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM cliente_has_clase WHERE Clase_idClase = ?", Integer.class, id);
    }

    private void seedEnrollment(Tenant gym, int id, int client) {
        jdbc.update("INSERT INTO cliente_has_clase (Cliente_idCliente, Clase_idClase, tenant_id) VALUES (?,?,?)",
            client, id, gym.getId());
    }

    private Map<String, Object> schedule(String name, int capacity, Integer trainer) {
        Map<String, Object> schedule = new LinkedHashMap<>(Map.of("nombre", name, "capacidad", capacity,
            "diaSemana", "MONDAY", "hora", "07:30", "duracionMinutos", 45));
        if (trainer != null) {
            schedule.put("entrenadorId", trainer);
        }
        return schedule;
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

    private int createClass(MockHttpSession staff, Map<String, Object> details) throws Exception {
        return created(write(post(CLASSES), staff, details));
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
