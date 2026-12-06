package com.proyecto.fitpro.tenant;

import tools.jackson.databind.ObjectMapper;
import com.proyecto.fitpro.exception.NegocioException;
import com.proyecto.fitpro.model.Clase;
import com.proyecto.fitpro.model.Cliente;
import com.proyecto.fitpro.repository.ClaseRepository;
import com.proyecto.fitpro.repository.ClienteRepository;
import com.proyecto.fitpro.service.ClienteService;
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
    private static final MySQLContainer MYSQL = new MySQLContainer(MySqlTestImage.name())
        .withDatabaseName("fortiva_classes")
        .withUsername("fortiva_test")
        .withPassword(UUID.randomUUID().toString())
        .withUrlParam("sslMode", "DISABLED")
        .withUrlParam("allowPublicKeyRetrieval", "true");

    private static final String AUTH = "/api/v1/auth";
    private static final String CLASSES = "/api/v1/classes";
    private static final String PLANS = "/api/v1/plans";
    private static final String SUBSCRIPTIONS = "/api/v1/subscriptions";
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
    void buscaPorNombreYEntrenadorSinAmpliarElGimnasioNiLaAsignacion() throws Exception {
        GlobalIdentity trainer = identity(north, TRAINER);
        int assigned = trainer(northStaff, trainer);
        int own = createClass(northStaff, schedule("Circuito Norte", 2, assigned));
        createClass(northStaff, schedule("Circuito sin asignar", 4, null));
        createClass(southStaff, schedule("Circuito Sur", 4, null));
        mvc.perform(get(CLASSES).session(northStaff).param("q", "circuito").param("diaSemana", "MONDAY").param("size", "1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(2))
            .andExpect(jsonPath("$.items.length()").value(1));
        mvc.perform(get(CLASSES).session(login(trainer, north)).param("q", "circuito").param("disponibles", "true"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].id").value(own));
        mvc.perform(get(CLASSES).session(northStaff).param("q", "Circuito Sur"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void laVistaDeElegibilidadNoSustituyeLaValidacionAlInscribirse() throws Exception {
        GlobalIdentity member = identity(north, MEMBER);
        int client = client(northStaff, member);
        int subscription = contract(northStaff, client, plan(northStaff, "Plan elegible", true));
        int id = createClass(northStaff, schedule("Horario", 2, null));
        String own = CLASSES + "/" + id + "/enrollment";
        var session = login(member, north);
        mvc.perform(get(own).session(session)).andExpect(status().isOk())
            .andExpect(jsonPath("$.elegible").value(true)).andExpect(jsonPath("$.inscrito").value(false));

        write(post(SUBSCRIPTIONS + "/" + subscription + "/cancel"), northStaff, Map.of()).andExpect(status().isNoContent());
        write(post(own), session, Map.of()).andExpect(status().isConflict());
        mvc.perform(get(own).session(session)).andExpect(status().isOk())
            .andExpect(jsonPath("$.elegible").value(false)).andExpect(jsonPath("$.inscrito").value(false));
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
        int planId = created(write(post("/api/v1/plans"), northStaff,
            Map.of("nombre", "Clases de prueba", "precioContrato", 1000, "duracionDias", 30, "incluyeClases", true)));
        created(write(post("/api/v1/subscriptions"), northStaff, Map.of("clienteId", firstId, "planId", planId)));
        created(write(post("/api/v1/subscriptions"), northStaff, Map.of("clienteId", secondId, "planId", planId)));

        String route = CLASSES + "/" + id + "/enrollment";
        MockHttpSession firstSession = login(first, north);
        MockHttpSession secondSession = login(second, north);
        mvc.perform(get(route).session(firstSession)).andExpect(status().isOk()).andExpect(jsonPath("$.elegible").value(true));
        mvc.perform(get(route).session(secondSession)).andExpect(status().isOk()).andExpect(jsonPath("$.elegible").value(true));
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

    @Test
    void planesYContratosSeAislanPorGimnasioYLosSociosSoloVenLosPropios() throws Exception {
        GlobalIdentity member = identity(north, MEMBER);
        int northClient = client(northStaff, member);
        int otherClient = client(northStaff, identity(north, MEMBER));
        int southClient = client(southStaff, identity(south, MEMBER));
        int northPlan = plan(northStaff, "Plan Norte", true);
        int southPlan = plan(southStaff, "Plan Sur", true);
        int northSubscription = contract(northStaff, northClient, northPlan);
        int otherSubscription = contract(northStaff, otherClient, northPlan);
        int southSubscription = contract(southStaff, southClient, southPlan);

        mvc.perform(get(PLANS).session(northStaff)).andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].id").value(northPlan));
        mvc.perform(get(PLANS + "/" + southPlan).session(northStaff)).andExpect(status().isNotFound());
        write(put(PLANS + "/" + southPlan), northStaff, price("Ajeno", 1500, true)).andExpect(status().isNotFound());
        write(post(PLANS + "/" + southPlan + "/deactivate"), northStaff, Map.of()).andExpect(status().isNotFound());
        write(post(SUBSCRIPTIONS), northStaff, contractData(northClient, southPlan)).andExpect(status().isNotFound());
        write(post(SUBSCRIPTIONS), northStaff, contractData(southClient, northPlan)).andExpect(status().isNotFound());
        write(post(SUBSCRIPTIONS + "/" + southSubscription + "/cancel"), northStaff, Map.of())
            .andExpect(status().isNotFound());

        var memberSession = login(member, north);
        mvc.perform(get(PLANS).session(memberSession)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1));
        mvc.perform(get(SUBSCRIPTIONS).session(memberSession).param("clienteId", Integer.toString(otherClient)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].id").value(northSubscription));
        mvc.perform(get(SUBSCRIPTIONS + "/" + otherSubscription).session(memberSession)).andExpect(status().isNotFound());
        write(post(SUBSCRIPTIONS), memberSession, contractData(northClient, northPlan)).andExpect(status().isForbidden());
        write(post(PLANS), memberSession, price("No autorizado", 2500, true)).andExpect(status().isForbidden());
        mvc.perform(get(SUBSCRIPTIONS + "/" + southSubscription).session(southStaff)).andExpect(status().isOk());
    }

    @Test
    void filtraSuscripcionesPorSocioPlanEstadoYVencimientoEnSuGimnasio() throws Exception {
        GlobalIdentity member = identity(north, MEMBER);
        int first = client(northStaff, member);
        int second = client(northStaff, identity(north, MEMBER));
        int foreign = client(southStaff, identity(south, MEMBER));
        int plan = plan(northStaff, "Filtro Norte", true);
        int near = contract(northStaff, first, plan);
        int expired = contract(northStaff, second, plan);
        contract(southStaff, foreign, plan(southStaff, "Filtro Sur", true));
        LocalDate today = LocalDate.now(ZoneId.of(north.getTimeZone()));
        LocalDate expiry = today.plusDays(5);
        jdbc.update("UPDATE suscripcion SET fecha_fin = ? WHERE idSuscripcion = ?", expiry, near);
        jdbc.update("UPDATE suscripcion SET fecha_inicio = ?, fecha_fin = ? WHERE idSuscripcion = ?",
            today.minusDays(10), today, expired);

        mvc.perform(get(SUBSCRIPTIONS).session(northStaff).param("clienteId", String.valueOf(first))
                .param("planId", String.valueOf(plan)).param("estado", "PROXIMA").param("size", "1")
                .param("venceDesde", expiry.toString()).param("venceHasta", expiry.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].id").value(near)).andExpect(jsonPath("$.items[0].proximaAVencer").value(true))
            .andExpect(jsonPath("$.items[0].vigente").value(true));
        mvc.perform(get(SUBSCRIPTIONS).session(northStaff))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(2));
        mvc.perform(get(SUBSCRIPTIONS).session(northStaff).param("estado", "VENCIDA"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].id").value(expired));
        mvc.perform(get(SUBSCRIPTIONS).session(northStaff).param("venceDesde", expiry.toString()).param("venceHasta", today.toString()))
            .andExpect(status().isBadRequest());
        mvc.perform(get(SUBSCRIPTIONS).session(southStaff).param("planId", String.valueOf(plan)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get(SUBSCRIPTIONS).session(login(member, north)).param("clienteId", String.valueOf(second)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].id").value(near));
        write(post(SUBSCRIPTIONS + "/" + near + "/cancel"), northStaff, Map.of()).andExpect(status().isNoContent());
        mvc.perform(get(SUBSCRIPTIONS).session(northStaff).param("estado", "CANCELADA"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(near))
            .andExpect(jsonPath("$.items[0].vigente").value(false));
    }

    @Test
    void renuevaVenceYConservaLosBeneficiosContratadosSinRegistrarPagos() throws Exception {
        GlobalIdentity member = identity(north, MEMBER);
        int client = client(northStaff, member);
        int plan = plan(northStaff, "Plan de clases", true);
        int subscription = contract(northStaff, client, plan);
        String route = SUBSCRIPTIONS + "/" + subscription;
        var initial = mvc.perform(get(route).session(northStaff)).andExpect(status().isOk())
            .andExpect(jsonPath("$.importeContratado").value(1000))
            .andExpect(jsonPath("$.precioPagado").doesNotExist()).andReturn();
        LocalDate priorEnd = LocalDate.parse(json.readTree(initial.getResponse().getContentAsString()).path("fechaFin").asText());

        write(put(PLANS + "/" + plan), northStaff, price("Plan revisado", 1500, false)).andExpect(status().isOk());
        write(post(route + "/renew"), northStaff, Map.of("fechaFinEsperada", priorEnd.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.fechaFin").value(priorEnd.plusDays(30).toString()))
            .andExpect(jsonPath("$.importeContratado").value(2500)).andExpect(jsonPath("$.incluyeClases").value(true));
        write(post(route + "/renew"), northStaff, Map.of("fechaFinEsperada", priorEnd.toString())).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT precio_pagado FROM suscripcion WHERE idSuscripcion = ?", Integer.class, subscription))
            .isNull();

        write(post(PLANS + "/" + plan + "/deactivate"), northStaff, Map.of())
            .andExpect(status().isOk()).andExpect(jsonPath("$.activo").value(false));
        var memberSession = login(member, north);
        mvc.perform(get(PLANS).session(memberSession)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        int firstClass = createClass(northStaff, schedule("Beneficio vigente", 2, null));
        write(post(CLASSES + "/" + firstClass + "/enrollment"), memberSession, Map.of()).andExpect(status().isCreated());

        LocalDate today = LocalDate.now(ZoneId.of(north.getTimeZone()));
        jdbc.update("UPDATE suscripcion SET fecha_inicio = ?, fecha_fin = ? WHERE idSuscripcion = ?",
            today.minusDays(30), today, subscription);
        mvc.perform(get(route).session(memberSession)).andExpect(status().isOk())
            .andExpect(jsonPath("$.estado").value("VENCIDA"));
        int secondClass = createClass(northStaff, schedule("Fin exclusivo", 2, null));
        write(post(CLASSES + "/" + secondClass + "/enrollment"), memberSession, Map.of()).andExpect(status().isConflict());
        int replacement = plan(northStaff, "Plan disponible", true);
        contract(northStaff, client, replacement);
        assertThat(jdbc.queryForObject("SELECT estado FROM suscripcion WHERE idSuscripcion = ?", String.class, subscription))
            .isEqualTo("VENCIDA");
        write(post(CLASSES + "/" + secondClass + "/enrollment"), memberSession, Map.of()).andExpect(status().isCreated());
    }

    @Test
    void laRenovacionVencidaCreaOtroPeriodoYMySQLBloqueaDosContratosActivos() throws Exception {
        int client = client(northStaff, identity(north, MEMBER));
        int plan = plan(northStaff, "Contrato concurrente", true);
        var body = contractData(client, plan);
        assertThat(race(
            () -> write(post(SUBSCRIPTIONS), northStaff, body).andReturn().getResponse().getStatus(),
            () -> write(post(SUBSCRIPTIONS), northStaff, body).andReturn().getResponse().getStatus()))
            .containsExactlyInAnyOrder(201, 409);
        int first = jdbc.queryForObject("SELECT idSuscripcion FROM suscripcion WHERE tenant_id = ? AND cliente_activo = ?",
            Integer.class, north.getId(), client);
        assertThatThrownBy(() -> insertScopedSubscription(north, client, plan)).isInstanceOf(DataIntegrityViolationException.class);

        LocalDate today = LocalDate.now(ZoneId.of(north.getTimeZone()));
        jdbc.update("UPDATE suscripcion SET fecha_inicio = ?, fecha_fin = ? WHERE idSuscripcion = ?", today.minusDays(30), today, first);
        var response = write(post(SUBSCRIPTIONS + "/" + first + "/renew"), northStaff, Map.of("fechaFinEsperada", today.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.fechaInicio").value(today.toString()))
            .andExpect(jsonPath("$.importeContratado").value(1000)).andReturn();
        int newId = json.readTree(response.getResponse().getContentAsString()).path("id").asInt();
        assertThat(newId).isNotEqualTo(first);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM suscripcion WHERE tenant_id = ? AND cliente_activo = ?",
            Integer.class, north.getId(), client)).isOne();
        write(post(SUBSCRIPTIONS + "/" + first + "/renew"), northStaff, Map.of("fechaFinEsperada", today.toString()))
            .andExpect(status().isConflict());
    }

    @Test
    void inscripcionesCancelacionesYCambiosDePlanSeSerializanConElegibilidadReal() throws Exception {
        GlobalIdentity member = identity(north, MEMBER);
        int client = client(northStaff, member);
        int includes = plan(northStaff, "Incluye clases", true);
        int noClasses = plan(northStaff, "Sin clases", false);
        int initial = contract(northStaff, client, includes);
        var memberSession = login(member, north);
        int firstClass = createClass(northStaff, schedule("Carrera con cancelación", 2, null));
        String firstRoute = CLASSES + "/" + firstClass + "/enrollment";

        List<Integer> cancelRace = race(() -> result(post(firstRoute), memberSession),
            () -> result(post(SUBSCRIPTIONS + "/" + initial + "/cancel"), northStaff));
        assertThat(cancelRace.get(0)).isIn(201, 409);
        assertThat(cancelRace.get(1)).isEqualTo(204);
        assertThat(enrolled(firstClass)).isEqualTo(cancelRace.get(0) == 201 ? 1 : 0);
        int secondClass = createClass(northStaff, schedule("Carrera con cambio", 2, null));
        String secondRoute = CLASSES + "/" + secondClass + "/enrollment";
        write(post(secondRoute), memberSession, Map.of()).andExpect(status().isConflict());

        int active = contract(northStaff, client, includes);
        write(post(firstRoute), memberSession, Map.of()).andExpect(cancelRace.get(0) == 201
            ? status().isConflict() : status().isCreated());
        List<Integer> changeRace = race(() -> result(post(secondRoute), memberSession),
            () -> write(post(SUBSCRIPTIONS + "/" + active + "/change"), northStaff, Map.of("planId", noClasses))
                .andReturn().getResponse().getStatus());
        assertThat(changeRace.get(0)).isIn(201, 409);
        assertThat(changeRace.get(1)).isEqualTo(201);
        assertThat(enrolled(secondClass)).isEqualTo(changeRace.get(0) == 201 ? 1 : 0);
        write(delete(firstRoute), memberSession, Map.of()).andExpect(status().isNoContent());
        write(post(firstRoute), memberSession, Map.of()).andExpect(status().isConflict());
    }

    @Test
    void niMySQLNiElPanelHistoricoPermitenMezclarPlanesYPerfilesDeDistintoAmbito() throws Exception {
        int northClient = client(northStaff, identity(north, MEMBER));
        int southClient = client(southStaff, identity(south, MEMBER));
        int northUnsubscribed = client(northStaff, identity(north, MEMBER));
        int northPlan = plan(northStaff, "PlanReservado", true);
        int southPlan = plan(southStaff, "Plan de otro gimnasio", true);
        int legacyClient = legacyClient();
        int legacyPlan = jdbc.queryForObject("SELECT MIN(idPlan) FROM plan_suscripcion WHERE tenant_id IS NULL", Integer.class);
        int scoped = contract(northStaff, northClient, northPlan);
        assertThatThrownBy(() -> insertScopedSubscription(north, legacyClient, northPlan)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertScopedSubscription(north, northUnsubscribed, legacyPlan)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertScopedSubscription(north, southClient, northPlan)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertScopedSubscription(north, northUnsubscribed, southPlan)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("""
            INSERT INTO suscripcion (idCliente, idPlan, fecha_inicio, fecha_fin, precio_pagado, estado)
            VALUES (?, ?, CURRENT_DATE, DATE_ADD(CURRENT_DATE, INTERVAL 1 DAY), 1000, 'ACTIVA')
            """, legacyClient, northPlan)).isInstanceOf(DataIntegrityViolationException.class);

        String adminEmail = "admin-planes-" + UUID.randomUUID() + "@example.test";
        jdbc.update("INSERT INTO administrador (nombre, email, password) VALUES ('Admin legado',?,?)",
            adminEmail, encoder.encode(PASSWORD));
        var legacy = new MockHttpSession();
        mvc.perform(post("/login").with(csrf()).session(legacy).param("username", adminEmail).param("password", PASSWORD))
            .andExpect(redirectedUrl("/admin/panel"));
        mvc.perform(get("/admin/suscripciones").session(legacy))
            .andExpect(status().isOk()).andExpect(content().string(not(containsString("PlanReservado"))));
        mvc.perform(post("/admin/suscripcion/cancelar/" + scoped).with(csrf()).session(legacy))
            .andExpect(status().is3xxRedirection());
        assertThat(jdbc.queryForObject("SELECT estado FROM suscripcion WHERE idSuscripcion = ?", String.class, scoped))
            .isEqualTo("ACTIVA");
    }

    private int plan(MockHttpSession staff, String name, boolean classes) throws Exception {
        return created(write(post(PLANS), staff, price(name, 1000, classes)));
    }

    private int contract(MockHttpSession staff, int client, int plan) throws Exception {
        return created(write(post(SUBSCRIPTIONS), staff, contractData(client, plan)));
    }

    private static Map<String, Integer> contractData(int client, int plan) {
        return Map.of("clienteId", client, "planId", plan);
    }

    private static Map<String, Object> price(String name, int amount, boolean classes) {
        return Map.of("nombre", name, "precioContrato", amount, "duracionDias", 30, "incluyeClases", classes);
    }

    private void insertScopedSubscription(Tenant gym, int client, int plan) {
        jdbc.update("""
            INSERT INTO suscripcion (tenant_id,idCliente,idPlan,fecha_inicio,fecha_fin,estado,importe_contratado,incluye_clases_contratado)
            VALUES (?,?,?,CURRENT_DATE,DATE_ADD(CURRENT_DATE, INTERVAL 1 DAY),'ACTIVA',1000,TRUE)
            """, gym.getId(), client, plan);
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
