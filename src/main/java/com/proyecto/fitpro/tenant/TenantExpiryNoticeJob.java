package com.proyecto.fitpro.tenant;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
@ConditionalOnProperty(name = "fortiva.notices.enabled", havingValue = "true")
class TenantExpiryNoticeJob {

    private final TenantExpiryNotices notices;
    private final ObjectProvider<JavaMailSender> mail;

    TenantExpiryNoticeJob(TenantExpiryNotices notices, ObjectProvider<JavaMailSender> mail) {
        this.notices = notices;
        this.mail = mail;
    }

    @Scheduled(fixedDelayString = "${fortiva.notices.interval:PT5M}", initialDelayString = "PT1M")
    public void checkExpiry() {
        if (mail.getIfAvailable() != null) {
            notices.process(Instant.now());
        }
    }
}
