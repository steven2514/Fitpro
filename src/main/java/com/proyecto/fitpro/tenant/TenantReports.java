package com.proyecto.fitpro.tenant;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;

import static com.proyecto.fitpro.tenant.OperationalProfileDtos.ResultPage;
import static com.proyecto.fitpro.tenant.ReportDtos.*;
import static com.proyecto.fitpro.tenant.TenantMembership.Role.GYM_ADMIN;
import static com.proyecto.fitpro.tenant.TenantMembership.Role.GYM_OWNER;

@Service
@Transactional(readOnly = true)
class TenantReports {

    private final ActiveTenantResolver resolver;
    private final TenantReportStore store;

    TenantReports(ActiveTenantResolver resolver, TenantReportStore store) {
        this.resolver = resolver;
        this.store = store;
    }

    public Dashboard dashboard(String slug, LocalDate from, LocalDate until) {
        var gym = authorize(slug);
        LocalDate today = LocalDate.now(gym.timeZone());
        return store.dashboard(gym.id(), today, gym.timeZone().getId(), Period.resolve(from, until, today));
    }

    public Growth growth(String slug, LocalDate from, LocalDate until) {
        var gym = authorize(slug);
        Period period = Period.resolve(from, until, LocalDate.now(gym.timeZone()));
        return new Growth(period, store.growth(gym.id(), period));
    }

    public ResultPage<PlanStats> plans(String slug, int page, int size) {
        var gym = authorize(slug);
        validatePage(page, size);
        return store.plans(gym.id(), LocalDate.now(gym.timeZone()), page, size);
    }

    public ResultPage<ClassStats> classes(String slug, int page, int size, ClassOrder order) {
        var gym = authorize(slug);
        validatePage(page, size);
        return store.classes(gym.id(), page, size, order);
    }

    public Contracts contracts(String slug, LocalDate from, LocalDate until, int page, int size) {
        var gym = authorize(slug);
        validatePage(page, size);
        var today = LocalDate.now(gym.timeZone());
        return store.contracts(gym.id(), today, Period.resolve(from, until, today), page, size);
    }

    public ResultPage<Notice> notices(String slug, NoticeStatus status, int page, int size) {
        var gym = authorize(slug);
        validatePage(page, size);
        return store.notices(gym.id(), status, page, size);
    }

    private ActiveTenantResolver.ActiveTenant authorize(String slug) {
        var gym = resolver.resolve(slug);
        if (gym.role() != GYM_OWNER && gym.role() != GYM_ADMIN) {
            throw new AccessDeniedException("Solo la gestión del gimnasio puede consultar sus reportes");
        }
        return gym;
    }

    private static void validatePage(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Paginación no válida");
        }
    }
}
