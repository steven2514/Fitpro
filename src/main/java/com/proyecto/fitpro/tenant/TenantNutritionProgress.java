package com.proyecto.fitpro.tenant;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;

import static com.proyecto.fitpro.tenant.NutritionProgressDtos.*;
import static com.proyecto.fitpro.tenant.OperationalProfileDtos.ResultPage;
import static com.proyecto.fitpro.tenant.TenantMembership.Role.*;

@Service
@Transactional(readOnly = true)
class TenantNutritionProgress {

    private final ActiveTenantResolver resolver;
    private final NutritionProgressStore store;
    private final TenantClassStore profiles;
    private final WorkoutStore workouts;

    TenantNutritionProgress(ActiveTenantResolver resolver, NutritionProgressStore store, TenantClassStore profiles,
                            WorkoutStore workouts) {
        this.resolver = resolver;
        this.store = store;
        this.profiles = profiles;
        this.workouts = workouts;
    }

    public ResultPage<Recommendation> recommendations(String slug, Integer requestedClient, int page, int size) {
        var gym = resolver.resolve(slug);
        validatePage(page, size);
        Integer client = nutritionClient(gym, requestedClient);
        if (client == null || client < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selecciona el socio de las recomendaciones");
        }
        return store.recommendations(gym.id(), client, page, size);
    }

    public Recommendation recommendation(String slug, int id) {
        var gym = resolver.resolve(slug);
        return store.recommendation(gym.id(), id, nutritionClient(gym, null));
    }

    @Transactional
    public Recommendation createRecommendation(String slug, NewRecommendation input) {
        long tenant = manager(resolver.resolveForWrite(slug));
        profiles.requireEligibleClientProfile(tenant, input.clienteId());
        int id = store.createRecommendation(tenant, input.clienteId(), input.recomendacion());
        return store.recommendation(tenant, id, null);
    }

    @Transactional
    public Recommendation updateRecommendation(String slug, int id, RecommendationDetails input) {
        long tenant = manager(resolver.resolveForWrite(slug));
        store.updateRecommendation(tenant, id, input);
        return store.recommendation(tenant, id, null);
    }

    @Transactional
    public void deleteRecommendation(String slug, int id) {
        store.deleteRecommendation(manager(resolver.resolveForWrite(slug)), id);
    }

    public ResultPage<Measurement> measurements(String slug, int page, int size) {
        long tenant = member(resolver.resolve(slug));
        validatePage(page, size);
        return store.measurements(tenant, ownClient(tenant), page, size);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Measurement recordMeasurement(String slug, LocalDate date, MeasurementDetails input) {
        var gym = resolver.resolveForWrite(slug);
        long tenant = member(gym);
        if (date.isAfter(LocalDate.now(gym.timeZone())) || date.getYear() < 1000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La fecha de medición no es válida");
        }
        return store.upsertMeasurement(tenant, ownClient(tenant), date, input);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ResultPage<Measurement> clientMeasurements(String slug, int client, int page, int size) {
        var gym = resolver.resolveForWrite(slug);
        validatePage(page, size);
        long reader = ActiveTenantResolver.requirePrincipal().identityId();
        Purpose purpose = purposeForRole(gym.role());
        if (purpose == Purpose.COACHING) {
            requireStudent(gym.id(), reader, client);
        }
        if (!store.hasGrant(gym.id(), client, reader, purpose)) {
            throw NutritionProgressStore.notFound();
        }
        return store.measurements(gym.id(), client, page, size);
    }

    public ResultPage<GrantedAccess> grants(String slug, int page, int size) {
        long tenant = member(resolver.resolve(slug));
        validatePage(page, size);
        return store.grants(tenant, ownClient(tenant), page, size);
    }

    @Transactional
    public GrantedAccess grant(String slug, AccessRequest input) {
        long tenant = member(resolver.resolveForWrite(slug));
        int client = ownClient(tenant);
        var recipient = store.lockRecipient(tenant, input.email());
        Purpose purpose = purposeForRole(recipient.role());
        if (purpose != input.proposito()) {
            throw denied();
        }
        if (purpose == Purpose.COACHING) {
            requireStudent(tenant, recipient.id(), client);
        }
        return store.grant(tenant, client, recipient.id(), purpose, input.dias());
    }

    @Transactional
    public void revoke(String slug, long grant) {
        long tenant = member(resolver.resolveForWrite(slug));
        store.revoke(tenant, ownClient(tenant), grant);
    }

    private void requireStudent(long tenant, long coach, int client) {
        try {
            int trainer = workouts.ownTrainer(tenant, coach);
            workouts.requireStudent(tenant, trainer, client);
        } catch (ResponseStatusException e) {
            throw NutritionProgressStore.notFound();
        }
    }

    private int ownClient(long tenant) {
        return profiles.ownClient(tenant, ActiveTenantResolver.requirePrincipal().identityId());
    }

    private Integer nutritionClient(ActiveTenantResolver.ActiveTenant gym, Integer requestedClient) {
        if (gym.role() == MEMBER) {
            return ownClient(gym.id());
        }
        manager(gym);
        return requestedClient;
    }

    private static Purpose purposeForRole(TenantMembership.Role role) {
        return switch (role) {
            case TRAINER -> Purpose.COACHING;
            case GYM_OWNER, GYM_ADMIN -> Purpose.OPERATIONAL_SUPPORT;
            case MEMBER -> throw denied();
        };
    }

    private static long member(ActiveTenantResolver.ActiveTenant gym) {
        if (gym.role() != MEMBER) {
            throw denied();
        }
        return gym.id();
    }

    private static long manager(ActiveTenantResolver.ActiveTenant gym) {
        if (gym.role() != GYM_OWNER && gym.role() != GYM_ADMIN) {
            throw denied();
        }
        return gym.id();
    }

    private static void validatePage(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Paginación no válida");
        }
    }

    private static AccessDeniedException denied() {
        return new AccessDeniedException("Acceso no autorizado a alimentación o progreso");
    }
}
