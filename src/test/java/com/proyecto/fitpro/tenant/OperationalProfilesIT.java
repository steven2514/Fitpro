package com.proyecto.fitpro.tenant;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.proyecto.fitpro.repository.ClienteRepository;
import com.proyecto.fitpro.repository.EntrenadorRepository;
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
    "spring.config.import=optional:classpath:/profiles-it-inexistente.properties"
})
@AutoConfigureMockMvc
class OperationalProfilesIT {

    @Container
    private static final MySQLContainer MYSQL = new MySQLContainer(MySqlTestImage.name())
        .withDatabaseName("fortiva_profiles")
        .withUsername("fortiva_test")
        .withPassword(UUID.randomUUID().toString())
        .withUrlParam("sslMode", "DISABLED")
        .withUrlParam("allowPublicKeyRetrieval", "true");

    private static final String AUTH = "/api/v1/auth";
    private static final String CLIENTS = "/api/v1/clients";
    private static final String TRAINERS = "/api/v1/trainers";
    private static final String PASSWORD = "clave-ficticia-perfiles";
    private static final Map<String, String> CLIENT = Map.of("nombre", "Camila", "apellido", "Demo", "documento", "ABC-123");
    private static final Map<String, String> TRAINER_DATA = Map.of("nombre", "Tomás", "especialidad", "Fuerza");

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
    @Autowired private EntrenadorRepository legacyTrainers;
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
    void clientesTienenCrudYBusquedaAcotadosAlGimnasioActivo() throws Exception {
        mvc.perform(get(CLIENTS)).andExpect(status().isUnauthorized());
        GlobalIdentity northMember = identity(north, MEMBER);
        GlobalIdentity southMember = identity(south, MEMBER);
        int northId = create(northStaff, CLIENTS, northMember, CLIENT);

        // El mismo documento puede pertenecer a perfiles independientes en dos gimnasios.
        int southId = create(southStaff, CLIENTS, southMember, CLIENT);
        mvc.perform(get(CLIENTS).session(northStaff).param("q", "abc-123").param("size", "1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].id").value(northId));
        mvc.perform(get(CLIENTS).session(northStaff).param("page", "1").param("size", "1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(get(CLIENTS).session(northStaff).param("size", "101")).andExpect(status().isBadRequest());

        mvc.perform(get(CLIENTS + "/" + southId).session(northStaff)).andExpect(status().isNotFound());
        write(put(CLIENTS + "/" + southId), northStaff, CLIENT).andExpect(status().isNotFound());
        write(delete(CLIENTS + "/" + southId), northStaff, Map.of()).andExpect(status().isNotFound());
        write(post(CLIENTS), northStaff, Map.of("email", southMember.getEmail(), "tenantId", south.getId(), "profile", CLIENT))
            .andExpect(status().isNotFound());
        write(post(CLIENTS), northStaff, Map.of("email", northMember.getEmail(), "profile", CLIENT))
            .andExpect(status().isConflict());
        write(put(CLIENTS + "/" + northId), northStaff, Map.of("nombre", "Nombre editado", "apellido", "Demo",
                "tenantId", south.getId(), "identityId", southMember.getId()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.nombre").value("Nombre editado"))
            .andExpect(jsonPath("$.identityId").value(northMember.getId()));
        write(delete(CLIENTS + "/" + northId), northStaff, Map.of()).andExpect(status().isNoContent());
        mvc.perform(get(CLIENTS + "/" + southId).session(southStaff)).andExpect(status().isOk());
        assertThat(memberships.existsByIdentity_IdAndTenant_Id(northMember.getId(), north.getId())).isTrue();
    }

    @Test
    void filtraPorMembresiaAntesDePaginarYDentroDelGimnasio() throws Exception {
        GlobalIdentity northMember = identity(north, MEMBER);
        GlobalIdentity southMember = identity(south, MEMBER);
        int northId = create(northStaff, CLIENTS, northMember, CLIENT);
        create(southStaff, CLIENTS, southMember, CLIENT);
        jdbc.update("UPDATE tenant_membership SET status = 'SUSPENDED' WHERE tenant_id = ? AND identity_id = ?",
            north.getId(), northMember.getId());
        mvc.perform(get(CLIENTS).session(northStaff).param("q", "abc-123").param("estadoMembresia", "SUSPENDED")
                .param("size", "1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].id").value(northId))
            .andExpect(jsonPath("$.items[0].estadoMembresia").value("SUSPENDED"))
            .andExpect(jsonPath("$.items[0].email").doesNotExist())
            .andExpect(jsonPath("$.items[0].identityId").doesNotExist())
            .andExpect(jsonPath("$.items[0].documento").doesNotExist())
            .andExpect(jsonPath("$.items[0].telefono").doesNotExist())
            .andExpect(jsonPath("$.items[0].direccion").doesNotExist());
        mvc.perform(get(CLIENTS).session(northStaff).param("estadoMembresia", "ACTIVE"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get(CLIENTS).session(southStaff).param("estadoMembresia", "SUSPENDED"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void entrenadoresTienenCrudAcotadoYRolesOperativosSoloVenSuPropioPerfil() throws Exception {
        GlobalIdentity northTrainer = identity(north, TRAINER);
        GlobalIdentity southTrainer = identity(south, TRAINER);
        GlobalIdentity member = identity(north, MEMBER);
        int northId = create(northStaff, TRAINERS, northTrainer, TRAINER_DATA);
        int southId = create(southStaff, TRAINERS, southTrainer, TRAINER_DATA);
        int memberId = create(northStaff, CLIENTS, member, CLIENT);
        MockHttpSession trainerSession = login(northTrainer, north);
        MockHttpSession memberSession = login(member, north);

        mvc.perform(get(TRAINERS).session(northStaff).param("q", "fuerza"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].id").value(northId));
        mvc.perform(get(TRAINERS + "/" + northId).session(trainerSession)).andExpect(status().isOk());
        mvc.perform(get(TRAINERS + "/" + southId).session(trainerSession)).andExpect(status().isNotFound());
        mvc.perform(get(TRAINERS).session(trainerSession)).andExpect(status().isForbidden());
        mvc.perform(get(CLIENTS + "/" + memberId).session(memberSession)).andExpect(status().isOk());
        mvc.perform(get(CLIENTS + "/" + memberId).session(trainerSession)).andExpect(status().isForbidden());
        write(put(TRAINERS + "/" + northId), trainerSession, TRAINER_DATA).andExpect(status().isForbidden());
        write(post(TRAINERS), northStaff, Map.of("email", member.getEmail(), "profile", TRAINER_DATA))
            .andExpect(status().isNotFound());
        write(put(TRAINERS + "/" + southId), northStaff, TRAINER_DATA).andExpect(status().isNotFound());
        write(delete(TRAINERS + "/" + southId), northStaff, Map.of()).andExpect(status().isNotFound());
        write(put(TRAINERS + "/" + northId), northStaff, Map.of("nombre", "Entrenador editado"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.nombre").value("Entrenador editado"));
        write(delete(TRAINERS + "/" + northId), northStaff, Map.of()).andExpect(status().isNoContent());

        north.changeStatus(Tenant.Status.SUSPENDED);
        tenants.saveAndFlush(north);
        mvc.perform(get(TRAINERS).session(northStaff)).andExpect(status().isForbidden());
    }

    @Test
    void elLegadoNoPuedeLeerNiModificarPerfilesConGimnasioYLaFkRechazaVinculosCruzados() throws Exception {
        GlobalIdentity member = identity(north, MEMBER);
        GlobalIdentity trainer = identity(north, TRAINER);
        int clientId = create(northStaff, CLIENTS, member, Map.of("nombre", "ClienteReservado", "apellido", "Norte"));
        int trainerId = create(northStaff, TRAINERS, trainer, Map.of("nombre", "EntrenadorReservado"));
        String email = "admin-" + UUID.randomUUID() + "@example.test";
        jdbc.update("INSERT INTO administrador (nombre, email, password) VALUES (?, ?, ?)", "Admin legado", email,
            encoder.encode(PASSWORD));
        jdbc.update("INSERT INTO cliente (nombre, apellido) VALUES ('ClienteLegado', 'Prueba')");

        var oldSession = new MockHttpSession();
        mvc.perform(post("/login").with(csrf()).session(oldSession).param("username", email).param("password", PASSWORD))
            .andExpect(redirectedUrl("/admin/panel"));
        mvc.perform(get("/admin/clientes").session(oldSession))
            .andExpect(content().string(containsString("ClienteLegado")))
            .andExpect(content().string(not(containsString("ClienteReservado"))));
        mvc.perform(get("/admin/entrenadores").session(oldSession))
            .andExpect(content().string(not(containsString("EntrenadorReservado"))));
        mvc.perform(post("/admin/cliente/eliminar/" + clientId).with(csrf()).session(oldSession))
            .andExpect(status().is3xxRedirection());
        mvc.perform(post("/admin/entrenador/eliminar/" + trainerId).with(csrf()).session(oldSession))
            .andExpect(status().is3xxRedirection());

        assertThat(legacyClients.findById(clientId)).isEmpty();
        assertThat(legacyTrainers.findById(trainerId)).isEmpty();
        mvc.perform(get(CLIENTS + "/" + clientId).session(northStaff)).andExpect(status().isOk());
        mvc.perform(get(TRAINERS + "/" + trainerId).session(northStaff)).andExpect(status().isOk());
        mvc.perform(get(CLIENTS).session(oldSession)).andExpect(status().isUnauthorized());
        assertThatThrownBy(() -> jdbc.update("""
            INSERT INTO cliente (nombre, apellido, tenant_id, global_identity_id) VALUES ('Falso', 'Perfil', ?, ?)
            """, south.getId(), member.getId())).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("""
            INSERT INTO entrenador (nombre, tenant_id, global_identity_id) VALUES ('Falso', ?, ?)
            """, south.getId(), trainer.getId())).isInstanceOf(DataIntegrityViolationException.class);
        jdbc.update("INSERT INTO cliente (nombre, apellido, documento) VALUES ('Legado', 'Único', 'LEG-UNICO')");
        assertThatThrownBy(() -> jdbc.update("""
            INSERT INTO cliente (nombre, apellido, documento) VALUES ('Otra', 'Persona', 'LEG-UNICO')
            """)).isInstanceOf(DataIntegrityViolationException.class);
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

    private int create(MockHttpSession session, String path, GlobalIdentity identity, Map<String, String> details)
            throws Exception {
        var result = write(post(path), session, Map.of("email", identity.getEmail(), "profile", details))
            .andExpect(status().isCreated()).andReturn();
        return json.readTree(result.getResponse().getContentAsString()).path("id").asInt();
    }

    private ResultActions write(MockHttpServletRequestBuilder request, MockHttpSession session, Object body)
            throws Exception {
        var csrfResponse = mvc.perform(get(AUTH + "/csrf").session(session)).andExpect(status().isOk()).andReturn();
        JsonNode token = json.readTree(csrfResponse.getResponse().getContentAsString());
        return mvc.perform(request.session(session).contentType("application/json")
            .header(token.path("headerName").asText(), token.path("token").asText())
            .content(json.writeValueAsString(body)));
    }
}
