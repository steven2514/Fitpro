package com.proyecto.fitpro.tenant;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Configuration
class GlobalAuthSecurity {

    static final String BASE = "/api/v1/auth";

    @Bean
    @Order(1)
    SecurityFilterChain globalApi(HttpSecurity http, GlobalSessions sessions, GlobalCredentials credentials,
                                  SensitiveRequestLimit limits)
            throws Exception {
        return http.securityMatcher("/api/v1/**")
            .securityContext(context -> context.securityContextRepository(sessions.contextRepository()))
            .headers(headers -> headers
                .referrerPolicy(policy -> policy.policy(ReferrerPolicy.NO_REFERRER))
                .contentSecurityPolicy(csp -> csp.policyDirectives("default-src 'none'; frame-ancestors 'none'; base-uri 'none'")))
            .csrf(csrf -> csrf.csrfTokenRepository(sessions.csrfRepository()))
            .formLogin(AbstractHttpConfigurer::disable)
            .httpBasic(AbstractHttpConfigurer::disable)
            .logout(AbstractHttpConfigurer::disable)
            .requestCache(AbstractHttpConfigurer::disable)
            .exceptionHandling(errors -> errors
                .authenticationEntryPoint((request, response, error) -> response.setStatus(401))
                .accessDeniedHandler((request, response, error) -> response.setStatus(403)))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.GET, BASE + "/csrf").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/health/live", "/api/v1/health/ready").permitAll()
                .requestMatchers(HttpMethod.POST, BASE + "/login", BASE + "/password/forgot",
                    BASE + "/password/reset", BASE + "/invitations/accept").permitAll()
                .requestMatchers(HttpMethod.GET, BASE + "/gyms", BASE + "/gym", BASE + "/platform-mfa").authenticated()
                .requestMatchers(HttpMethod.POST, BASE + "/logout", BASE + "/gym", BASE + "/invitations",
                    BASE + "/legacy-links", BASE + "/platform-mfa").authenticated()
                .requestMatchers(HttpMethod.GET, "/api/v1/trainers/me/dashboard").authenticated()
                .requestMatchers(HttpMethod.GET, "/api/v1/clients/me/dashboard").authenticated()
                .requestMatchers("/api/v1/clients", "/api/v1/clients/*", "/api/v1/trainers", "/api/v1/trainers/*",
                    "/api/v1/trainers/*/classes", "/api/v1/trainers/*/students")
                    .authenticated()
                .requestMatchers("/api/v1/classes", "/api/v1/classes/**").authenticated()
                .requestMatchers("/api/v1/plans", "/api/v1/plans/**", "/api/v1/subscriptions", "/api/v1/subscriptions/**")
                    .authenticated()
                .requestMatchers("/api/v1/workout-sessions", "/api/v1/workout-sessions/**").authenticated()
                .requestMatchers("/api/v1/personal-workouts", "/api/v1/personal-workouts/**").authenticated()
                .requestMatchers("/api/v1/workouts", "/api/v1/workouts/**").authenticated()
                .requestMatchers("/api/v1/nutrition", "/api/v1/nutrition/**", "/api/v1/progress/**").authenticated()
                .requestMatchers(HttpMethod.GET, "/api/v1/reports/**").authenticated()
                .requestMatchers("/api/v1/platform/**").authenticated()
                .requestMatchers("/api/v1/payments", "/api/v1/payments/**", "/api/v1/attendance", "/api/v1/attendance/**").authenticated()
                .anyRequest().denyAll())
            .addFilterAfter(new OncePerRequestFilter() {
                @Override
                protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                                FilterChain chain) throws ServletException, IOException {
                    GlobalIdentityPrincipal principal = ActiveTenantResolver.currentPrincipal();
                    if (principal != null && !credentials.isCurrent(principal)) {
                        sessions.clearAuthentication(request, response);
                        principal = null;
                    }
                    String path = request.getServletPath();
                    if (path.isEmpty()) path = request.getRequestURI().substring(request.getContextPath().length());
                    if ("POST".equals(request.getMethod())) {
                        var limit = switch (path) {
                            case BASE + "/platform-mfa" -> new Limit("mfa", 5);
                            case BASE + "/login" -> new Limit("login", 120);
                            case BASE + "/password/forgot" -> new Limit("forgot", 15);
                            case BASE + "/password/reset" -> new Limit("reset", 25);
                            case BASE + "/invitations/accept" -> new Limit("invitation-accept", 30);
                            case BASE + "/invitations" -> new Limit("invitation-issue", 30);
                            case "/api/v1/attendance/redeem", "/api/v1/attendance/reconcile" -> new Limit("attendance-redeem", 15);
                            case "/api/v1/attendance/tokens" -> new Limit("attendance-issue", 60);
                            case "/api/v1/payments" -> new Limit("payment", 60);
                            default -> null;
                        };
                        if (limit != null && !limits.allow(limit.name(),
                            principal == null ? "ip:" + request.getRemoteAddr() : "id:" + principal.identityId(), limit.maximum())) {
                            response.setStatus(429);
                            response.setHeader("Retry-After", "60");
                            return;
                        }
                    }
                    chain.doFilter(request, response);
                }
            }, SecurityContextHolderFilter.class)
            .build();
    }

    private record Limit(String name, int maximum) {}
}
