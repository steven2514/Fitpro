package com.proyecto.fitpro.tenant;

import jakarta.persistence.*;
import lombok.Getter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.ZoneId;
import java.util.Objects;
import java.util.regex.Pattern;

@Entity
@Table(name = "tenant")
@Getter
public class Tenant extends TenantRecord {

    public enum Status { ACTIVE, SUSPENDED, ARCHIVED }

    private static final Pattern SLUG = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(nullable = false, unique = true, length = 63, updatable = false)
    private String slug;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 16)
    private Status status;

    @Column(name = "time_zone", nullable = false, length = 64)
    private String timeZone;

    protected Tenant() {}

    public Tenant(String name, String slug, ZoneId timeZone) {
        this.name = Objects.requireNonNull(name).strip();
        if (this.name.isEmpty() || this.name.length() > 120) {
            throw new IllegalArgumentException("El nombre del gimnasio debe tener entre 1 y 120 caracteres");
        }
        if (!validSlug(slug)) {
            throw new IllegalArgumentException("Slug de gimnasio no válido");
        }
        this.slug = slug;
        this.timeZone = Objects.requireNonNull(timeZone).getId();
        status = Status.ACTIVE;
    }

    public void changeStatus(Status status) {
        this.status = Objects.requireNonNull(status);
    }

    static boolean validSlug(String slug) {
        return slug != null && slug.length() <= 63 && SLUG.matcher(slug).matches();
    }
}
