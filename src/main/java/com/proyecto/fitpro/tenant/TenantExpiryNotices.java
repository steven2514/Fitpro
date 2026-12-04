package com.proyecto.fitpro.tenant;

import com.proyecto.fitpro.service.NotificacionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;

@Service
class TenantExpiryNotices {

    private static final Logger log = LoggerFactory.getLogger(TenantExpiryNotices.class);
    private static final int GYM_BATCH_SIZE = 50;
    private static final int NOTICE_BATCH_SIZE = 25;
    private static final LocalTime SEND_FROM = LocalTime.of(8, 0);
    private static final LocalTime SEND_UNTIL = LocalTime.of(20, 0);

    private final ExpiryNoticeStore store;
    private final NotificacionService notifications;

    TenantExpiryNotices(ExpiryNoticeStore store, NotificacionService notifications) {
        this.store = store;
        this.notifications = notifications;
    }

    void process(Instant now) {
        long cursor = 0;
        while (true) {
            var gyms = store.activeGyms(cursor, GYM_BATCH_SIZE);
            if (gyms.isEmpty()) {
                return;
            }
            for (var gym : gyms) {
                try {
                    var local = now.atZone(ZoneId.of(gym.zone()));
                    if (!local.toLocalTime().isBefore(SEND_FROM) && local.toLocalTime().isBefore(SEND_UNTIL)) {
                        processGym(gym.id(), local.toLocalDate());
                    }
                } catch (RuntimeException e) {
                    log.warn("No se pudo completar el lote de avisos de un gimnasio ({})", e.getClass().getSimpleName());
                }
            }
            cursor = gyms.getLast().id();
        }
    }

    private void processGym(long tenant, LocalDate today) {
        store.enqueue(tenant, today);
        for (int i = 0; i < NOTICE_BATCH_SIZE; i++) {
            var claim = store.claim(tenant, today);
            if (claim.isEmpty()) {
                return;
            }
            var reserved = claim.get();
            reserved.delivery().ifPresent(delivery -> dispatch(tenant, reserved.id(), delivery));
        }
    }

    private void dispatch(long tenant, long id, ExpiryNoticeStore.Delivery delivery) {
        ExpiryNoticeStore.Outcome outcome = ExpiryNoticeStore.Outcome.UNCONFIRMED;
        try {
            if (notifications.enviar(delivery.recipient(), "Fortiva · Vencimiento de tu suscripción", """
                Tu plan %s en %s tiene fecha de fin %s (hora local del gimnasio).
                Contacta a tu gimnasio si deseas renovar.
                """.formatted(delivery.plan(), delivery.gym(), delivery.expiry()))) {
                outcome = ExpiryNoticeStore.Outcome.SENT;
            }
        } catch (RuntimeException e) {
            log.warn("No se pudo confirmar un aviso de vencimiento ({})", e.getClass().getSimpleName());
        }
        store.finish(tenant, id, outcome);
    }
}
