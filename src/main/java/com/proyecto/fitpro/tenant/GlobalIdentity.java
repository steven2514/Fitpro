package com.proyecto.fitpro.tenant;

import jakarta.persistence.*;
import lombok.Getter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.Locale;
import java.util.Objects;

@Entity
@Table(name = "global_identity")
@Getter
public class GlobalIdentity extends TenantRecord {

    public enum Status { ACTIVE, DISABLED }

    public enum PlatformRole { SUPER_ADMIN }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 254)
    private String email;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 16)
    private Status status;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "platform_role", length = 16)
    private PlatformRole platformRole;

    protected GlobalIdentity() {}

    public GlobalIdentity(String email) {
        this.email = Objects.requireNonNull(email).strip().toLowerCase(Locale.ROOT);
        if (this.email.isBlank() || this.email.length() > 254) {
            throw new IllegalArgumentException("Correo de identidad no válido");
        }
        status = Status.ACTIVE;
    }

    public void changeStatus(Status status) {
        this.status = Objects.requireNonNull(status);
    }
}
