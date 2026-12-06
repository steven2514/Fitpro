package com.proyecto.fitpro.tenant;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Objects;

import static com.proyecto.fitpro.tenant.OperationalProfileDtos.ResultPage;
import static com.proyecto.fitpro.tenant.TenantMembership.Role.*;
import static com.proyecto.fitpro.tenant.WorkoutDtos.*;

@Service
@Transactional(readOnly = true)
class TenantWorkouts {

    private final ActiveTenantResolver resolver;
    private final WorkoutStore store;
    private final TenantClassStore profiles;

    TenantWorkouts(ActiveTenantResolver resolver, WorkoutStore store, TenantClassStore profiles) {
        this.resolver = resolver;
        this.store = store;
        this.profiles = profiles;
    }

    public ResultPage<Workout> workouts(String slug, Integer clientFilter, Integer trainerFilter, String query, String level, int page, int size) {
        var gym = resolver.resolve(slug);
        validatePage(page, size);
        return store.workouts(gym.id(), viewer(gym), clientFilter, trainerFilter, filter(query, 100), filter(level, 50), page, size);
    }

    public Workout workout(String slug, int id) {
        var gym = resolver.resolve(slug);
        return store.workout(gym.id(), id, viewer(gym));
    }

    @Transactional
    public Workout createWorkout(String slug, NewWorkout input) {
        var gym = writer(slug);
        long tenant = gym.id();
        Integer trainer = input.entrenadorId();
        if (gym.role() == TRAINER) {
            int own = ownTrainer(tenant);
            if (trainer != null && trainer != own) {
                throw new AccessDeniedException("El entrenador solo puede asignarse sus rutinas");
            }
            trainer = own;
        }
        profiles.requireEligibleClientProfile(tenant, input.clienteId());
        profiles.requireAssignableTrainer(tenant, trainer);
        if (trainer != null) {
            store.requireStudent(tenant, trainer, input.clienteId());
        }

        int id = store.createWorkout(tenant, input.clienteId(), trainer, input.rutina());
        return store.workout(tenant, id, viewer(gym));
    }

    @Transactional
    public Workout updateWorkout(String slug, int id, WorkoutDetails details) {
        var gym = writer(slug);
        authorizeMutation(gym, id);
        store.updateWorkout(gym.id(), id, details);
        return store.workout(gym.id(), id, viewer(gym));
    }

    @Transactional
    public void deleteWorkout(String slug, int id) {
        var gym = writer(slug);
        authorizeMutation(gym, id);
        store.deleteWorkout(gym.id(), id);
    }

    public ResultPage<Exercise> exercises(String slug, int workout, int page, int size) {
        var gym = resolver.resolve(slug);
        validatePage(page, size);
        store.workout(gym.id(), workout, viewer(gym));
        return store.exercises(gym.id(), workout, page, size);
    }

    public Exercise exercise(String slug, int workout, int id) {
        var gym = resolver.resolve(slug);
        store.workout(gym.id(), workout, viewer(gym));
        return store.exercise(gym.id(), workout, id);
    }

    @Transactional
    public Exercise addExercise(String slug, int workout, ExerciseDetails details) {
        var gym = writer(slug);
        authorizeMutation(gym, workout);
        int id = store.addExercise(gym.id(), workout, withCatalog(gym.id(), details));
        return store.exercise(gym.id(), workout, id);
    }

    @Transactional
    public Exercise updateExercise(String slug, int workout, int id, ExerciseDetails details) {
        var gym = writer(slug);
        authorizeMutation(gym, workout);
        store.updateExercise(gym.id(), workout, id, withCatalog(gym.id(), details));
        return store.exercise(gym.id(), workout, id);
    }

    @Transactional
    public void deleteExercise(String slug, int workout, int id) {
        var gym = writer(slug);
        authorizeMutation(gym, workout);
        store.deleteExercise(gym.id(), workout, id);
    }

    public ResultPage<CatalogEntry> catalog(String slug, String query, String group, int page, int size) {
        var gym = staff(resolver.resolve(slug), false);
        validatePage(page, size);
        return store.catalog(gym.id(), filter(query, 100), filter(group, 80), page, size);
    }

    public CatalogEntry catalogEntry(String slug, long id) {
        return store.catalogEntry(staff(resolver.resolve(slug), false).id(), id);
    }

    @Transactional
    public CatalogEntry createCatalog(String slug, CatalogDetails details) {
        long tenant = staff(resolver.resolveForWrite(slug), true).id();
        return store.catalogEntry(tenant, store.createCatalog(tenant, details));
    }

    @Transactional
    public CatalogEntry updateCatalog(String slug, long id, CatalogDetails details) {
        long tenant = staff(resolver.resolveForWrite(slug), true).id();
        store.updateCatalog(tenant, id, details);
        return store.catalogEntry(tenant, id);
    }

    @Transactional
    public void deleteCatalog(String slug, long id) {
        store.deleteCatalog(staff(resolver.resolveForWrite(slug), true).id(), id);
    }

    private ExerciseDetails withCatalog(long tenant, ExerciseDetails details) {
        if (details.catalogoId() == null) {
            return details;
        }
        var item = store.catalogEntry(tenant, details.catalogoId());
        return new ExerciseDetails(item.nombre(), details.series(), details.repeticiones(), details.descansoSegundos(),
            item.instrucciones(), item.grupoMuscular(), item.descripcion(), details.orden(), null);
    }

    private static ActiveTenantResolver.ActiveTenant staff(ActiveTenantResolver.ActiveTenant gym, boolean managerOnly) {
        if (gym.role() == MEMBER || (managerOnly && gym.role() == TRAINER)) {
            throw new AccessDeniedException("Acceso no autorizado al catálogo");
        }
        return gym;
    }

    private static String filter(String value, int limit) {
        var result = value == null ? "" : value.strip();
        if (result.length() > limit) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Filtro no válido");
        }
        return result;
    }

    private ActiveTenantResolver.ActiveTenant writer(String slug) {
        var gym = resolver.resolveForWrite(slug);
        if (gym.role() == MEMBER) {
            throw new AccessDeniedException("Los socios solo pueden consultar sus rutinas");
        }
        return gym;
    }

    private void authorizeMutation(ActiveTenantResolver.ActiveTenant gym, int id) {
        Workout workout = store.lockWorkout(gym.id(), id);
        if (gym.role() == TRAINER) {
            int trainer = ownTrainer(gym.id());
            if (!Objects.equals(workout.entrenadorId(), trainer)) {
                throw WorkoutStore.notFound();
            }
            store.requireStudent(gym.id(), trainer, workout.clienteId());
        }
    }

    private WorkoutStore.Viewer viewer(ActiveTenantResolver.ActiveTenant gym) {
        return switch (gym.role()) {
            case TRAINER -> new WorkoutStore.Viewer(null, ownTrainer(gym.id()));
            case MEMBER -> new WorkoutStore.Viewer(
                profiles.ownClient(gym.id(), ActiveTenantResolver.requirePrincipal().identityId()), null);
            case GYM_OWNER, GYM_ADMIN -> new WorkoutStore.Viewer(null, null);
        };
    }

    private int ownTrainer(long gym) {
        return store.ownTrainer(gym, ActiveTenantResolver.requirePrincipal().identityId());
    }

    private static void validatePage(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Paginación no válida");
        }
    }
}
