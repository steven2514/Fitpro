package com.proyecto.fitpro.tenant;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import static com.proyecto.fitpro.tenant.OperationalProfileDtos.*;

@RestController
@RequestMapping("/api/v1")
class OperationalProfilesController {

    private final GlobalSessions sessions;
    private final OperationalProfiles profiles;

    OperationalProfilesController(GlobalSessions sessions, OperationalProfiles profiles) {
        this.sessions = sessions;
        this.profiles = profiles;
    }

    @GetMapping("/clients")
    ResultPage<ClientProfile> clients(HttpServletRequest request, @RequestParam(defaultValue = "") String q,
                                     @RequestParam(required = false) TenantMembership.Status estadoMembresia,
                                     @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return profiles.clients(gym(request), q, estadoMembresia, page, size);
    }

    @GetMapping("/clients/{id}")
    ClientProfile client(HttpServletRequest request, @PathVariable int id) {
        return profiles.client(gym(request), id);
    }

    @PostMapping("/clients")
    @ResponseStatus(HttpStatus.CREATED)
    ClientProfile createClient(HttpServletRequest request, @Valid @RequestBody NewClient input) {
        return profiles.createClient(gym(request), input);
    }

    @PutMapping("/clients/{id}")
    ClientProfile updateClient(HttpServletRequest request, @PathVariable int id, @Valid @RequestBody ClientDetails input) {
        return profiles.updateClient(gym(request), id, input);
    }

    @DeleteMapping("/clients/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteClient(HttpServletRequest request, @PathVariable int id) {
        profiles.deleteClient(gym(request), id);
    }

    @GetMapping("/trainers")
    ResultPage<TrainerProfile> trainers(HttpServletRequest request, @RequestParam(defaultValue = "") String q,
                                       @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return profiles.trainers(gym(request), q, page, size);
    }

    @GetMapping("/trainers/{id}")
    TrainerProfile trainer(HttpServletRequest request, @PathVariable int id) {
        return profiles.trainer(gym(request), id);
    }

    @PostMapping("/trainers")
    @ResponseStatus(HttpStatus.CREATED)
    TrainerProfile createTrainer(HttpServletRequest request, @Valid @RequestBody NewTrainer input) {
        return profiles.createTrainer(gym(request), input);
    }

    @PutMapping("/trainers/{id}")
    TrainerProfile updateTrainer(HttpServletRequest request, @PathVariable int id, @Valid @RequestBody TrainerDetails input) {
        return profiles.updateTrainer(gym(request), id, input);
    }

    @DeleteMapping("/trainers/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteTrainer(HttpServletRequest request, @PathVariable int id) {
        profiles.deleteTrainer(gym(request), id);
    }

    private String gym(HttpServletRequest request) {
        String slug = sessions.selectedGym(request);
        if (slug == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Selecciona un gimnasio primero");
        }
        return slug;
    }
}
