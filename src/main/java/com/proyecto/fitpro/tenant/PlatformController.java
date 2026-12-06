package com.proyecto.fitpro.tenant;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/platform")
class PlatformController {
    record GymInput(@NotBlank @Size(max = 120) String name, @NotBlank @Size(max = 64) String zone) {}
    record CreateGym(@NotBlank @Size(max = 63) String slug, @NotNull @Valid GymInput gym,
                     @NotNull @Positive Long ownerId) {}
    record GymState(@NotNull Tenant.Status status) {}
    record IdentityState(@NotNull GlobalIdentity.Status status) {}
    record LinkInput(@NotNull TenantMembership.Role role, @NotNull TenantMembership.Status status) {}

    private final PlatformAdmin admin;

    PlatformController(PlatformAdmin admin) {
        this.admin = admin;
    }

    @GetMapping("/dashboard")
    PlatformAdmin.Dashboard dashboard() { return admin.dashboard(); }

    @GetMapping("/gyms")
    OperationalProfileDtos.ResultPage<PlatformAdmin.Gym> gyms(@RequestParam(defaultValue = "") String q, @RequestParam(required = false) Tenant.Status status,
                @RequestParam(defaultValue = "0") int page) { return admin.gyms(q, status, page); }

    @PostMapping("/gyms")
    PlatformAdmin.Gym create(@Valid @RequestBody CreateGym input) { return admin.create(input); }

    @GetMapping("/gyms/{id}")
    PlatformAdmin.Gym gym(@PathVariable long id) { return admin.gymDetails(id); }

    @PutMapping("/gyms/{id}")
    PlatformAdmin.Gym edit(@PathVariable long id, @Valid @RequestBody GymInput input) { return admin.edit(id, input); }

    @PutMapping("/gyms/{id}/status")
    PlatformAdmin.Gym status(@PathVariable long id, @Valid @RequestBody GymState input) {
        return admin.gymStatus(id, input.status());
    }

    @GetMapping("/identities")
    OperationalProfileDtos.ResultPage<PlatformAdmin.Identity> identities(@RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "0") int page) {
        return admin.identities(q, page);
    }

    @PutMapping("/identities/{id}/status")
    PlatformAdmin.Identity identityStatus(@PathVariable long id, @Valid @RequestBody IdentityState input) {
        return admin.identityStatus(id, input.status());
    }

    @GetMapping("/gyms/{id}/memberships")
    OperationalProfileDtos.ResultPage<PlatformAdmin.Membership> memberships(@PathVariable long id, @RequestParam(defaultValue = "0") int page) {
        return admin.memberships(id, page);
    }

    @PutMapping("/gyms/{id}/memberships/{identity}")
    PlatformAdmin.Membership link(@PathVariable long id, @PathVariable long identity, @Valid @RequestBody LinkInput input) {
        return admin.link(id, identity, input);
    }

    @GetMapping("/audit")
    OperationalProfileDtos.ResultPage<PlatformAdmin.Audit> audit(@RequestParam(defaultValue = "0") int page) { return admin.audit(page); }
}
