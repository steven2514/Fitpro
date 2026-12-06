package com.proyecto.fitpro.tenant;

import tools.jackson.databind.ObjectMapper;
import com.proyecto.fitpro.repository.AlimentacionRepository;
import com.proyecto.fitpro.repository.RegistroPesoRepository;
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

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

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
    "spring.config.import=optional:classpath:/nutrition-it-inexistente.properties"
})
@AutoConfigureMockMvc
class TenantNutritionProgressIT {

    @Container
    private static final MySQLContainer MYSQL = new MySQLContainer(MySqlTestImage.name())
        .withDatabaseName("fortiva_nutrition")
        .withUsername("fortiva_test")
        .withPassword(UUID.randomUUID().toString())
        .withUrlParam("sslMode", "DISABLED")
        .withUrlParam("allowPublicKeyRetrieval", "true");

    private static final String AUTH = "/api/v1/auth";
    private static final String NUTRITION = "/api/v1/nutrition";
    private static final String PROGRESS = "/api/v1/progress";
    private static final String PASSWORD = "clave-ficticia-nutricion";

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
    @Autowired private AlimentacionRepository legacyNutrition;
    @Autowired private RegistroPesoRepository legacyProgress;
    @Autowired private PasswordEncoder encoder;
    @Autowired private JdbcTemplate jdbc;

    private Tenant north;
    private Tenant south;
    private GlobalIdentity owner;
    private GlobalIdentity admin;
    private MockHttpSession northStaff;
    private MockHttpSession southStaff;

    @BeforeEach
    void twoGyms() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        north = tenants.saveAndFlush(new Tenant("Gimnasio Norte", "norte-" + suffix, ZoneId.of("America/Bogota")));
        south = tenants.saveAndFlush(new Tenant("Gimnasio Sur", "sur-" + suffix, ZoneId.of("America/Lima")));
        owner = identity(north, GYM_OWNER);
        admin = identity(south, GYM_ADMIN);
        northStaff = login(owner, north);
        southStaff = login(admin, south);
    }

    @Test
    void recomendacionesSonDelSocioYSoloLaGestionDeSuGimnasioPuedeModificarlas() throws Exception {
        GlobalIdentity member = identity(north, MEMBER);
        int client = client(northStaff, member);
        int peer = client(northStaff, identity(north, MEMBER));
        int foreign = client(southStaff, identity(south, MEMBER));
        int own = recommend(northStaff, client, "Desayuno");
        int other = recommend(northStaff, peer, "Almuerzo");
        int southFood = recommend(southStaff, foreign, "Cena");
        var memberSession = login(member, north);
        mvc.perform(get(NUTRITION).session(northStaff)).andExpect(status().isBadRequest());
        mvc.perform(get(NUTRITION).session(northStaff).param("clienteId", Integer.toString(client)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1));
        mvc.perform(get(NUTRITION).session(memberSession).param("clienteId", Integer.toString(peer)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].id").value(own));
        mvc.perform(get(NUTRITION + "/" + other).session(memberSession)).andExpect(status().isNotFound());
        mvc.perform(get(NUTRITION + "/" + southFood).session(northStaff)).andExpect(status().isNotFound());
        write(post(NUTRITION), northStaff, Map.of("clienteId", foreign, "tenantId", south.getId(),
            "recomendacion", food("No autorizado", 400))).andExpect(status().isNotFound());
        write(put(NUTRITION + "/" + own), memberSession, food("No autorizado", 400)).andExpect(status().isForbidden());
        write(delete(NUTRITION + "/" + southFood), northStaff, Map.of()).andExpect(status().isNotFound());
        write(put(NUTRITION + "/" + own), northStaff, food("Colación", -1)).andExpect(status().isBadRequest());
        write(put(NUTRITION + "/" + own), northStaff, food("Colación", 250))
            .andExpect(status().isOk()).andExpect(jsonPath("$.calorias").value(250))
            .andExpect(jsonPath("$.proteinasGramos").value(18.5));
        write(delete(NUTRITION + "/" + own), northStaff, Map.of()).andExpect(status().isNoContent());
        mvc.perform(get(NUTRITION + "/" + southFood).session(southStaff)).andExpect(status().isOk());
    }

    @Test
    void unSocioPuedeVerSuEvolucionEnCadaGimnasioSinMezclarMediciones() throws Exception {
        GlobalIdentity member = identity(north, MEMBER);
        memberships.saveAndFlush(new TenantMembership(member, south, MEMBER, TenantMembership.Status.ACTIVE));
        int northClient = client(northStaff, member);
        int southClient = client(southStaff, member);
        var northSession = login(member, north);
        var southSession = login(member, south);
        LocalDate today = today();

        write(put(measurement(today.minusDays(3))), northSession, measure(84, 1.80)).andExpect(status().isOk());
        write(put(measurement(today)), northSession, Map.of("pesoKg", 81, "estaturaMetros", 1.80, "clienteId", southClient))
            .andExpect(status().isOk()).andExpect(jsonPath("$.imc").value(25))
            .andExpect(jsonPath("$.cambioPesoKg").value(-3));
        write(put(measurement(today)), southSession, measure(77, 1.75)).andExpect(status().isOk());
        write(put(measurement(today.plusDays(1))), northSession, measure(80, 1.80)).andExpect(status().isBadRequest());
        mvc.perform(get(PROGRESS + "/measurements").session(northSession)).andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(2)).andExpect(jsonPath("$.items[0].pesoKg").value(81));
        mvc.perform(get(PROGRESS + "/measurements").session(southSession)).andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].pesoKg").value(77));
        assertThat(jdbc.queryForObject("SELECT idCliente FROM registro_peso WHERE tenant_id = ? AND fecha = ?",
            Integer.class, north.getId(), today)).isEqualTo(northClient);
    }

    @Test
    void laGestionSoloLeeProgresoConPermisoIndividualVigenteYPuedeSerRevocado() throws Exception {
        GlobalIdentity member = identity(north, MEMBER);
        int client = client(northStaff, member);
        var memberSession = login(member, north);
        write(put(measurement(today())), memberSession, measure(71, 1.71)).andExpect(status().isOk());
        String shared = PROGRESS + "/clients/" + client;
        mvc.perform(get(shared).session(northStaff)).andExpect(status().isNotFound());
        mvc.perform(get(shared).session(southStaff)).andExpect(status().isNotFound());
        write(post(PROGRESS + "/access"), memberSession, share(admin.getEmail(), "OPERATIONAL_SUPPORT"))
            .andExpect(status().isNotFound());
        long grant = grant(memberSession, owner.getEmail(), "OPERATIONAL_SUPPORT");
        mvc.perform(get(shared).session(northStaff)).andExpect(status().isOk())
            .andExpect(jsonPath("$.items[0].pesoKg").value(71));
        write(put(measurement(today())), northStaff, measure(90, 1.71)).andExpect(status().isForbidden());
        mvc.perform(get(PROGRESS + "/access").session(memberSession)).andExpect(status().isOk())
            .andExpect(jsonPath("$.items[0].id").value(grant));

        jdbc.update("UPDATE tenant_membership SET status = 'SUSPENDED' WHERE tenant_id = ? AND identity_id = ?",
            north.getId(), member.getId());
        mvc.perform(get(shared).session(northStaff)).andExpect(status().isNotFound());
        jdbc.update("UPDATE tenant_membership SET status = 'ACTIVE' WHERE tenant_id = ? AND identity_id = ?",
            north.getId(), member.getId());

        jdbc.update("UPDATE tenant_progress_access SET expires_at = UTC_TIMESTAMP(6) WHERE id = ?", grant);
        mvc.perform(get(shared).session(northStaff)).andExpect(status().isNotFound());
        assertThat(grant(memberSession, owner.getEmail(), "OPERATIONAL_SUPPORT")).isEqualTo(grant);
        write(delete(PROGRESS + "/access/" + grant), memberSession, Map.of()).andExpect(status().isNoContent());
        mvc.perform(get(shared).session(northStaff)).andExpect(status().isNotFound());
    }

    @Test
    void elEntrenadorNecesitaPermisoYUnaRelacionDeAlumnosVigente() throws Exception {
        GlobalIdentity coach = identity(north, TRAINER);
        int trainer = created(write(post("/api/v1/trainers"), northStaff, Map.of("email", coach.getEmail(),
            "profile", Map.of("nombre", "Entrenador Demo"))));
        GlobalIdentity member = identity(north, MEMBER);
        int client = client(northStaff, member);
        var memberSession = login(member, north);
        var coachSession = login(coach, north);
        write(put(measurement(today())), memberSession, measure(68, 1.70)).andExpect(status().isOk());
        write(post(PROGRESS + "/access"), memberSession, share(coach.getEmail(), "COACHING"))
            .andExpect(status().isNotFound());

        int plan = created(write(post("/api/v1/plans"), northStaff, Map.of(
            "nombre", "Con clases", "precioContrato", 1000, "duracionDias", 30, "incluyeClases", true)));
        created(write(post("/api/v1/subscriptions"), northStaff, Map.of("clienteId", client, "planId", plan)));
        int assigned = created(write(post("/api/v1/classes"), northStaff, Map.of("nombre", "Clase de prueba",
            "capacidad", 3, "diaSemana", "MONDAY", "hora", "07:30", "duracionMinutos", 30, "entrenadorId", trainer)));
        String enrollment = "/api/v1/classes/" + assigned + "/enrollments";
        write(post(enrollment), northStaff, Map.of("clienteId", client)).andExpect(status().isCreated());
        String shared = PROGRESS + "/clients/" + client;
        mvc.perform(get(shared).session(coachSession)).andExpect(status().isNotFound());
        write(post(PROGRESS + "/access"), memberSession, share(coach.getEmail(), "OPERATIONAL_SUPPORT"))
            .andExpect(status().isForbidden());
        grant(memberSession, coach.getEmail(), "COACHING");
        mvc.perform(get(shared).session(coachSession)).andExpect(status().isOk());
        write(delete(enrollment + "/" + client), northStaff, Map.of()).andExpect(status().isNoContent());
        mvc.perform(get(shared).session(coachSession)).andExpect(status().isNotFound());
    }

    @Test
    void dosEscriturasConcurrentesDelMismoDiaConservanUnaMedicionCompleta() throws Exception {
        GlobalIdentity member = identity(north, MEMBER);
        int client = client(northStaff, member);
        var a = login(member, north);
        var b = login(member, north);
        LocalDate date = today();
        String path = measurement(date);
        var start = new CountDownLatch(1);
        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = threads.submit(() -> {
                start.await();
                return write(put(path), a, measure(80, 1.80)).andReturn().getResponse().getStatus();
            });
            var second = threads.submit(() -> {
                start.await();
                return write(put(path), b, measure(70, 1.70)).andReturn().getResponse().getStatus();
            });
            start.countDown();
            assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(second.get(10, TimeUnit.SECONDS)).isEqualTo(200);
        }
        var rows = jdbc.queryForList("""
            SELECT peso, altura FROM registro_peso WHERE tenant_id = ? AND idCliente = ? AND fecha = ?
            """, north.getId(), client, date);
        assertThat(rows).singleElement().satisfies(row ->
            assertThat(row).isIn(Map.of("peso", 80d, "altura", 1.80d), Map.of("peso", 70d, "altura", 1.70d)));
        assertThatThrownBy(() -> jdbc.update("""
            INSERT INTO registro_peso (tenant_id,idCliente,fecha,peso,altura) VALUES (?,?,?,?,?)
            """, north.getId(), client, date, 88d, 1.80d)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void mysqlYElFlujoHistoricoNoPuedenCruzarRecomendacionesNiMediciones() throws Exception {
        GlobalIdentity member = identity(north, MEMBER);
        int scopedClient = client(northStaff, member);
        int recommendation = recommend(northStaff, scopedClient, "DatoReservado");
        write(put(measurement(today())), login(member, north), measure(73, 1.75)).andExpect(status().isOk());
        int measurement = jdbc.queryForObject("SELECT idRegistro FROM registro_peso WHERE tenant_id = ? AND idCliente = ?",
            Integer.class, north.getId(), scopedClient);
        jdbc.update("INSERT INTO cliente (nombre,apellido) VALUES ('Socio','Histórico')");
        int historic = jdbc.queryForObject("SELECT MAX(idCliente) FROM cliente WHERE tenant_id IS NULL", Integer.class);
        jdbc.update("INSERT INTO alimentacion (idCliente,tipo_comida) VALUES (?, 'DatoHistorico')", historic);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO alimentacion (idCliente,tipo_comida) VALUES (?, 'Cruce')", scopedClient))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("""
            INSERT INTO alimentacion (tenant_id,idCliente,tipo_comida,calorias,proteinas_gramos,carbohidratos_gramos,grasas_gramos)
            VALUES (?,?,'Cruce',100,10,20,10)
            """, south.getId(), scopedClient)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("""
            INSERT INTO registro_peso (tenant_id,idCliente,fecha,peso,altura) VALUES (?,?,?,?,?)
            """, north.getId(), historic, today(), 73, 1.75)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO registro_peso (idCliente,fecha,peso,altura) VALUES (?,?,?,?)",
            scopedClient, today(), 73, 1.75)).isInstanceOf(DataIntegrityViolationException.class);

        String email = "admin-legacy-" + UUID.randomUUID() + "@example.test";
        jdbc.update("INSERT INTO administrador (email,password) VALUES (?,?)", email, encoder.encode(PASSWORD));
        var legacy = new MockHttpSession();
        mvc.perform(post("/login").with(csrf()).session(legacy).param("username", email).param("password", PASSWORD))
            .andExpect(redirectedUrl("/admin/panel"));
        mvc.perform(get("/admin/alimentacion").session(legacy)).andExpect(status().isOk())
            .andExpect(content().string(containsString("DatoHistorico")))
            .andExpect(content().string(not(containsString("DatoReservado"))));
        mvc.perform(post("/admin/alimentacion/eliminar/" + recommendation).with(csrf()).session(legacy))
            .andExpect(status().is3xxRedirection());
        assertThat(legacyNutrition.findById(recommendation)).isEmpty();
        assertThat(legacyProgress.findById(measurement)).isEmpty();
        mvc.perform(get(NUTRITION + "/" + recommendation).session(northStaff)).andExpect(status().isOk());
    }

    private int recommend(MockHttpSession staff, int client, String type) throws Exception {
        return created(write(post(NUTRITION), staff, Map.of("clienteId", client, "recomendacion", food(type, 400))));
    }

    private static Map<String, Object> food(String type, int calories) {
        return Map.of("tipoComida", type, "calorias", calories, "proteinasGramos", 18.5,
            "carbohidratosGramos", 40.75, "grasasGramos", 9, "descripcion", "Recomendación de prueba");
    }

    private static Map<String, Object> measure(int weight, double height) {
        return Map.of("pesoKg", weight, "estaturaMetros", height);
    }

    private static Map<String, Object> share(String email, String purpose) {
        return Map.of("email", email, "proposito", purpose, "dias", 10);
    }

    private long grant(MockHttpSession member, String email, String purpose) throws Exception {
        var response = write(post(PROGRESS + "/access"), member, share(email, purpose))
            .andExpect(status().isCreated()).andReturn();
        return json.readTree(response.getResponse().getContentAsString()).path("id").asLong();
    }

    private LocalDate today() {
        return LocalDate.now(ZoneId.of(north.getTimeZone()));
    }

    private String measurement(LocalDate date) {
        return PROGRESS + "/measurements/" + date;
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

    private int created(ResultActions result) throws Exception {
        var response = result.andExpect(status().isCreated()).andReturn();
        return json.readTree(response.getResponse().getContentAsString()).path("id").asInt();
    }

    private ResultActions write(MockHttpServletRequestBuilder request, MockHttpSession session, Object body)
            throws Exception {
        var csrfResponse = mvc.perform(get(AUTH + "/csrf").session(session)).andExpect(status().isOk()).andReturn();
        var token = json.readTree(csrfResponse.getResponse().getContentAsString());
        return mvc.perform(request.session(session).contentType("application/json")
            .header(token.path("headerName").asText(), token.path("token").asText()).content(json.writeValueAsString(body)));
    }
}
