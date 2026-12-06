package com.proyecto.fitpro.tenant;

import tools.jackson.databind.ObjectMapper;
import com.proyecto.fitpro.service.NotificacionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import com.proyecto.fitpro.MySqlTestImage;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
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
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers
@ActiveProfiles("prod")
@SpringBootTest(properties = {
    "spring.flyway.enabled=true",
    "fortiva.platform.totp.seeds={\"mfa-report@example.test\":\"MTIzNDU2Nzg5MDEyMzQ1Njc4OTA=\",\"mfa-attendance@example.test\":\"MTIzNDU2Nzg5MDEyMzQ1Njc4OTA=\"}",
    "fortiva.notices.enabled=false",
    "spring.config.import=optional:classpath:/reports-it-inexistente.properties"
})
@AutoConfigureMockMvc
class TenantReportsAutomationIT {

    @Container
    private static final MySQLContainer MYSQL = new MySQLContainer(MySqlTestImage.name())
        .withDatabaseName("fortiva_reports")
        .withUsername("fortiva_test")
        .withPassword(UUID.randomUUID().toString())
        .withUrlParam("sslMode", "DISABLED")
        .withUrlParam("allowPublicKeyRetrieval", "true");

    private static final String AUTH = "/api/v1/auth";
    private static final String REPORTS = "/api/v1/reports";
    private static final String PASSWORD = "clave-ficticia-reportes";
    private static final Instant FIRST_RUN = Instant.parse("2030-01-05T23:30:00Z");
    private static final LocalDate TEST_PERIOD_START = LocalDate.of(2030, 1, 1);
    private static final LocalDate TEST_EXPIRY = LocalDate.of(2030, 1, 11);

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
    @Autowired private PasswordEncoder encoder;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private TenantExpiryNotices notices;
    @Autowired private ExpiryNoticeStore noticeStore;
    @MockitoBean private NotificacionService mail;

    private Tenant north;
    private Tenant south;
    private MockHttpSession northStaff;
    private MockHttpSession southStaff;

    @BeforeEach
    void twoGyms() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        north = tenants.saveAndFlush(new Tenant("Gimnasio Tokio", "norte-" + suffix, ZoneId.of("Asia/Tokyo")));
        south = tenants.saveAndFlush(new Tenant("Gimnasio Honolulu", "sur-" + suffix, ZoneId.of("Pacific/Honolulu")));
        northStaff = login(identity(north, GYM_OWNER), north);
        southStaff = login(identity(south, GYM_ADMIN), south);
    }

    @Test
    void agregaDatosRealesDelGimnasioYRespetaElPeriodoYLaPrivacidad() throws Exception {
        GlobalIdentity member = identity(north, MEMBER);
        int client = client(northStaff, member);
        int olderClient = client(northStaff, identity(north, MEMBER));
        int foreign = client(southStaff, identity(south, MEMBER));
        LocalDate today = LocalDate.now(ZoneId.of(north.getTimeZone()));
        jdbc.update("UPDATE cliente SET fecha_registro = ? WHERE idCliente = ?", today.minusDays(12), olderClient);
        int plan = plan(northStaff, "Plan medido", 1800);
        int foreignPlan = plan(southStaff, "Plan ajeno", 9000);
        int subscription = contract(northStaff, client, plan);
        contract(southStaff, foreign, foreignPlan);
        jdbc.update("UPDATE suscripcion SET fecha_fin = ? WHERE idSuscripcion = ?", today.plusDays(3), subscription);
        int clazz = clazz(northStaff, "Clase visible", 4);
        clazz(southStaff, "Clase ajena", 12);
        write(post("/api/v1/classes/" + clazz + "/enrollments"), northStaff, Map.of("clienteId", client))
            .andExpect(status().isCreated());
        var memberSession = login(member, north);
        write(put("/api/v1/progress/measurements/" + today), memberSession, Map.of("pesoKg", 63.45, "estaturaMetros", 1.73))
            .andExpect(status().isOk());

        String from = today.minusDays(1).toString();
        String until = today.plusDays(1).toString();
        mvc.perform(get(REPORTS + "/dashboard").session(northStaff).param("desde", from).param("hasta", until)
                .param("tenantId", Long.toString(south.getId())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.fechaLocal").value(today.toString()))
            .andExpect(jsonPath("$.zonaHoraria").value("Asia/Tokyo"))
            .andExpect(jsonPath("$.sociosActivos").value(2)).andExpect(jsonPath("$.suscripcionesVigentes").value(1))
            .andExpect(jsonPath("$.vencimientosProximos").value(1)).andExpect(jsonPath("$.clases").value(1))
            .andExpect(jsonPath("$.inscritos").value(1)).andExpect(jsonPath("$.capacidad").value(4))
            .andExpect(jsonPath("$.ocupacionPorcentaje").value(25))
            .andExpect(jsonPath("$.importeContratadoCop").value(1800)).andExpect(jsonPath("$.pagosRecibidos").doesNotExist())
            .andExpect(content().string(not(containsString("63.45"))));
        mvc.perform(get(REPORTS + "/growth").session(northStaff).param("desde", from).param("hasta", until))
            .andExpect(status().isOk()).andExpect(jsonPath("$.meses[0].sociosRegistrados").value(1));
        mvc.perform(get(REPORTS + "/growth").session(northStaff).param("desde", from))
            .andExpect(status().isBadRequest());
        mvc.perform(get(REPORTS + "/dashboard").session(northStaff)
                .param("desde", today.minusYears(3).toString()).param("hasta", until))
            .andExpect(status().isBadRequest());
        mvc.perform(get(REPORTS + "/dashboard").session(memberSession)).andExpect(status().isForbidden());
        mvc.perform(get(REPORTS + "/subscriptions").session(northStaff).param("desde", from).param("hasta", until))
            .andExpect(status().isOk()).andExpect(jsonPath("$.estados.proximas").value(1))
            .andExpect(jsonPath("$.planes.items[0].importeContratadoCop").value(1800))
            .andExpect(jsonPath("$.planes.total").value(1))
            .andExpect(content().string(not(containsString("63.45"))))
            .andExpect(content().string(not(containsString("Plan ajeno"))));
        mvc.perform(get(REPORTS + "/subscriptions").session(memberSession)).andExpect(status().isForbidden());
        mvc.perform(get(REPORTS + "/dashboard").session(southStaff))
            .andExpect(status().isOk()).andExpect(jsonPath("$.importeContratadoCop").value(9000))
            .andExpect(jsonPath("$.inscritos").value(0));
    }

    @Test
    void reportesPaginadosYExportacionesNoExponenOtroGimnasioNiFormulas() throws Exception {
        int client = client(northStaff, identity(north, MEMBER));
        int northPlan = plan(northStaff, "=2+2", 1500);
        plan(southStaff, "Plan reservado del sur", 2500);
        contract(northStaff, client, northPlan);
        int northClass = clazz(northStaff, "Entrenamiento Norte", 10);
        clazz(southStaff, "Clase reservada del sur", 20);
        mvc.perform(get(REPORTS + "/plans").session(northStaff).param("size", "1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].planId").value(northPlan))
            .andExpect(jsonPath("$.items[0].suscripcionesVigentes").value(1));
        mvc.perform(get(REPORTS + "/classes").session(northStaff))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].claseId").value(northClass));
        mvc.perform(get(REPORTS + "/export").session(northStaff).param("tipo", "PLANS"))
            .andExpect(status().isOk()).andExpect(header().string("Content-Disposition", containsString("fortiva-plans.csv")))
            .andExpect(content().string(containsString("'=2+2")))
            .andExpect(content().string(not(containsString("Plan reservado del sur"))));
        mvc.perform(get(REPORTS + "/export").session(northStaff).param("tipo", "CLASSES"))
            .andExpect(status().isOk()).andExpect(content().string(containsString("Entrenamiento Norte")))
            .andExpect(content().string(not(containsString("Clase reservada del sur"))));
        mvc.perform(get(REPORTS + "/export").session(northStaff).param("tipo", "SUBSCRIPTIONS"))
            .andExpect(status().isOk()).andExpect(content().string(containsString("'=2+2")))
            .andExpect(content().string(not(containsString("Plan reservado del sur"))));
        mvc.perform(get(REPORTS + "/export").session(login(identity(north, TRAINER), north)).param("tipo", "GROWTH"))
            .andExpect(status().isForbidden());
    }

    @Test
    void dosTrabajadoresEntreganUnaVezPorVencimientoYUsanLaFechaLocal() throws Exception {
        GlobalIdentity first = identity(north, MEMBER);
        GlobalIdentity second = identity(south, MEMBER);
        int northSubscription = fixtureSubscription(northStaff, first, "Plan Tokio");
        int southSubscription = fixtureSubscription(southStaff, second, "Plan Honolulu");
        when(mail.enviar(anyString(), anyString(), anyString())).thenReturn(true);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var a = executor.submit(() -> { start.await(); notices.process(FIRST_RUN); return null; });
            var b = executor.submit(() -> { start.await(); notices.process(FIRST_RUN); return null; });
            start.countDown();
            a.get(20, TimeUnit.SECONDS);
            b.get(20, TimeUnit.SECONDS);
        }
        verify(mail, times(1)).enviar(eq(first.getEmail()), anyString(), argThat(body ->
            body.contains("Plan Tokio") && body.contains("Gimnasio Tokio") && body.contains("2030-01-11")));
        verify(mail, never()).enviar(eq(second.getEmail()), anyString(), anyString());
        assertThat(statusOf(north.getId(), northSubscription)).isEqualTo("SENT");
        mvc.perform(get(REPORTS + "/notices").session(northStaff).param("estado", "SENT"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].estado").value("SENT"))
            .andExpect(content().string(not(containsString(first.getEmail()))));
        mvc.perform(get(REPORTS + "/notices").session(southStaff).param("estado", "SENT"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get(REPORTS + "/notices").session(login(first, north))).andExpect(status().isForbidden());

        notices.process(FIRST_RUN.plusSeconds(86400));
        notices.process(FIRST_RUN.plusSeconds(86400));
        verify(mail, times(1)).enviar(eq(first.getEmail()), anyString(), anyString());
        verify(mail, times(1)).enviar(eq(second.getEmail()), anyString(), argThat(body ->
            body.contains("Plan Honolulu") && body.contains("Gimnasio Honolulu")));
        assertThat(statusOf(south.getId(), southSubscription)).isEqualTo("SENT");
        assertThatThrownBy(() -> jdbc.update("""
            INSERT INTO tenant_expiry_notice (tenant_id,subscription_id,expires_on,created_at)
            VALUES (?,?,?,UTC_TIMESTAMP(6))
            """, south.getId(), northSubscription, TEST_EXPIRY)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void reservaDescartaCambiosYNoReintentaUnaEntregaIncierta() throws Exception {
        GlobalIdentity changed = identity(north, MEMBER);
        GlobalIdentity uncertain = identity(north, MEMBER);
        int changedSubscription = fixtureSubscription(northStaff, changed, "Contrato renovado");
        int uncertainSubscription = fixtureSubscription(northStaff, uncertain, "Contrato fallido");
        LocalDate local = FIRST_RUN.atZone(ZoneId.of(north.getTimeZone())).toLocalDate();
        noticeStore.enqueue(north.getId(), local);
        jdbc.update("UPDATE suscripcion SET fecha_fin = ? WHERE idSuscripcion = ?", TEST_EXPIRY.plusDays(30),
            changedSubscription);
        when(mail.enviar(eq(uncertain.getEmail()), anyString(), anyString())).thenReturn(false);

        notices.process(FIRST_RUN);
        notices.process(FIRST_RUN);
        assertThat(statusOf(north.getId(), changedSubscription)).isEqualTo("DISCARDED");
        assertThat(statusOf(north.getId(), uncertainSubscription)).isEqualTo("UNCONFIRMED");
        verify(mail, never()).enviar(eq(changed.getEmail()), anyString(), anyString());
        verify(mail, times(1)).enviar(eq(uncertain.getEmail()), anyString(), anyString());
    }

    private String statusOf(long tenant, int subscription) {
        return jdbc.queryForObject("""
            SELECT status FROM tenant_expiry_notice WHERE tenant_id = ? AND subscription_id = ?
            """, String.class, tenant, subscription);
    }

    @Test
    void entregaUnaVezMedianteSmtpLocal() throws Exception {
        var member = identity(north, MEMBER);
        int subscription = fixtureSubscription(northStaff, member, "Plan SMTP local");
        try (var smtp = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
             var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            smtp.setSoTimeout(5000);
            var transfer = workers.submit(() -> {
                try (var socket = smtp.accept()) {
                    socket.setSoTimeout(5000);
                    var reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
                    var writer = new PrintWriter(socket.getOutputStream());
                    smtpReply(writer, "220 Local test SMTP");
                    var envelope = new StringBuilder();
                    for (String line; (line = reader.readLine()) != null;) {
                        if (line.startsWith("RCPT TO:")) envelope.append(line);
                        if (line.equals("DATA")) {
                            smtpReply(writer, "354 Finish with a dot");
                            while ((line = reader.readLine()) != null && !line.equals(".")) {
                                // Consume the message before acknowledging it.
                            }
                        } else if (line.equals("QUIT")) {
                            smtpReply(writer, "221 Bye");
                            break;
                        }
                        smtpReply(writer, "250 OK");
                    }
                    return envelope.toString();
                }
            });
            var sender = new JavaMailSenderImpl();
            sender.setHost("127.0.0.1");
            sender.setPort(smtp.getLocalPort());
            sender.getJavaMailProperties().setProperty("mail.smtp.timeout", "4000");
            sender.getJavaMailProperties().setProperty("mail.smtp.connectiontimeout", "4000");
            var beans = new StaticListableBeanFactory();
            beans.addBean("smtp", sender);
            var realMail = new NotificacionService(beans.getBeanProvider(JavaMailSender.class), "ritunex@example.test");
            when(mail.enviar(eq(member.getEmail()), anyString(), anyString())).thenAnswer(call ->
                realMail.enviar(call.getArgument(0), call.getArgument(1), call.getArgument(2)));
            notices.process(FIRST_RUN);
            notices.process(FIRST_RUN);
            assertThat(transfer.get(6, TimeUnit.SECONDS)).contains(member.getEmail());
            assertThat(statusOf(north.getId(), subscription)).isEqualTo("SENT");
            verify(mail, times(1)).enviar(eq(member.getEmail()), anyString(), anyString());
        }
    }

    private static void smtpReply(PrintWriter writer, String response) {
        writer.print(response + "\r\n");
        writer.flush();
    }

    private int fixtureSubscription(MockHttpSession staff, GlobalIdentity member, String name) throws Exception {
        int client = client(staff, member);
        int subscription = contract(staff, client, plan(staff, name, 2000));
        jdbc.update("UPDATE suscripcion SET fecha_inicio = ?, fecha_fin = ? WHERE idSuscripcion = ?",
            TEST_PERIOD_START, TEST_EXPIRY, subscription);
        return subscription;
    }

    private int plan(MockHttpSession staff, String name, int price) throws Exception {
        return created(write(post("/api/v1/plans"), staff, Map.of("nombre", name, "precioContrato", price,
            "duracionDias", 30, "incluyeClases", true)));
    }

    private int contract(MockHttpSession staff, int client, int plan) throws Exception {
        return created(write(post("/api/v1/subscriptions"), staff, Map.of("clienteId", client, "planId", plan)));
    }

    private int clazz(MockHttpSession staff, String name, int capacity) throws Exception {
        return created(write(post("/api/v1/classes"), staff, Map.of("nombre", name,
            "diaSemana", "MONDAY", "hora", "07:30", "capacidad", capacity, "duracionMinutos", 30)));
    }

    @Test
    void memberHomeShowsOnlyPersonalSubscriptionProfileAndEnrollments() throws Exception {
        var member = identity(north, MEMBER);
        int own = client(northStaff, member);
        var other = identity(north, MEMBER);
        int otherClient = client(northStaff, other);
        int externalClient = client(southStaff, identity(south, MEMBER));
        int planId = created(write(post("/api/v1/plans"), northStaff, Map.of(
            "nombre", "Plan propio", "beneficios", "Sesiones guiadas", "incluyeClases", true,
            "precioContrato", 49900, "duracionDias", 30)));
        int ownSubscription = contract(northStaff, own, planId);
        contract(northStaff, otherClient, plan(northStaff, "Plan privado de otro socio", 1900));
        contract(southStaff, externalClient, plan(southStaff, "Plan de otro gimnasio", 2900));
        int ownClass = clazz(northStaff, "Circuito propio", 7);
        int otherClass = clazz(northStaff, "Circuito ajeno", 7);
        int externalClass = clazz(southStaff, "Circuito de otro gimnasio", 7);
        write(post("/api/v1/classes/" + ownClass + "/enrollments"), northStaff, Map.of("clienteId", own))
            .andExpect(status().isCreated());
        write(post("/api/v1/classes/" + otherClass + "/enrollments"), northStaff, Map.of("clienteId", otherClient))
            .andExpect(status().isCreated());
        write(post("/api/v1/classes/" + externalClass + "/enrollments"), southStaff, Map.of("clienteId", externalClient))
            .andExpect(status().isCreated());
        LocalDate today = LocalDate.now(ZoneId.of(north.getTimeZone()));
        jdbc.update("UPDATE suscripcion SET fecha_fin = ? WHERE idSuscripcion = ?", today.plusDays(2), ownSubscription);
        write(post("/api/v1/plans/" + planId + "/deactivate"), northStaff, Map.of()).andExpect(status().isOk());

        var session = login(member, north);
        String dashboard = "/api/v1/clients/me/dashboard";
        mvc.perform(get(dashboard).session(session).param("clienteId", String.valueOf(otherClient)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.nombre").value("Cliente"))
            .andExpect(jsonPath("$.suscripcion.plan").value("Plan propio"))
            .andExpect(jsonPath("$.suscripcion.beneficios").value("Sesiones guiadas"))
            .andExpect(jsonPath("$.suscripcion.beneficiosContratados").value("Sesiones guiadas"))
            .andExpect(jsonPath("$.suscripcion.beneficiosRegistrados").value(true))
            .andExpect(jsonPath("$.suscripcion.id").value(ownSubscription))
            .andExpect(jsonPath("$.suscripcion.diasRestantes").value(2))
            .andExpect(jsonPath("$.suscripcion.proximaAVencer").value(true))
            .andExpect(jsonPath("$.proximas.length()").value(1))
            .andExpect(jsonPath("$.proximas[0].clase.id").value(ownClass))
            .andExpect(content().string(not(containsString("ajeno"))))
            .andExpect(content().string(not(containsString("otro gimnasio"))))
            .andExpect(content().string(not(containsString(member.getEmail()))));
        mvc.perform(get("/api/v1/clients/me").session(session))
            .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(member.getEmail()))
            .andExpect(jsonPath("$.documento").doesNotExist()).andExpect(jsonPath("$.identityId").doesNotExist());
        mvc.perform(get("/api/v1/clients/" + otherClient).session(session)).andExpect(status().isNotFound());
        mvc.perform(get(dashboard).session(session).header("X-Fortiva-Tenant", south.getSlug()))
            .andExpect(status().isConflict());
        mvc.perform(get(dashboard).session(northStaff)).andExpect(status().isForbidden());
        mvc.perform(get(dashboard).session(login(identity(north, TRAINER), north))).andExpect(status().isForbidden());
        jdbc.update("UPDATE suscripcion SET estado = 'CANCELADA' WHERE idSuscripcion = ?", ownSubscription);
        mvc.perform(get(dashboard).session(session)).andExpect(status().isOk())
            .andExpect(jsonPath("$.suscripcion").doesNotExist()).andExpect(jsonPath("$.proximas.length()").value(1));
    }

    @Test
    void plataformaGestionaAccesoYAuditoriaSinPrivilegiosOperativos() throws Exception {
        String base = "/api/v1/platform";
        var platform = identity(north, TRAINER, "mfa-report@example.test");
        jdbc.update("DELETE FROM tenant_membership WHERE identity_id = ?", platform.getId());
        jdbc.update("UPDATE global_identity SET platform_role = 'SUPER_ADMIN' WHERE id = ?", platform.getId());
        var session = new MockHttpSession();
        write(post(AUTH + "/login"), session, Map.of("email", platform.getEmail(), "password", PASSWORD))
            .andExpect(status().isNoContent());
        mvc.perform(get(base + "/dashboard")).andExpect(status().isUnauthorized());
        mvc.perform(get(base + "/dashboard").session(northStaff)).andExpect(status().isForbidden());
        mvc.perform(get(base + "/dashboard").session(session)).andExpect(status().isForbidden());
        verifyMfa(session);
        mvc.perform(get(base + "/dashboard").session(session)).andExpect(status().isOk());
        mvc.perform(get(base + "/gyms").session(session)).andExpect(status().isOk());
        mvc.perform(get(base + "/identities").session(session)).andExpect(status().isOk());
        write(post(AUTH + "/gym"), session, Map.of("slug", north.getSlug())).andExpect(status().isForbidden());
        var owner = identity(south, GYM_OWNER);
        var input = Map.of("slug", "plataforma-" + UUID.randomUUID().toString().substring(0, 8),
            "gym", Map.of("name", "Gimnasio nuevo", "zone", "America/Bogota"), "ownerId", owner.getId());
        mvc.perform(post(base + "/gyms").session(session).contentType("application/json").content(json.writeValueAsString(input)))
            .andExpect(status().isForbidden());
        var response = write(post(base + "/gyms"), session, input).andExpect(status().isOk()).andReturn();
        long id = json.readTree(response.getResponse().getContentAsString()).path("id").asLong();
        var ownerSession = new MockHttpSession();
        write(post(AUTH + "/login"), ownerSession, Map.of("email", owner.getEmail(), "password", PASSWORD))
            .andExpect(status().isNoContent());
        write(post(AUTH + "/gym"), ownerSession, Map.of("slug", input.get("slug"))).andExpect(status().isOk());
        write(put(base + "/gyms/" + id + "/memberships/" + owner.getId()), session,
            Map.of("role", "GYM_OWNER", "status", "SUSPENDED")).andExpect(status().isConflict());
        write(put(base + "/gyms/" + id + "/status"), session, Map.of("status", "SUSPENDED")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/reports/dashboard").session(ownerSession)).andExpect(status().isForbidden());
        write(post(AUTH + "/gym"), ownerSession, Map.of("slug", south.getSlug())).andExpect(status().isOk());
        mvc.perform(get("/api/v1/reports/dashboard").session(ownerSession)).andExpect(status().isOk());
        mvc.perform(get(base + "/audit").session(session)).andExpect(status().isOk())
            .andExpect(jsonPath("$.items[0].action").value("GYM_STATUS"))
            .andExpect(jsonPath("$.items[0].actorId").value(platform.getId()))
            .andExpect(jsonPath("$.items[0].after").value("SUSPENDED"));
        jdbc.update("UPDATE global_identity SET platform_role = NULL WHERE id = ?", platform.getId());
        mvc.perform(get(base + "/audit").session(session)).andExpect(status().isForbidden());
    }

    @Test
    void pagosParcialesSonIdempotentesYAisladosInclusoConSolicitudesConcurrentes() throws Exception {
        String path = "/api/v1/payments";
        var member = identity(north, MEMBER);
        int own = client(northStaff, member);
        int subscription = contract(northStaff, own, plan(northStaff, "Pago parcial", 100));
        MockHttpSession staffA = login(identity(north, GYM_ADMIN), north);
        MockHttpSession staffB = login(identity(north, GYM_OWNER), north);
        LocalDate today = LocalDate.now(ZoneId.of(north.getTimeZone()));
        Map<String, Object> payment = Map.of("subscriptionId", subscription, "method", "CASH",
            "amount", "65.15", "receivedOn", today, "requestKey", UUID.randomUUID());
        var first = write(post(path), staffA, payment).andExpect(status().isOk()).andReturn();
        long paymentId = json.readTree(first.getResponse().getContentAsString()).path("id").asLong();
        write(post(path), staffA, payment).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(paymentId));
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var start = new CountDownLatch(1);
            var a = executor.submit(() -> {
                start.await();
                return write(post(path), staffA, Map.of("subscriptionId", subscription, "method", "TRANSFER",
                    "amount", "34.85", "receivedOn", today, "requestKey", UUID.randomUUID())).andReturn().getResponse().getStatus();
            });
            var b = executor.submit(() -> {
                start.await();
                return write(post(path), staffB, Map.of("subscriptionId", subscription, "method", "CARD",
                    "amount", "34.85", "receivedOn", today, "requestKey", UUID.randomUUID())).andReturn().getResponse().getStatus();
            });
            start.countDown();
            assertThat(List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS))).containsExactlyInAnyOrder(200, 409);
        }
        mvc.perform(get(path + "/subscriptions/" + subscription + "/balance").session(login(member, north)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.outstanding").value(0));
        mvc.perform(get(path + "/" + paymentId + "/receipt").session(southStaff)).andExpect(status().isNotFound());
        var other = identity(north, MEMBER);
        int otherClient = client(northStaff, other);
        mvc.perform(get(path).session(login(other, north)).param("clientId", String.valueOf(own)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        assertThat(otherClient).isNotEqualTo(own);
        write(post(path + "/" + paymentId + "/void"), northStaff, Map.of("reason", "Registro errado"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("VOIDED"));
        mvc.perform(get(path + "/summary").session(northStaff)).andExpect(status().isOk())
            .andExpect(jsonPath("$.received").value(34.85)).andExpect(jsonPath("$.outstanding").value(65.15));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM gym_payment WHERE id=? AND voided_by IS NOT NULL",
            Long.class, paymentId)).isEqualTo(1);
    }

    @Test
    void asistenciaValidaSuscripcionEvitaDuplicadosYConsumeQrUnaVez() throws Exception {
        String path = "/api/v1/attendance";
        var member = identity(north, MEMBER);
        int own = client(northStaff, member);
        var memberSession = login(member, north);
        Map<String,Object> input = Map.of("clientId", own, "requestKey", UUID.randomUUID());
        write(post(path + "/check-ins"), northStaff, input).andExpect(status().isConflict());
        contract(northStaff, own, plan(northStaff, "Ingreso", 100));
        MockHttpSession staffB = login(identity(north, GYM_ADMIN), north);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var start = new CountDownLatch(1);
            var a = executor.submit(() -> {
                start.await();
                return write(post(path + "/check-ins"), northStaff, input).andReturn().getResponse().getStatus();
            });
            var b = executor.submit(() -> {
                start.await();
                return write(post(path + "/check-ins"), staffB, Map.of("clientId", own, "requestKey", UUID.randomUUID()))
                    .andReturn().getResponse().getStatus();
            });
            start.countDown();
            assertThat(List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS))).containsExactlyInAnyOrder(200, 409);
        }
        var list = mvc.perform(get(path).session(memberSession)).andExpect(jsonPath("$.total").value(1)).andReturn();
        long visit = json.readTree(list.getResponse().getContentAsString()).path("items").get(0).path("id").asLong();
        write(post(path + "/" + visit + "/checkout"), northStaff, Map.of())
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CLOSED"));
        var issued = write(post(path + "/tokens"), northStaff, Map.of("clientId", own)).andExpect(status().isOk()).andReturn();
        String token = json.readTree(issued.getResponse().getContentAsString()).path("token").asText();
        var other = identity(north, MEMBER);
        client(northStaff, other);
        write(post(path + "/redeem"), login(other, north), Map.of("token", token)).andExpect(status().isConflict());
        write(post(path + "/redeem"), memberSession, Map.of("token", token)).andExpect(status().isOk());
        write(post(path + "/redeem"), memberSession, Map.of("token", token)).andExpect(status().isConflict());
        write(post(path + "/reconcile"), memberSession, Map.of("token", token))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("OPEN"));
        write(post(path + "/reconcile"), login(other, north), Map.of("token", token)).andExpect(status().isNotFound());
        String platform = "/api/v1/platform/dashboard";
        var admin = identity(north, TRAINER, "mfa-attendance@example.test");
        jdbc.update("UPDATE global_identity SET platform_role='SUPER_ADMIN' WHERE id=?", admin.getId());
        var globalSession = login(admin, north);
        verifyMfa(globalSession);
        mvc.perform(get(platform).session(globalSession)).andExpect(status().isOk());
        mvc.perform(get(path).session(globalSession)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/payments").session(globalSession)).andExpect(status().isForbidden());
        write(post(path + "/" + visit + "/void"), northStaff, Map.of("reason", "Corrección de prueba"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("VOIDED"));
        mvc.perform(get(path + "/summary").session(northStaff)).andExpect(status().isOk())
            .andExpect(jsonPath("$.daily").value(1));
        mvc.perform(get(path).session(southStaff).param("clientId", String.valueOf(own)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void muestraSoloLasSuscripcionesVigentesDelSocioSolicitado() throws Exception {
        int northClient = client(northStaff, identity(north, MEMBER));
        int plan = plan(northStaff, "Plan filtro", 3000);
        int subscription = contract(northStaff, northClient, plan);
        var request = get("/api/v1/subscriptions").session(northStaff)
            .param("clienteId", String.valueOf(northClient)).param("vigente", "true");
        mvc.perform(request).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1));
        LocalDate today = LocalDate.now(ZoneId.of(north.getTimeZone()));
        jdbc.update("UPDATE suscripcion SET fecha_inicio = ?, fecha_fin = ? WHERE idSuscripcion = ?",
            today.minusDays(30), today, subscription);
        mvc.perform(request).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/v1/subscriptions").session(northStaff).param("clienteId", String.valueOf(northClient)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].estado").value("VENCIDA"));
        mvc.perform(get("/api/v1/subscriptions").session(southStaff)
                .param("clienteId", String.valueOf(northClient)).param("vigente", "true"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void filtraEntrenadoresYRestringeClasesYAlumnosAlPerfilAutorizado() throws Exception {
        GlobalIdentity coach = identity(north, TRAINER);
        GlobalIdentity other = identity(north, TRAINER);
        GlobalIdentity student = identity(north, MEMBER);
        int trainerId = created(write(post("/api/v1/trainers"), northStaff, Map.of(
            "email", coach.getEmail(), "profile", Map.of("nombre", "Entrenadora", "especialidad", "Fuerza", "telefono", "5550100"))));
        int otherId = created(write(post("/api/v1/trainers"), northStaff, Map.of(
            "email", other.getEmail(), "profile", Map.of("nombre", "Otro entrenador"))));
        int clientId = client(northStaff, student);
        contract(northStaff, clientId, plan(northStaff, "Plan para entrenar", 3000));
        for (String name : List.of("Circuito uno", "Circuito dos")) {
            int clazz = created(write(post("/api/v1/classes"), northStaff, Map.of(
                "nombre", name, "diaSemana", "MONDAY", "hora", "07:30", "capacidad", 5,
                "duracionMinutos", 30, "entrenadorId", trainerId)));
            write(post("/api/v1/classes/" + clazz + "/enrollments"), northStaff, Map.of("clienteId", clientId))
                .andExpect(status().isCreated());
        }

        mvc.perform(get("/api/v1/trainers").session(northStaff).param("q", "Fuerza")
                .param("estadoMembresia", "ACTIVE").param("size", "1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].estadoMembresia").value("ACTIVE"))
            .andExpect(jsonPath("$.items[0].email").doesNotExist())
            .andExpect(jsonPath("$.items[0].identityId").doesNotExist())
            .andExpect(jsonPath("$.items[0].telefono").doesNotExist())
            .andExpect(jsonPath("$.items[0].horario").doesNotExist());
        var coachSession = login(coach, north);
        created(write(post("/api/v1/workouts"), coachSession, Map.of(
            "clienteId", clientId, "rutina", Map.of("nombre", "Fuerza del lunes"))));
        clazz(southStaff, "Clase ajena", 10);
        mvc.perform(get("/api/v1/trainers/me/dashboard").session(coachSession))
            .andExpect(status().isOk()).andExpect(jsonPath("$.alumnos").value(1))
            .andExpect(jsonPath("$.clases").value(2)).andExpect(jsonPath("$.inscripciones").value(2))
            .andExpect(jsonPath("$.rutinas").value(1)).andExpect(jsonPath("$.proximas.length()").value(2))
            .andExpect(jsonPath("$.proximas[0].clase.diaSemana").value("MONDAY"))
            .andExpect(jsonPath("$.proximas[0].fecha").isString())
            .andExpect(content().string(not(containsString("Clase ajena"))))
            .andExpect(content().string(not(containsString(student.getEmail()))));
        mvc.perform(get("/api/v1/trainers/me/dashboard").session(coachSession)
                .header("X-Fortiva-Tenant", south.getSlug()))
            .andExpect(status().isConflict());
        mvc.perform(get("/api/v1/trainers/me").session(coachSession))
            .andExpect(status().isOk()).andExpect(jsonPath("$.telefono").value("5550100"));
        String assigned = "/api/v1/trainers/" + trainerId;
        mvc.perform(get(assigned + "/classes").session(coachSession).param("size", "1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(2))
            .andExpect(jsonPath("$.items.length()").value(1));
        mvc.perform(get(assigned + "/students").session(northStaff))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].id").value(clientId))
            .andExpect(jsonPath("$.items[0].email").doesNotExist());
        mvc.perform(get(assigned + "/students").session(coachSession)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/trainers/" + otherId + "/students").session(coachSession)).andExpect(status().isNotFound());
        mvc.perform(get(assigned + "/students").session(southStaff)).andExpect(status().isNotFound());
        mvc.perform(get(assigned + "/classes").session(login(student, north))).andExpect(status().isForbidden());

        jdbc.update("UPDATE tenant_membership SET status = 'SUSPENDED' WHERE tenant_id = ? AND identity_id = ?",
            north.getId(), student.getId());
        mvc.perform(get(assigned + "/students").session(coachSession))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/v1/trainers/me/dashboard").session(coachSession))
            .andExpect(status().isOk()).andExpect(jsonPath("$.alumnos").value(0))
            .andExpect(jsonPath("$.rutinas").value(0));
    }

    @Test
    void dashboardPersonalRequiereRolYPerfilEntrenador() throws Exception {
        String dashboard = "/api/v1/trainers/me/dashboard";
        mvc.perform(get(dashboard).session(northStaff)).andExpect(status().isForbidden());
        mvc.perform(get(dashboard).session(login(identity(north, MEMBER), north))).andExpect(status().isForbidden());
        mvc.perform(get(dashboard).session(login(identity(north, TRAINER), north))).andExpect(status().isNotFound());
    }

    @Test
    void verifiesSelectedGymWithoutAllowingHeaderToSelectIt() throws Exception {
        GlobalIdentity manager = identity(north, GYM_OWNER);
        memberships.saveAndFlush(new TenantMembership(manager, south, GYM_ADMIN, TenantMembership.Status.ACTIVE));
        MockHttpSession session = login(manager, north);
        write(post(AUTH + "/gym"), session, Map.of("slug", south.getSlug())).andExpect(status().isOk());

        mvc.perform(get(REPORTS + "/dashboard").session(session).header("X-Fortiva-Tenant", north.getSlug()))
            .andExpect(status().isConflict());
        var draft = Map.of("nombre", "Clase de prueba", "capacidad", 4,
            "diaSemana", "MONDAY", "hora", "07:30", "duracionMinutos", 30);
        write(post("/api/v1/classes").header("X-Fortiva-Tenant", north.getSlug()), session, draft)
            .andExpect(status().isConflict());
        mvc.perform(get(REPORTS + "/dashboard").session(session).header("X-Fortiva-Tenant", south.getSlug()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.zonaHoraria").value("Pacific/Honolulu"))
            .andExpect(jsonPath("$.clases").value(0))
            .andExpect(header().string("Referrer-Policy", "no-referrer"))
            .andExpect(header().string("Content-Security-Policy", containsString("default-src 'none'")));
        mvc.perform(post(AUTH + "/gym").session(session).contentType("application/json")
                .content(json.writeValueAsString(Map.of("slug", north.getSlug()))))
            .andExpect(status().isForbidden());
    }

    @Test
    void revalidatesRoleMembershipAndCredentialsDuringTheSameSession() throws Exception {
        GlobalIdentity manager = identity(north, GYM_OWNER);
        jdbc.update("UPDATE global_identity SET platform_role = 'SUPER_ADMIN' WHERE id = ?", manager.getId());
        MockHttpSession session = login(manager, north);
        mvc.perform(get(REPORTS + "/dashboard").session(session)).andExpect(status().isOk());
        write(post(AUTH + "/gym"), session, Map.of("slug", south.getSlug())).andExpect(status().isForbidden());
        write(post(AUTH + "/gym"), session, Map.of("slug", north.getSlug())).andExpect(status().isOk());
        jdbc.update("UPDATE tenant_membership SET role = 'MEMBER' WHERE tenant_id = ? AND identity_id = ?",
            north.getId(), manager.getId());
        mvc.perform(get(REPORTS + "/dashboard").session(session)).andExpect(status().isForbidden());
        jdbc.update("UPDATE tenant_membership SET status = 'SUSPENDED' WHERE tenant_id = ? AND identity_id = ?",
            north.getId(), manager.getId());
        mvc.perform(get("/api/v1/plans").session(session)).andExpect(status().isForbidden());
        jdbc.update("UPDATE global_identity SET credential_version = credential_version + 1 WHERE id = ?", manager.getId());
        mvc.perform(get(AUTH + "/gyms").session(session)).andExpect(status().isUnauthorized());
    }

    private GlobalIdentity identity(Tenant gym, TenantMembership.Role role) {
        return identity(gym, role, UUID.randomUUID() + "@example.test");
    }

    private GlobalIdentity identity(Tenant gym, TenantMembership.Role role, String email) {
        var identity = new GlobalIdentity(email);
        identity.replacePasswordHash(encoder.encode(PASSWORD));
        identities.saveAndFlush(identity);
        memberships.saveAndFlush(new TenantMembership(identity, gym, role, TenantMembership.Status.ACTIVE));
        return identity;
    }

    private void verifyMfa(MockHttpSession session) throws Exception {
        var seed = "12345678901234567890".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        String code = PlatformMfa.code(seed, Instant.now().getEpochSecond() / 30);
        write(post(AUTH + "/platform-mfa"), session, Map.of("code", code)).andExpect(status().isNoContent());
        write(post(AUTH + "/platform-mfa"), session, Map.of("code", code)).andExpect(status().isUnauthorized());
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

    private int created(ResultActions actions) throws Exception {
        var response = actions.andExpect(status().isCreated()).andReturn();
        return json.readTree(response.getResponse().getContentAsString()).path("id").asInt();
    }

    private ResultActions write(MockHttpServletRequestBuilder request, MockHttpSession session, Object body)
            throws Exception {
        var csrf = mvc.perform(get(AUTH + "/csrf").session(session)).andExpect(status().isOk()).andReturn();
        var token = json.readTree(csrf.getResponse().getContentAsString());
        return mvc.perform(request.session(session).contentType("application/json")
            .header(token.path("headerName").asText(), token.path("token").asText()).content(json.writeValueAsString(body)));
    }
}
