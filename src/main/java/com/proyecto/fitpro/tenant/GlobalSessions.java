package com.proyecto.fitpro.tenant;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
class GlobalSessions {

    private static final String ACTIVE_GYM = "FORTIVA_ACTIVE_GYM";

    private final HttpSessionSecurityContextRepository context = new HttpSessionSecurityContextRepository();
    private final HttpSessionCsrfTokenRepository csrf = new HttpSessionCsrfTokenRepository();

    GlobalSessions() {
        context.setSpringSecurityContextKey("FORTIVA_GLOBAL_SECURITY_CONTEXT");
        context.setDisableUrlRewriting(true);
        csrf.setSessionAttributeName("FORTIVA_GLOBAL_CSRF");
    }

    HttpSessionSecurityContextRepository contextRepository() {
        return context;
    }

    HttpSessionCsrfTokenRepository csrfRepository() {
        return csrf;
    }

    void authenticate(GlobalIdentityPrincipal principal, HttpServletRequest request, HttpServletResponse response) {
        if (request.getSession(false) != null) {
            request.changeSessionId();
        }
        clearGym(request);
        clearMfa(request);
        csrf.saveToken(null, request, response);

        var securityContext = SecurityContextHolder.createEmptyContext();
        securityContext.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
        SecurityContextHolder.setContext(securityContext);
        context.saveContext(securityContext, request, response);
    }

    void logout(HttpServletRequest request, HttpServletResponse response) {
        clearAuthentication(request, response);
        csrf.saveToken(null, request, response);
    }

    void clearAuthentication(HttpServletRequest request, HttpServletResponse response) {
        SecurityContextHolder.clearContext();
        context.saveContext(SecurityContextHolder.createEmptyContext(), request, response);
        clearGym(request);
        clearMfa(request);
    }

    void selectGym(HttpServletRequest request, String slug) {
        request.getSession().setAttribute(ACTIVE_GYM, slug);
    }

    String selectedGym(HttpServletRequest request) {
        var session = request.getSession(false);
        String selected = session == null ? null : (String) session.getAttribute(ACTIVE_GYM);
        String expected = request.getHeader("X-Fortiva-Tenant");
        if (expected != null && !expected.equals(selected)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "El gimnasio activo ha cambiado");
        }
        return selected;
    }

    void clearGym(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session != null) {
            session.removeAttribute(ACTIVE_GYM);
        }
    }

    private void clearMfa(HttpServletRequest request) {
        if (request.getSession(false) != null) request.getSession(false).removeAttribute(PlatformMfa.SESSION_ATTRIBUTE);
    }
}
