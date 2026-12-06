package com.proyecto.fitpro.tenant;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;

import static com.proyecto.fitpro.tenant.OperationalProfileDtos.ResultPage;
import static com.proyecto.fitpro.tenant.PlanSubscriptionDtos.*;
import static com.proyecto.fitpro.tenant.TenantMembership.Role.*;

@Service
@Transactional(readOnly = true)
class TenantPlansSubscriptions {

    private final ActiveTenantResolver resolver;
    private final PlanSubscriptionStore store;

    TenantPlansSubscriptions(ActiveTenantResolver resolver, PlanSubscriptionStore store) {
        this.resolver = resolver;
        this.store = store;
    }

    public ResultPage<PlanView> plans(String slug, boolean activeOnly, int page, int size) {
        var gym = resolveViewer(slug);
        validatePage(page, size);
        return store.plans(gym.id(), activeOnly || gym.role() == MEMBER, page, size);
    }

    public PlanView plan(String slug, int id) {
        var gym = resolveViewer(slug);
        return store.plan(gym.id(), id, gym.role() == MEMBER);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PlanView createPlan(String slug, PlanDetails input) {
        long tenant = manager(slug).id();
        return store.plan(tenant, store.createPlan(tenant, input), false);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PlanView updatePlan(String slug, int id, PlanDetails input) {
        long tenant = manager(slug).id();
        store.updatePlan(tenant, id, input);
        return store.plan(tenant, id, false);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PlanView deactivatePlan(String slug, int id) {
        long tenant = manager(slug).id();
        store.deactivatePlan(tenant, id);
        return store.plan(tenant, id, false);
    }

    public ResultPage<SubscriptionView> subscriptions(String slug, Integer client, Filters filters, int page, int size) {
        var gym = resolveViewer(slug);
        validatePage(page, size);
        Integer visibleClient = gym.role() == MEMBER ? Integer.valueOf(ownClient(gym.id())) : client;
        if ((visibleClient != null && visibleClient < 1) || (filters.planId() != null && filters.planId() < 1)
                || (filters.from() != null && filters.to() != null && filters.from().isAfter(filters.to()))
                || (filters.from() != null && !supportedDate(filters.from()))
                || (filters.to() != null && !supportedDate(filters.to()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Filtros de suscripciones no válidos");
        }
        return store.subscriptions(gym.id(), visibleClient, today(gym), filters, page, size);
    }

    public SubscriptionView subscription(String slug, int id) {
        var gym = resolveViewer(slug);
        Integer visibleClient = gym.role() == MEMBER ? ownClient(gym.id()) : null;
        return store.subscription(gym.id(), id, visibleClient, today(gym));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SubscriptionView contract(String slug, Contract input) {
        var gym = manager(slug);
        long tenant = gym.id();
        int client = input.clienteId();
        store.lockClient(tenant, client, true);
        LocalDate today = today(gym);
        PlanView plan = store.lockAvailablePlan(tenant, input.planId());
        requireVacantSlot(tenant, client, today);
        return create(tenant, client, plan, today);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SubscriptionView renew(String slug, int id, Renew request) {
        var gym = manager(slug);
        long tenant = gym.id();
        SubscriptionView existing = lockSubscriptionClient(gym, id, true);
        LocalDate today = today(gym);
        SubscriptionView current = store.subscription(tenant, id, existing.clienteId(), today);
        if (!current.fechaFin().equals(request.fechaFinEsperada())) {
            throw conflict("La fecha de fin cambió. Consulta la suscripción para volver a intentarlo");
        }
        if (current.estado() == Status.CANCELADA) {
            throw conflict("No se puede renovar una suscripción cancelada");
        }
        PlanView plan = store.lockAvailablePlan(tenant, current.planId());
        if (current.estado() == Status.VENCIDA) {
            if (!store.isMostRecent(tenant, current.clienteId(), id)) {
                throw conflict("Solo se puede renovar la suscripción más reciente");
            }
            requireVacantSlot(tenant, current.clienteId(), today);
            return create(tenant, current.clienteId(), plan, today);
        }
        store.extend(tenant, current, plan);
        return store.subscription(tenant, id, current.clienteId(), today);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SubscriptionView change(String slug, int id, ChangePlan input) {
        var gym = manager(slug);
        long tenant = gym.id();
        SubscriptionView existing = lockSubscriptionClient(gym, id, true);
        LocalDate today = today(gym);
        SubscriptionView current = store.subscription(tenant, id, existing.clienteId(), today);
        if (current.estado() != Status.ACTIVA || current.fechaInicio().isAfter(today)) {
            throw conflict("Solo se puede cambiar una suscripción vigente");
        }
        if (current.planId() == input.planId()) {
            throw conflict("La suscripción ya utiliza ese plan");
        }
        PlanView plan = store.lockAvailablePlan(tenant, input.planId());
        store.cancel(tenant, id);
        return create(tenant, current.clienteId(), plan, today);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void cancel(String slug, int id) {
        var gym = manager(slug);
        long tenant = gym.id();
        SubscriptionView existing = lockSubscriptionClient(gym, id, false);
        SubscriptionView current = store.subscription(tenant, id, existing.clienteId(), today(gym));
        if (current.estado() == Status.VENCIDA) {
            throw conflict("La suscripción ya venció");
        }
        if (current.estado() == Status.ACTIVA) {
            store.cancel(tenant, id);
        }
    }

    private SubscriptionView lockSubscriptionClient(ActiveTenantResolver.ActiveTenant gym, int id, boolean needsAccess) {
        SubscriptionView existing = store.subscription(gym.id(), id, null, today(gym));
        store.lockClient(gym.id(), existing.clienteId(), needsAccess);
        return existing;
    }

    private SubscriptionView create(long tenant, int client, PlanView plan, LocalDate today) {
        int id = store.createSubscription(tenant, client, plan, today);
        return store.subscription(tenant, id, client, today);
    }

    private void requireVacantSlot(long tenant, int client, LocalDate today) {
        store.closeExpired(tenant, client, today);
        if (store.hasActiveSlot(tenant, client)) {
            throw conflict("El cliente ya tiene una suscripción activa");
        }
    }

    private int ownClient(long tenant) {
        return store.ownClient(tenant, ActiveTenantResolver.requirePrincipal().identityId());
    }

    private ActiveTenantResolver.ActiveTenant resolveViewer(String slug) {
        var gym = resolver.resolve(slug);
        if (gym.role() == TRAINER) {
            throw denied();
        }
        return gym;
    }

    private ActiveTenantResolver.ActiveTenant manager(String slug) {
        var gym = resolver.resolveForWrite(slug);
        if (gym.role() != GYM_ADMIN && gym.role() != GYM_OWNER) {
            throw denied();
        }
        return gym;
    }

    private static boolean supportedDate(LocalDate date) {
        return date.getYear() >= 1000 && date.getYear() <= 9999;
    }

    private static LocalDate today(ActiveTenantResolver.ActiveTenant gym) {
        return LocalDate.now(gym.timeZone());
    }

    private static void validatePage(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Paginación no válida");
        }
    }

    private static AccessDeniedException denied() {
        return new AccessDeniedException("Acceso no autorizado a planes o suscripciones");
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}
