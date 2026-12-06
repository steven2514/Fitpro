package com.proyecto.fitpro.tenant;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.DayOfWeek;
import java.time.LocalDate;

import static com.proyecto.fitpro.tenant.ClassDtos.*;
import static com.proyecto.fitpro.tenant.OperationalProfileDtos.ResultPage;
import static com.proyecto.fitpro.tenant.TenantMembership.Role.*;

@Service
@Transactional(readOnly = true)
class TenantClasses {

    private final ActiveTenantResolver resolver;
    private final TenantClassStore store;
    private final TenantEnrollmentEligibility eligibility;

    TenantClasses(ActiveTenantResolver resolver, TenantClassStore store, TenantEnrollmentEligibility eligibility) {
        this.resolver = resolver;
        this.store = store;
        this.eligibility = eligibility;
    }

    public ResultPage<Scheduled> list(String slug, String query, DayOfWeek day, boolean available, int page, int size) {
        var gym = resolver.resolve(slug);
        validatePage(page, size);
        String search = query == null ? "" : query.strip();
        if (search.length() > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Búsqueda no válida");
        }
        return store.list(gym.id(), trainerViewer(gym), search, day, available, page, size);
    }

    public Scheduled detail(String slug, int id) {
        var gym = resolver.resolve(slug);
        return store.detail(gym.id(), id, trainerViewer(gym));
    }

    public ResultPage<Participant> participants(String slug, int id, int page, int size) {
        var gym = resolver.resolve(slug);
        if (gym.role() == MEMBER) {
            throw denied();
        }
        validatePage(page, size);
        store.detail(gym.id(), id, trainerViewer(gym));
        return store.participants(gym.id(), id, page, size);
    }

    public OwnEnrollment ownEnrollment(String slug, int id) {
        var gym = member(resolver.resolve(slug));
        store.detail(gym.id(), id, null);
        int client = ownClient(gym.id());
        return new OwnEnrollment(store.isEnrolled(gym.id(), id, client),
            eligibility.qualifies(gym.id(), client, LocalDate.now(gym.timeZone())));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Scheduled create(String slug, Details details) {
        long tenant = manager(resolver.resolveForWrite(slug)).id();
        store.requireAssignableTrainer(tenant, details.entrenadorId());
        return store.detail(tenant, store.create(tenant, details), null);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Scheduled update(String slug, int id, Details details) {
        long tenant = manager(resolver.resolveForWrite(slug)).id();
        store.lockCapacity(tenant, id);
        if (details.capacidad() < store.countEnrolled(tenant, id)) {
            throw conflict("La capacidad no puede ser menor al número de inscritos");
        }
        store.requireAssignableTrainer(tenant, details.entrenadorId());
        store.update(tenant, id, details);
        return store.detail(tenant, id, null);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void delete(String slug, int id) {
        long tenant = manager(resolver.resolveForWrite(slug)).id();
        store.lockCapacity(tenant, id);
        if (store.countEnrolled(tenant, id) != 0) {
            throw conflict("Cancela las inscripciones antes de eliminar la clase");
        }
        store.delete(tenant, id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void enrollClient(String slug, int id, int client) {
        var gym = manager(resolver.resolveForWrite(slug));
        enroll(gym, id, client);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void enrollSelf(String slug, int id) {
        var gym = member(resolver.resolveForWrite(slug));
        enroll(gym, id, ownClient(gym.id()));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void cancelClient(String slug, int id, int client) {
        long tenant = manager(resolver.resolveForWrite(slug)).id();
        store.lockCapacity(tenant, id);
        store.cancel(tenant, id, client);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void cancelSelf(String slug, int id) {
        long tenant = member(resolver.resolveForWrite(slug)).id();
        store.lockCapacity(tenant, id);
        store.cancel(tenant, id, ownClient(tenant));
    }

    private void enroll(ActiveTenantResolver.ActiveTenant gym, int id, int client) {
        long tenant = gym.id();
        int capacity = store.lockCapacity(tenant, id);
        store.requireEligibleClientProfile(tenant, client);
        eligibility.requireVerified(tenant, client, LocalDate.now(gym.timeZone()));
        if (store.isEnrolled(tenant, id, client)) {
            throw conflict("Ya existe una inscripción");
        }
        if (store.countEnrolled(tenant, id) >= capacity) {
            throw conflict("La clase no tiene cupos disponibles");
        }
        store.enroll(tenant, id, client);
    }

    private int ownClient(long tenant) {
        return store.ownClient(tenant, ActiveTenantResolver.requirePrincipal().identityId());
    }

    private static Long trainerViewer(ActiveTenantResolver.ActiveTenant gym) {
        return gym.role() == TRAINER ? ActiveTenantResolver.requirePrincipal().identityId() : null;
    }

    private static ActiveTenantResolver.ActiveTenant manager(ActiveTenantResolver.ActiveTenant gym) {
        if (gym.role() != GYM_OWNER && gym.role() != GYM_ADMIN) {
            throw denied();
        }
        return gym;
    }

    private static ActiveTenantResolver.ActiveTenant member(ActiveTenantResolver.ActiveTenant gym) {
        if (gym.role() != MEMBER) {
            throw denied();
        }
        return gym;
    }

    private static void validatePage(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Paginación no válida");
        }
    }

    private static AccessDeniedException denied() {
        return new AccessDeniedException("Acceso no autorizado a clases");
    }

    private static ResponseStatusException conflict(String detail) {
        return new ResponseStatusException(HttpStatus.CONFLICT, detail);
    }
}
