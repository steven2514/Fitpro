package com.proyecto.fitpro.tenant;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import com.proyecto.fitpro.MySqlTestImage;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.ZoneId;
import java.util.UUID;

import static com.proyecto.fitpro.tenant.TenantMembership.Role.*;
import static com.proyecto.fitpro.tenant.TenantMembership.Status.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
@ActiveProfiles("prod")
@SpringBootTest(properties = {
    "spring.flyway.enabled=true",
    "spring.config.import=optional:classpath:/tenant-it-inexistente.properties"
})
class TenantIdentityIT {

    @Container
    private static final MySQLContainer MYSQL = new MySQLContainer(MySqlTestImage.name())
        .withDatabaseName("fortiva_tenants")
        .withUsername("fortiva_test")
        .withPassword(UUID.randomUUID().toString())
        .withUrlParam("sslMode", "DISABLED")
        .withUrlParam("allowPublicKeyRetrieval", "true");

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
    }

    @Autowired private TenantRepository tenants;
    @Autowired private GlobalIdentityRepository identities;
    @Autowired private TenantMembershipRepository memberships;
    @Autowired private ActiveTenantResolver resolver;
    @Autowired private JdbcTemplate jdbc;

    private static Tenant norte;
    private static Tenant sur;

    @BeforeAll
    static void crearGimnasios(@Autowired TenantRepository tenants) {
        norte = tenants.saveAndFlush(new Tenant("Gimnasio Norte", "norte", ZoneId.of("America/Bogota")));
        sur = tenants.saveAndFlush(new Tenant("Gimnasio Sur", "sur", ZoneId.of("America/Lima")));
    }

    @AfterEach
    void limpiarAutenticacion() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void unaIdentidadPuedeElegirDosGimnasiosConRolesDiferentes() {
        GlobalIdentity identity = identities.saveAndFlush(new GlobalIdentity("  Socio@Example.Test "));
        memberships.saveAndFlush(new TenantMembership(identity, norte, GYM_OWNER, ACTIVE));
        memberships.saveAndFlush(new TenantMembership(identity, sur, TRAINER, ACTIVE));
        authenticate(identity);

        assertThat(identity.getEmail()).isEqualTo("socio@example.test");
        assertThat(norte.getCreatedAt()).isNotNull();
        assertThat(norte.getUpdatedAt()).isEqualTo(norte.getCreatedAt());
        assertThat(resolver.resolve("norte")).isEqualTo(new ActiveTenantResolver.ActiveTenant(
            norte.getId(), "norte", ZoneId.of("America/Bogota"), GYM_OWNER
        ));
        assertThat(resolver.resolve("sur")).isEqualTo(new ActiveTenantResolver.ActiveTenant(
            sur.getId(), "sur", ZoneId.of("America/Lima"), TRAINER
        ));
    }

    @Test
    void rechazaOtroGimnasioYRevalidaUnaMembresiaRevocada() {
        GlobalIdentity identity = identities.saveAndFlush(new GlobalIdentity("solo-norte@example.test"));
        TenantMembership membership = memberships.saveAndFlush(new TenantMembership(identity, norte, MEMBER, ACTIVE));
        authenticate(identity);

        assertThat(resolver.resolve("norte").role()).isEqualTo(MEMBER);
        assertDenied("sur");
        assertDenied("desconocido");
        assertDenied("../norte");

        membership.changeStatus(REVOKED);
        memberships.saveAndFlush(membership);
        assertDenied("norte");
    }

    @Test
    void rechazaUnaInvitacionYUnaIdentidadOGimnasioDeshabilitados() {
        GlobalIdentity identity = identities.saveAndFlush(new GlobalIdentity("invitacion@example.test"));
        memberships.saveAndFlush(new TenantMembership(identity, norte, GYM_ADMIN, INVITED));
        memberships.saveAndFlush(new TenantMembership(identity, sur, MEMBER, ACTIVE));
        authenticate(identity);
        assertDenied("norte");

        sur.changeStatus(Tenant.Status.SUSPENDED);
        tenants.saveAndFlush(sur);
        try {
            assertDenied("sur");
        } finally {
            sur.changeStatus(Tenant.Status.ACTIVE);
            tenants.saveAndFlush(sur);
        }

        identity.changeStatus(GlobalIdentity.Status.DISABLED);
        identities.saveAndFlush(identity);
        assertDenied("sur");
    }

    @Test
    void niElRolGlobalNiUnIdLegadoConcedenAccesoAlGimnasio() {
        GlobalIdentity identity = identities.saveAndFlush(new GlobalIdentity("plataforma@example.test"));
        jdbc.update("UPDATE global_identity SET platform_role = 'SUPER_ADMIN' WHERE id = ?", identity.getId());
        assertDenied("norte");
        SecurityContextHolder.getContext().setAuthentication(
            new TestingAuthenticationToken(new GlobalIdentityPrincipal(identity.getId()), null));
        assertDenied("norte");

        SecurityContextHolder.getContext().setAuthentication(
            new TestingAuthenticationToken(new GlobalIdentityPrincipal(identity.getId()), null, "ROLE_SUPER_ADMIN"));
        assertDenied("norte");

        memberships.saveAndFlush(new TenantMembership(identity, norte, MEMBER, ACTIVE));
        var legacyPrincipal = User.withUsername(identity.getId().toString()).password("unused").roles("ADMIN").build();
        SecurityContextHolder.getContext().setAuthentication(
            new TestingAuthenticationToken(legacyPrincipal, null, "ROLE_ADMIN"));
        assertDenied("norte");
    }

    @Test
    void mysqlProtegeLaUnicidadLasReferenciasYElAmbitoDelRol() {
        GlobalIdentity identity = identities.saveAndFlush(new GlobalIdentity("restricciones@example.test"));
        memberships.saveAndFlush(new TenantMembership(identity, norte, GYM_ADMIN, ACTIVE));

        assertThatThrownBy(() -> memberships.saveAndFlush(new TenantMembership(identity, norte, TRAINER, ACTIVE)))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> tenants.saveAndFlush(new Tenant("Duplicado", "norte", ZoneId.of("UTC"))))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("""
            INSERT INTO tenant_membership (identity_id, tenant_id, role, status, created_at, updated_at)
            VALUES (?, ?, 'SUPER_ADMIN', 'ACTIVE', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))
            """, identity.getId(), sur.getId()))
            .isInstanceOf(DataAccessException.class)
            .hasMessageContaining("ck_membership_role");
        assertThatThrownBy(() -> jdbc.update("""
            INSERT INTO tenant_membership (identity_id, tenant_id, role, status, created_at, updated_at)
            VALUES (?, ?, 'MEMBER', 'ACTIVE', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))
            """, identity.getId(), Long.MAX_VALUE)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("""
            INSERT INTO global_identity (email, status, created_at, updated_at)
            VALUES ('restricciones@example.test', 'ACTIVE', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))
            """)).isInstanceOf(DuplicateKeyException.class);
    }

    private void authenticate(GlobalIdentity identity) {
        SecurityContextHolder.getContext().setAuthentication(
            new TestingAuthenticationToken(new GlobalIdentityPrincipal(identity.getId()), null, "ROLE_IDENTITY")
        );
    }

    private void assertDenied(String slug) {
        assertThatThrownBy(() -> resolver.resolve(slug)).isInstanceOf(AccessDeniedException.class)
            .hasMessage("Acceso al gimnasio denegado");
    }
}
