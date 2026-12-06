package com.proyecto.fitpro.tenant;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import static com.proyecto.fitpro.tenant.OperationalProfileDtos.ResultPage;
import static com.proyecto.fitpro.tenant.WorkoutDtos.*;

@RestController
@RequestMapping("/api/v1/workouts")
class TenantWorkoutsController {

    private final GlobalSessions sessions;
    private final TenantWorkouts workouts;

    TenantWorkoutsController(GlobalSessions sessions, TenantWorkouts workouts) {
        this.sessions = sessions;
        this.workouts = workouts;
    }

    @GetMapping
    ResultPage<Workout> workouts(HttpServletRequest request, @RequestParam(required = false) Integer clienteId,
                                 @RequestParam(required = false) Integer entrenadorId,
                                 @RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "") String nivel,
                                 @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return workouts.workouts(gym(request), clienteId, entrenadorId, q, nivel, page, size);
    }

    @GetMapping("/{id}")
    Workout workout(HttpServletRequest request, @PathVariable int id) {
        return workouts.workout(gym(request), id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Workout create(HttpServletRequest request, @Valid @RequestBody NewWorkout input) {
        return workouts.createWorkout(gym(request), input);
    }

    @PutMapping("/{id}")
    Workout update(HttpServletRequest request, @PathVariable int id, @Valid @RequestBody WorkoutDetails details) {
        return workouts.updateWorkout(gym(request), id, details);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(HttpServletRequest request, @PathVariable int id) {
        workouts.deleteWorkout(gym(request), id);
    }

    @GetMapping("/{workout}/exercises")
    ResultPage<Exercise> exercises(HttpServletRequest request, @PathVariable int workout,
                                  @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return workouts.exercises(gym(request), workout, page, size);
    }

    @GetMapping("/{workout}/exercises/{id}")
    Exercise exercise(HttpServletRequest request, @PathVariable int workout, @PathVariable int id) {
        return workouts.exercise(gym(request), workout, id);
    }

    @PostMapping("/{workout}/exercises")
    @ResponseStatus(HttpStatus.CREATED)
    Exercise addExercise(HttpServletRequest request, @PathVariable int workout, @Valid @RequestBody ExerciseDetails details) {
        return workouts.addExercise(gym(request), workout, details);
    }

    @PutMapping("/{workout}/exercises/{id}")
    Exercise editExercise(HttpServletRequest request, @PathVariable int workout, @PathVariable int id,
                          @Valid @RequestBody ExerciseDetails details) {
        return workouts.updateExercise(gym(request), workout, id, details);
    }

    @DeleteMapping("/{workout}/exercises/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteExercise(HttpServletRequest request, @PathVariable int workout, @PathVariable int id) {
        workouts.deleteExercise(gym(request), workout, id);
    }

    @GetMapping("/catalog")
    ResultPage<CatalogEntry> catalog(HttpServletRequest request, @RequestParam(defaultValue = "") String q,
                                     @RequestParam(defaultValue = "") String grupo,
                                     @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return workouts.catalog(gym(request), q, grupo, page, size);
    }

    @GetMapping("/catalog/{id}")
    CatalogEntry catalogEntry(HttpServletRequest request, @PathVariable long id) {
        return workouts.catalogEntry(gym(request), id);
    }

    @PostMapping("/catalog")
    @ResponseStatus(HttpStatus.CREATED)
    CatalogEntry createCatalog(HttpServletRequest request, @Valid @RequestBody CatalogDetails details) {
        return workouts.createCatalog(gym(request), details);
    }

    @PutMapping("/catalog/{id}")
    CatalogEntry updateCatalog(HttpServletRequest request, @PathVariable long id, @Valid @RequestBody CatalogDetails details) {
        return workouts.updateCatalog(gym(request), id, details);
    }

    @DeleteMapping("/catalog/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteCatalog(HttpServletRequest request, @PathVariable long id) {
        workouts.deleteCatalog(gym(request), id);
    }

    private String gym(HttpServletRequest request) {
        String slug = sessions.selectedGym(request);
        if (slug == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Selecciona un gimnasio primero");
        }
        return slug;
    }
}
