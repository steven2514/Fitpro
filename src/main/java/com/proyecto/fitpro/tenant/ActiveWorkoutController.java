package com.proyecto.fitpro.tenant;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;
import java.util.UUID;

import static com.proyecto.fitpro.tenant.ActiveWorkoutData.*;

@RestController
@RequestMapping("/api/v1/workout-sessions")
class ActiveWorkoutController {
    private final ActiveWorkoutSessions workouts;
    private final GlobalSessions sessions;

    ActiveWorkoutController(ActiveWorkoutSessions workouts, GlobalSessions sessions) {
        this.workouts = workouts;
        this.sessions = sessions;
    }

    @GetMapping("/current")
    ResponseEntity<View> current(HttpServletRequest request) {
        var current = workouts.current(gym(request));
        return current == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(current);
    }

    @GetMapping
    List<Listing> history(HttpServletRequest request) { return workouts.history(gym(request)); }

    @GetMapping("/{id}")
    View read(HttpServletRequest request, @PathVariable @Positive long id) { return workouts.read(gym(request), id); }

    @GetMapping("/{id}/previous/{exercise}")
    ResponseEntity<Previous> previous(HttpServletRequest request, @PathVariable @Positive long id, @PathVariable UUID exercise) {
        var previous = workouts.previous(gym(request), id, exercise);
        return previous == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(previous);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    View start(HttpServletRequest request, @Valid @RequestBody Start input) { return workouts.start(gym(request), input); }

    @PostMapping("/{id}/commands")
    View command(HttpServletRequest request, @PathVariable @Positive long id, @Valid @RequestBody Command input) {
        return workouts.command(gym(request), id, input);
    }

    private String gym(HttpServletRequest request) {
        String gym = sessions.selectedGym(request);
        if (gym == null) throw new ResponseStatusException(HttpStatus.CONFLICT, "Selecciona un gimnasio primero");
        return gym;
    }
}
