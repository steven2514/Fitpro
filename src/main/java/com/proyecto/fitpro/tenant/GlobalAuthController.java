package com.proyecto.fitpro.tenant;

import com.proyecto.fitpro.config.IntentosLoginService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping(GlobalAuthSecurity.BASE)
class GlobalAuthController {

    record Credentials(@NotBlank @Email @Size(max = 254) String email, @NotBlank @Size(max = 72) String password) {}
    record EmailInput(@NotBlank @Email @Size(max = 254) String email) {}
    record TokenPassword(@NotBlank @Size(min = 43, max = 43) String token, @Size(max = 72) String password) {}
    record SelectGym(@NotBlank @Size(max = 63) String slug) {}
    record Invite(@NotBlank @Email @Size(max = 254) String email, @NotNull TenantMembership.Role role) {}
    record LegacyLink(@NotNull AccountLinks.LegacySource source, @Positive int legacyId,
                      @NotBlank @Size(max = 72) String password) {}
    record CsrfResponse(String headerName, String token) {}
    record MfaCode(@jakarta.validation.constraints.Pattern(regexp = "[0-9]{6}") @NotBlank String code) {}

    private final GlobalSessions sessions;
    private final GlobalCredentials credentials;
    private final ActiveTenantResolver resolver;
    private final TenantInvitations invitations;
    private final AccountLinks links;
    private final GlobalPasswordRecovery recovery;
    private final IntentosLoginService attempts;
    private final PlatformMfa mfa;

    GlobalAuthController(GlobalSessions sessions, GlobalCredentials credentials, ActiveTenantResolver resolver,
                         TenantInvitations invitations, AccountLinks links, GlobalPasswordRecovery recovery,
                         IntentosLoginService attempts, PlatformMfa mfa) {
        this.sessions = sessions;
        this.credentials = credentials;
        this.resolver = resolver;
        this.invitations = invitations;
        this.links = links;
        this.recovery = recovery;
        this.attempts = attempts;
        this.mfa = mfa;
    }

    @GetMapping("/csrf")
    CsrfResponse csrf(CsrfToken csrf) {
        return new CsrfResponse(csrf.getHeaderName(), csrf.getToken());
    }

    @GetMapping("/platform-mfa")
    PlatformMfa.Status mfaStatus(HttpServletRequest request) { return mfa.status(request); }

    @PostMapping("/platform-mfa")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void verifyMfa(@Valid @RequestBody MfaCode body, HttpServletRequest request) {
        mfa.verify(body.code(), request);
    }

    @PostMapping("/login")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void login(@Valid @RequestBody Credentials body, HttpServletRequest request, HttpServletResponse response) {
        String key = attemptKey("login", request);
        try {
            sessions.authenticate(credentials.authenticate(body.email(), body.password()), request, response);
            attempts.registrarExito(key);
        } catch (BadCredentialsException e) {
            attempts.registrarFallo(key);
            throw e;
        }
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(HttpServletRequest request, HttpServletResponse response) {
        sessions.logout(request, response);
    }

    @GetMapping("/gyms")
    List<ActiveTenantResolver.ActiveTenant> availableGyms() {
        return resolver.availableTenants();
    }

    @PostMapping("/gym")
    ActiveTenantResolver.ActiveTenant select(@Valid @RequestBody SelectGym body, HttpServletRequest request) {
        sessions.clearGym(request);
        var gym = resolver.resolve(body.slug());
        sessions.selectGym(request, gym.slug());
        return gym;
    }

    @GetMapping("/gym")
    ActiveTenantResolver.ActiveTenant selected(HttpServletRequest request) {
        return resolveSelected(request);
    }

    @PostMapping("/invitations")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void invite(@Valid @RequestBody Invite body, HttpServletRequest request) {
        invitations.issue(resolveSelected(request).slug(), body.email(), body.role());
    }

    @PostMapping("/invitations/accept")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void acceptInvitation(@Valid @RequestBody TokenPassword body) {
        invitations.accept(body.token(), body.password());
    }

    @PostMapping("/legacy-links")
    @ResponseStatus(HttpStatus.CREATED)
    void linkLegacy(@Valid @RequestBody LegacyLink body, HttpServletRequest request) {
        String key = attemptKey("legacy-link", request);
        try {
            links.linkLegacy(body.source(), body.legacyId(), body.password());
            attempts.registrarExito(key);
        } catch (BadCredentialsException e) {
            attempts.registrarFallo(key);
            throw e;
        }
    }

    @PostMapping("/password/forgot")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void forgotPassword(@Valid @RequestBody EmailInput body, HttpServletRequest request) {
        attempts.registrarFallo(attemptKey("password-recovery", request));
        recovery.request(body.email());
    }

    @PostMapping("/password/reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void resetPassword(@Valid @RequestBody TokenPassword body) {
        recovery.reset(body.token(), body.password());
    }

    private ActiveTenantResolver.ActiveTenant resolveSelected(HttpServletRequest request) {
        String slug = sessions.selectedGym(request);
        if (slug == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Selecciona un gimnasio primero");
        }
        try {
            return resolver.resolve(slug);
        } catch (AccessDeniedException e) {
            sessions.clearGym(request);
            throw e;
        }
    }

    private String attemptKey(String operation, HttpServletRequest request) {
        String key = "fortiva:" + operation + ":" + request.getRemoteAddr();
        if (attempts.estaBloqueada(key)) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Inténtalo más tarde");
        }
        return key;
    }
}
