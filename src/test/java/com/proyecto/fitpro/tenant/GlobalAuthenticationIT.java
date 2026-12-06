package com.proyecto.fitpro.tenant;

import tools.jackson.databind.ObjectMapper;
import com.proyecto.fitpro.model.Cliente;
import com.proyecto.fitpro.repository.ClienteRepository;
import com.proyecto.fitpro.service.NotificacionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.server.ResponseStatusException;
import com.proyecto.fitpro.MySqlTestImage;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@ActiveProfiles("prod")
@SpringBootTest(properties = {
    "spring.flyway.enabled=true",
    "spring.config.import=optional:classpath:/global-auth-it-inexistente.properties"
})
@AutoConfigureMockMvc
class GlobalAuthenticationIT {

    @Container
    private static final MySQLContainer MYSQL = new MySQLContainer(MySqlTestImage.name())
        .withDatabaseName("fortiva_auth")
        .withUsername("fortiva_test")
        .withPassword(UUID.randomUUID().toString())
        .withUrlParam("sslMode", "DISABLED")
        .withUrlParam("allowPublicKeyRetrieval", "true");

    private static final String API = "/api/v1/auth";
    private static final String PASSWORD = "clave-mock-inicial1";
    private static final String NEW_PASSWORD = "clave-mock-nueva2";

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
    }

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private GlobalIdentityRepository identities;
    @Autowired private TenantRepository tenants;
    @Autowired private TenantMembershipRepository memberships;
    @Autowired private ClienteRepository clientes;
    @Autowired private PasswordEncoder encoder;
    @Autowired private GlobalPasswordRecovery recovery;
    @Autowired private AccountLinks links;
    @MockitoBean private NotificacionService mail;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void autenticaConBCryptRotaLaSesionYSeparaLasRutasLegadas() throws Exception {
        GlobalIdentity identity = identity("acceso@example.test");
        Tenant gym = gym("acceso");
        membership(identity, gym, TenantMembership.Role.MEMBER);
        var session = new MockHttpSession();

        mvc.perform(post(API + "/login").session(session).contentType("application/json")
                .content(json.writeValueAsString(Map.of("email", identity.getEmail(), "password", PASSWORD))))
            .andExpect(status().isForbidden());
        postJson(session, "/login", Map.of("email", identity.getEmail(), "password", "incorrecta"))
            .andExpect(status().isUnauthorized());
        String previousSessionId = session.getId();
        login(session, "ACCESO@example.test", PASSWORD);
        assertThat(session.getId()).isNotEqualTo(previousSessionId);

        mvc.perform(get(API + "/gyms").session(session))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].slug").value(gym.getSlug()));
        mvc.perform(get("/cliente/panel").session(session)).andExpect(status().is3xxRedirection());

        postJson(session, "/gym", Map.of("slug", gym.getSlug())).andExpect(status().isOk());
        postJson(session, "/logout", Map.of()).andExpect(status().isNoContent());
        mvc.perform(get(API + "/gyms").session(session)).andExpect(status().isUnauthorized());
    }

    @Test
    void revalidaGimnasioMembresiaEIdentidadEnUnaSesionExistente() throws Exception {
        GlobalIdentity identity = identity("revocacion@example.test");
        Tenant north = gym("revocacion-norte");
        Tenant south = gym("revocacion-sur");
        TenantMembership access = membership(identity, north, TenantMembership.Role.GYM_ADMIN);
        MockHttpSession session = login(identity);
        postJson(session, "/gym", Map.of("slug", south.getSlug())).andExpect(status().isForbidden());
        postJson(session, "/gym", Map.of("slug", north.getSlug(), "role", "SUPER_ADMIN"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("GYM_ADMIN"));

        north.changeStatus(Tenant.Status.SUSPENDED);
        tenants.saveAndFlush(north);
        mvc.perform(get(API + "/gym").session(session)).andExpect(status().isForbidden());
        north.changeStatus(Tenant.Status.ACTIVE);
        tenants.saveAndFlush(north);

        postJson(session, "/gym", Map.of("slug", north.getSlug())).andExpect(status().isOk());
        access.changeStatus(TenantMembership.Status.REVOKED);
        memberships.saveAndFlush(access);
        mvc.perform(get(API + "/gym").session(session)).andExpect(status().isForbidden());

        var untouchedSession = login(identity);
        identity.changeStatus(GlobalIdentity.Status.DISABLED);
        identity = identities.saveAndFlush(identity);
        mvc.perform(get(API + "/gyms").session(session)).andExpect(status().isUnauthorized());
        identity.changeStatus(GlobalIdentity.Status.ACTIVE);
        identities.saveAndFlush(identity);
        mvc.perform(get(API + "/gyms").session(session)).andExpect(status().isUnauthorized());
        mvc.perform(get(API + "/gyms").session(untouchedSession)).andExpect(status().isUnauthorized());
    }

    @Test
    void unaInvitacionNuevaConcedeSoloElRolRegistradoYSeConsumeUnaVez() throws Exception {
        GlobalIdentity owner = identity("anfitrion@example.test");
        Tenant gym = gym("invitacion-nueva");
        membership(owner, gym, TenantMembership.Role.GYM_OWNER);
        MockHttpSession session = login(owner);
        postJson(session, "/gym", Map.of("slug", gym.getSlug())).andExpect(status().isOk());

        String email = "nuevo-socio@example.test";
        postJson(session, "/invitations", Map.of("email", email, "role", "SUPER_ADMIN"))
            .andExpect(status().isBadRequest());
        postJson(session, "/invitations", Map.of("email", email, "role", "GYM_OWNER"))
            .andExpect(status().isForbidden());
        postJson(session, "/invitations", Map.of("email", email, "role", "MEMBER"))
            .andExpect(status().isAccepted()).andExpect(result -> assertThat(result.getResponse().getContentAsString()).isEmpty());
        String token = mailToken(email);
        assertThat(jdbc.queryForObject("SELECT token_hash FROM tenant_invitation WHERE email = ?", String.class, email))
            .isEqualTo(AuthToken.hash(token)).isNotEqualTo(token);

        var recipient = new MockHttpSession();
        postJson(recipient, "/invitations/accept", Map.of("token", token, "password", PASSWORD,
                "role", "GYM_OWNER", "tenantId", Long.MAX_VALUE))
            .andExpect(status().isNoContent());
        postJson(recipient, "/invitations/accept", Map.of("token", token, "password", NEW_PASSWORD))
            .andExpect(status().isBadRequest());

        login(recipient, email, PASSWORD);
        postJson(recipient, "/gym", Map.of("slug", gym.getSlug()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("MEMBER"));
        postJson(recipient, "/invitations", Map.of("email", "otro@example.test", "role", "MEMBER"))
            .andExpect(status().isForbidden());
    }

    @Test
    void unaInvitacionExistenteExigeLaCuentaDestinatariaYRevalidaAlEmisor() throws Exception {
        GlobalIdentity owner = identity("emisor@example.test");
        GlobalIdentity recipient = identity("destinatario@example.test");
        GlobalIdentity outsider = identity("intruso@example.test");
        Tenant gym = gym("invitacion-existente");
        TenantMembership issuerAccess = membership(owner, gym, TenantMembership.Role.GYM_ADMIN);
        var ownerSession = login(owner);
        postJson(ownerSession, "/gym", Map.of("slug", gym.getSlug())).andExpect(status().isOk());
        postJson(ownerSession, "/invitations", Map.of("email", recipient.getEmail(), "role", "TRAINER"))
            .andExpect(status().isAccepted());
        String token = mailToken(recipient.getEmail());

        postJson(new MockHttpSession(), "/invitations/accept", Map.of("token", token, "password", NEW_PASSWORD))
            .andExpect(status().isForbidden());
        postJson(login(outsider), "/invitations/accept", Map.of("token", token))
            .andExpect(status().isForbidden());
        var recipientSession = login(recipient);
        postJson(recipientSession, "/invitations/accept", Map.of("token", token, "password", NEW_PASSWORD))
            .andExpect(status().isNoContent());
        assertThat(encoder.matches(PASSWORD, identities.findById(recipient.getId()).orElseThrow().passwordHash())).isTrue();

        String unacceptedEmail = "sin-aceptar@example.test";
        postJson(ownerSession, "/invitations", Map.of("email", unacceptedEmail, "role", "MEMBER"))
            .andExpect(status().isAccepted());
        String unaccepted = mailToken(unacceptedEmail);
        issuerAccess.changeStatus(TenantMembership.Status.REVOKED);
        memberships.saveAndFlush(issuerAccess);
        postJson(new MockHttpSession(), "/invitations/accept", Map.of("token", unaccepted, "password", PASSWORD))
            .andExpect(status().isBadRequest());
        assertThat(identities.findByEmail(unacceptedEmail)).isEmpty();
    }

    @Test
    void recuperacionConcurrenteTieneUnSoloGanadorYRevocaSesiones() throws Exception {
        GlobalIdentity identity = identity("recuperacion@example.test");
        MockHttpSession session = login(identity);
        postJson(new MockHttpSession(), "/password/forgot", Map.of("email", "desconocido@example.test"))
            .andExpect(status().isAccepted());
        postJson(new MockHttpSession(), "/password/forgot", Map.of("email", identity.getEmail()))
            .andExpect(status().isAccepted());
        String token = mailToken(identity.getEmail());

        var start = new CountDownLatch(1);
        Callable<Boolean> reset = () -> {
            start.await();
            try {
                recovery.reset(token, NEW_PASSWORD);
                return true;
            } catch (ResponseStatusException e) {
                return false;
            }
        };
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(reset);
            var second = executor.submit(reset);
            start.countDown();
            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                .containsExactlyInAnyOrder(true, false);
        }
        mvc.perform(get(API + "/gyms").session(session)).andExpect(status().isUnauthorized());
        postJson(session, "/login", Map.of("email", identity.getEmail(), "password", PASSWORD))
            .andExpect(status().isUnauthorized());
        login(session, identity.getEmail(), NEW_PASSWORD);
    }

    @Test
    void unCodigoVencidoNoPuedeCrearUnaCuenta() throws Exception {
        GlobalIdentity owner = identity("vencimiento@example.test");
        Tenant gym = gym("vencimiento");
        membership(owner, gym, TenantMembership.Role.GYM_OWNER);
        var ownerSession = login(owner);
        postJson(ownerSession, "/gym", Map.of("slug", gym.getSlug())).andExpect(status().isOk());
        String email = "invitacion-vencida@example.test";
        postJson(ownerSession, "/invitations", Map.of("email", email, "role", "MEMBER")).andExpect(status().isAccepted());
        String token = mailToken(email);
        jdbc.update("UPDATE tenant_invitation SET expires_at = UTC_TIMESTAMP(6) WHERE token_hash = ?", AuthToken.hash(token));

        postJson(new MockHttpSession(), "/invitations/accept", Map.of("token", token, "password", PASSWORD))
            .andExpect(status().isBadRequest());
        assertThat(identities.findByEmail(email)).isEmpty();
    }

    @Test
    void enlazaUnaCuentaLegadaSoloConPruebaDeSuContrasenaYSinTransferirPermisos() throws Exception {
        GlobalIdentity identity = identity("legado@example.test");
        Cliente legacy = new Cliente();
        legacy.setNombre("Perfil");
        legacy.setApellido("Legado");
        legacy.setEmail(identity.getEmail());
        legacy.setPassword(encoder.encode(NEW_PASSWORD));
        legacy = clientes.saveAndFlush(legacy);
        var session = login(identity);
        int id = legacy.getIdCliente();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM global_legacy_link WHERE legacy_id = ?", Integer.class, id))
            .isZero();

        postJson(session, "/legacy-links", Map.of("source", "CLIENTE", "legacyId", id, "password", PASSWORD))
            .andExpect(status().isUnauthorized());
        postJson(session, "/legacy-links", Map.of("source", "CLIENTE", "legacyId", id, "password", NEW_PASSWORD))
            .andExpect(status().isCreated());
        postJson(session, "/legacy-links", Map.of("source", "CLIENTE", "legacyId", id, "password", NEW_PASSWORD))
            .andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("""
            SELECT identity_id FROM global_legacy_link WHERE source = 'CLIENTE' AND legacy_id = ?
            """, Long.class, id)).isEqualTo(identity.getId());
        mvc.perform(get(API + "/gyms").session(session)).andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void oidcSeResuelvePorEmisorYSujetoNuncaPorCorreo() {
        GlobalIdentity identity = identity("oidc@example.test");
        OidcUser user = google("https://accounts.google.com", "oidc-fixture", identity.getEmail());
        assertThat(links.findVerifiedGoogle(user)).isEmpty();

        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(
            GlobalCredentials.principal(identity), null, "ROLE_IDENTITY"));
        links.linkVerifiedGoogle(user);

        assertThat(links.findVerifiedGoogle(google("https://accounts.google.com", "oidc-fixture", "otro@example.test")))
            .contains(GlobalCredentials.principal(identity));
        assertThat(links.findVerifiedGoogle(google("https://accounts.google.com", "otro-subject", identity.getEmail())))
            .isEmpty();
        assertThatThrownBy(() -> links.findVerifiedGoogle(google("https://example.test", "oidc-fixture", identity.getEmail())))
            .isInstanceOf(BadCredentialsException.class);
    }

    private OidcUser google(String issuer, String subject, String email) {
        OidcIdToken token = OidcIdToken.withTokenValue("identificador-oidc-de-prueba")
            .claim("iss", issuer).subject(subject).claim("email", email)
            .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
        return new DefaultOidcUser(List.of(new SimpleGrantedAuthority("OIDC_USER")), token);
    }

    private GlobalIdentity identity(String email) {
        GlobalIdentity identity = new GlobalIdentity(email);
        identity.replacePasswordHash(encoder.encode(PASSWORD));
        return identities.saveAndFlush(identity);
    }

    private Tenant gym(String slug) {
        return tenants.saveAndFlush(new Tenant("Gimnasio de pruebas", slug, ZoneId.of("America/Bogota")));
    }

    private TenantMembership membership(GlobalIdentity identity, Tenant gym, TenantMembership.Role role) {
        return memberships.saveAndFlush(new TenantMembership(identity, gym, role, TenantMembership.Status.ACTIVE));
    }

    private String mailToken(String email) {
        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(mail, timeout(5000)).enviarEnSegundoPlano(eq(email), anyString(), body.capture());
        return body.getValue().lines().reduce((first, last) -> last).orElseThrow();
    }

    private MockHttpSession login(GlobalIdentity identity) throws Exception {
        var session = new MockHttpSession();
        login(session, identity.getEmail(), PASSWORD);
        return session;
    }

    private void login(MockHttpSession session, String email, String password) throws Exception {
        postJson(session, "/login", Map.of("email", email, "password", password)).andExpect(status().isNoContent());
    }

    private ResultActions postJson(MockHttpSession session, String path, Map<String, ?> body) throws Exception {
        var csrf = mvc.perform(get(API + "/csrf").session(session)).andExpect(status().isOk()).andReturn();
        var token = json.readTree(csrf.getResponse().getContentAsString());
        return mvc.perform(post(API + path).session(session).contentType("application/json")
            .header(token.path("headerName").asText(), token.path("token").asText())
            .content(json.writeValueAsString(body)));
    }
}
