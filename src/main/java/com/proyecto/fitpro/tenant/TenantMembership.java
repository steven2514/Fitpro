package com.proyecto.fitpro.tenant;

import jakarta.persistence.*;
import lombok.Getter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.Objects;

@Entity
@Table(name = "tenant_membership", uniqueConstraints = @UniqueConstraint(
    name = "uq_membership_identity_tenant", columnNames = {"identity_id", "tenant_id"}
))
@Getter
public class TenantMembership extends TenantRecord {

    public enum Role { GYM_OWNER, GYM_ADMIN, TRAINER, MEMBER }

    public enum Status { INVITED, ACTIVE, SUSPENDED, REVOKED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "identity_id", nullable = false, updatable = false)
    private GlobalIdentity identity;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tenant_id", nullable = false, updatable = false)
    private Tenant tenant;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 16)
    private Role role;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 16)
    private Status status;

    protected TenantMembership() {}

    public TenantMembership(GlobalIdentity identity, Tenant tenant, Role role, Status status) {
        this.identity = Objects.requireNonNull(identity);
        this.tenant = Objects.requireNonNull(tenant);
        this.role = Objects.requireNonNull(role);
        this.status = Objects.requireNonNull(status);
    }

    public void changeStatus(Status status) {
        this.status = Objects.requireNonNull(status);
    }
}
