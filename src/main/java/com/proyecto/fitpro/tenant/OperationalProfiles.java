package com.proyecto.fitpro.tenant;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.List;

import static com.proyecto.fitpro.tenant.OperationalProfileDtos.*;
import static com.proyecto.fitpro.tenant.TenantMembership.Role.*;

@Service
@Transactional(readOnly = true)
class OperationalProfiles {

    private final ActiveTenantResolver resolver;
    private final OperationalProfileStore store;

    private final TenantClassStore classes;
    private final WorkoutStore workouts;
    private final PlanSubscriptionStore subscriptions;

    OperationalProfiles(ActiveTenantResolver resolver, OperationalProfileStore store,
                        TenantClassStore classes, WorkoutStore workouts, PlanSubscriptionStore subscriptions) {
        this.resolver = resolver;
        this.store = store;
        this.classes = classes;
        this.workouts = workouts;
        this.subscriptions = subscriptions;
    }

    public ResultPage<ClientSummary> clients(String slug, String query, TenantMembership.Status status, int page, int size) {
        var gym = requireManager(resolver.resolve(slug));
        return store.clients(gym.id(), search(query, page, size), status, page, size);
    }

    public ResultPage<TrainerSummary> trainers(String slug, String query, TenantMembership.Status status, int page, int size) {
        var gym = requireManager(resolver.resolve(slug));
        return store.trainers(gym.id(), search(query, page, size), status, page, size);
    }

    public ClientProfile client(String slug, int id) {
        var gym = resolver.resolve(slug);
        return store.client(gym.id(), id, viewer(gym.role(), MEMBER));
    }

    public MemberProfile memberProfile(String slug) {
        var profile = ownMember(resolver.resolve(slug));
        return new MemberProfile(profile.nombre(), profile.apellido(), profile.email(), profile.telefono(),
            profile.fechaRegistro(), profile.estadoMembresia());
    }

    public MemberDashboard memberDashboard(String slug) {
        var gym = resolver.resolve(slug);
        var profile = ownMember(gym);
        var now = ZonedDateTime.now(gym.timeZone());
        var today = now.toLocalDate();
        var subscription = subscriptions.currentSubscription(gym.id(), profile.id(), today)
            .map(current -> {
                var plan = subscriptions.plan(gym.id(), current.planId(), false);
                return new MemberSubscription(current.id(), current.plan(), plan.beneficios(), current.beneficiosContratados(),
                    current.beneficiosRegistrados(), current.incluyeClases(),
                    current.fechaFin(), ChronoUnit.DAYS.between(today, current.fechaFin()), current.proximaAVencer());
            }).orElse(null);
        return new MemberDashboard(profile.nombre(), subscription,
            upcoming(classes.nextEnrolled(gym.id(), profile.id(), today.getDayOfWeek(), now.toLocalTime()), now));
    }

    private ClientProfile ownMember(ActiveTenantResolver.ActiveTenant gym) {
        if (gym.role() != MEMBER) {
            throw new AccessDeniedException("Acceso reservado al socio");
        }
        return store.ownClient(gym.id(), ActiveTenantResolver.requirePrincipal().identityId());
    }

    public TrainerProfile ownTrainer(String slug) {
        var gym = resolver.resolve(slug);
        long identity = ActiveTenantResolver.requirePrincipal().identityId();
        return store.trainer(gym.id(), ownTrainerId(gym, identity), identity);
    }

    public TrainerDashboard trainerDashboard(String slug) {
        var gym = resolver.resolve(slug);
        long identity = ActiveTenantResolver.requirePrincipal().identityId();
        int trainer = ownTrainerId(gym, identity);
        var now = ZonedDateTime.now(gym.timeZone());
        var today = now.toLocalDate();
        var time = now.toLocalTime();
        var totals = classes.assignedTotals(gym.id(), trainer);
        var next = upcoming(classes.nextAssigned(gym.id(), trainer, today.getDayOfWeek(), time), now);
        return new TrainerDashboard(today, workouts.studentCount(gym.id(), trainer), totals.classes(),
            totals.enrollments(), workouts.trainerWorkoutCount(gym.id(), trainer), next);
    }

    private static List<UpcomingClass> upcoming(List<ClassDtos.Scheduled> entries, ZonedDateTime now) {
        var today = now.toLocalDate();
        return entries.stream().map(entry -> {
            var date = today.with(TemporalAdjusters.nextOrSame(entry.diaSemana()));
            if (date.equals(today) && entry.hora().isBefore(now.toLocalTime())) date = date.plusWeeks(1);
            return new UpcomingClass(date, entry);
        }).toList();
    }

    private int ownTrainerId(ActiveTenantResolver.ActiveTenant gym, long identity) {
        if (gym.role() != TRAINER) {
            throw new AccessDeniedException("Acceso no autorizado a perfiles");
        }
        return workouts.ownTrainer(gym.id(), identity);
    }

    public TrainerProfile trainer(String slug, int id) {
        var gym = resolver.resolve(slug);
        return store.trainer(gym.id(), id, viewer(gym.role(), TRAINER));
    }

    public ResultPage<ClassDtos.Scheduled> assignedClasses(String slug, int id, int page, int size) {
        var gym = resolver.resolve(slug);
        search("", page, size);
        store.trainer(gym.id(), id, viewer(gym.role(), TRAINER));
        return classes.assigned(gym.id(), id, page, size);
    }

    public ResultPage<StudentSummary> assignedStudents(String slug, int id, int page, int size) {
        var gym = resolver.resolve(slug);
        search("", page, size);
        store.trainer(gym.id(), id, viewer(gym.role(), TRAINER));
        return workouts.students(gym.id(), id, page, size);
    }

    @Transactional
    public ClientProfile createClient(String slug, NewClient input) {
        var gym = requireManager(resolver.resolveForWrite(slug));
        long identity = store.eligibleIdentity(gym.id(), input.email(), MEMBER);
        int id = store.createClient(gym.id(), identity, input.profile(), LocalDate.now(gym.timeZone()));
        return store.client(gym.id(), id, null);
    }

    @Transactional
    public TrainerProfile createTrainer(String slug, NewTrainer input) {
        var gym = requireManager(resolver.resolveForWrite(slug));
        long identity = store.eligibleIdentity(gym.id(), input.email(), TRAINER);
        int id = store.createTrainer(gym.id(), identity, input.profile());
        return store.trainer(gym.id(), id, null);
    }

    @Transactional
    public ClientProfile updateClient(String slug, int id, ClientDetails input) {
        var gym = requireManager(resolver.resolveForWrite(slug));
        store.updateClient(gym.id(), id, input);
        return store.client(gym.id(), id, null);
    }

    @Transactional
    public TrainerProfile updateTrainer(String slug, int id, TrainerDetails input) {
        var gym = requireManager(resolver.resolveForWrite(slug));
        store.updateTrainer(gym.id(), id, input);
        return store.trainer(gym.id(), id, null);
    }

    @Transactional
    public void deleteClient(String slug, int id) {
        store.deleteClient(requireManager(resolver.resolveForWrite(slug)).id(), id);
    }

    @Transactional
    public void deleteTrainer(String slug, int id) {
        store.deleteTrainer(requireManager(resolver.resolveForWrite(slug)).id(), id);
    }

    private static ActiveTenantResolver.ActiveTenant requireManager(ActiveTenantResolver.ActiveTenant gym) {
        if (!managesProfiles(gym.role())) {
            throw new AccessDeniedException("Acceso no autorizado a perfiles");
        }
        return gym;
    }

    private static Long viewer(TenantMembership.Role role, TenantMembership.Role ownRole) {
        if (managesProfiles(role)) {
            return null;
        }
        if (role != ownRole) {
            throw new AccessDeniedException("Acceso no autorizado a perfiles");
        }
        return ActiveTenantResolver.requirePrincipal().identityId();
    }

    private static boolean managesProfiles(TenantMembership.Role role) {
        return role == GYM_OWNER || role == GYM_ADMIN;
    }

    private static String search(String query, int page, int size) {
        String text = query == null ? "" : query.strip();
        if (text.length() > 100 || page < 0 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Búsqueda o paginación no válida");
        }
        return text;
    }
}
