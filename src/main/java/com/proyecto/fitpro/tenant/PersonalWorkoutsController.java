package com.proyecto.fitpro.tenant;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/v1/personal-workouts")
class PersonalWorkoutsController {
    private final PersonalWorkouts workouts;
    private final GlobalSessions sessions;

    PersonalWorkoutsController(PersonalWorkouts workouts, GlobalSessions sessions) {
        this.workouts = workouts;
        this.sessions = sessions;
    }

    @GetMapping
    List<PersonalWorkouts.Item> list(HttpServletRequest request) { return workouts.list(gym(request)); }

    @GetMapping("/catalog")
    OperationalProfileDtos.ResultPage<WorkoutDtos.CatalogEntry> catalog(HttpServletRequest request,
            @RequestParam(defaultValue = "") @Size(max = 100) String q,
            @RequestParam(defaultValue = "0") @Min(0) @Max(10000) int page) {
        return workouts.catalog(gym(request), q, page);
    }

    @GetMapping("/{id}")
    PersonalWorkouts.Detail read(HttpServletRequest request, @PathVariable @Positive long id) {
        return workouts.read(gym(request), id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    PersonalWorkouts.Detail create(HttpServletRequest request, @Valid @RequestBody PersonalWorkoutPlan plan) {
        return workouts.create(gym(request), plan);
    }

    @PutMapping("/{id}")
    PersonalWorkouts.Detail update(HttpServletRequest request, @PathVariable @Positive long id,
                                   @Valid @RequestBody PersonalWorkoutPlan plan) {
        return workouts.update(gym(request), id, plan);
    }

    @PostMapping("/{id}/duplicate")
    @ResponseStatus(HttpStatus.CREATED)
    PersonalWorkouts.Detail duplicate(HttpServletRequest request, @PathVariable @Positive long id) {
        return workouts.duplicate(gym(request), id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(HttpServletRequest request, @PathVariable @Positive long id) { workouts.delete(gym(request), id); }

    private String gym(HttpServletRequest request) {
        String slug = sessions.selectedGym(request);
        if (slug == null) throw new ResponseStatusException(HttpStatus.CONFLICT, "Selecciona un gimnasio primero");
        return slug;
    }
}
