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
    SecurityFilterChain globalApi(HttpSecurity http, GlobalSessions sessions, GlobalCredentials credentials)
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
                .requestMatchers(HttpMethod.POST, BASE + "/login", BASE + "/password/forgot",
                    BASE + "/password/reset", BASE + "/invitations/accept").permitAll()
                .requestMatchers(HttpMethod.GET, BASE + "/gyms", BASE + "/gym").authenticated()
                .requestMatchers(HttpMethod.POST, BASE + "/logout", BASE + "/gym", BASE + "/invitations",
                    BASE + "/legacy-links").authenticated()
                .requestMatchers(HttpMethod.GET, "/api/v1/trainers/me/dashboard").authenticated()
                .requestMatchers(HttpMethod.GET, "/api/v1/clients/me/dashboard").authenticated()
                .requestMatchers("/api/v1/clients", "/api/v1/clients/*", "/api/v1/trainers", "/api/v1/trainers/*",
                    "/api/v1/trainers/*/classes", "/api/v1/trainers/*/students")
                    .authenticated()
                .requestMatchers("/api/v1/classes", "/api/v1/classes/**").authenticated()
                .requestMatchers("/api/v1/plans", "/api/v1/plans/**", "/api/v1/subscriptions", "/api/v1/subscriptions/**")
                    .authenticated()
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
                    }
                    chain.doFilter(request, response);
                }
            }, SecurityContextHolderFilter.class)
            .build();
    }
}
