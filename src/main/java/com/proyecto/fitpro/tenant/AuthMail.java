package com.proyecto.fitpro.tenant;

import com.proyecto.fitpro.service.NotificacionService;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component
class AuthMail {

    private final NotificacionService mail;

    AuthMail(NotificacionService mail) {
        this.mail = mail;
    }

    void afterCommit(String email, String subject, String body) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                mail.enviarEnSegundoPlano(email, subject, body);
            }
        });
    }
}
