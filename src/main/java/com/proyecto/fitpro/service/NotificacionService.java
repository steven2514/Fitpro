package com.proyecto.fitpro.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

/** Envía correos sin registrar destinatarios, cuerpos ni excepciones del proveedor SMTP. */
@Service
public class NotificacionService {

    private static final Logger log = LoggerFactory.getLogger(NotificacionService.class);

    private final ObjectProvider<JavaMailSender> mailSender;
    private final String remitente;

    public NotificacionService(ObjectProvider<JavaMailSender> mailSender,
            @Value("${fitpro.mail.remitente:FitPro <no-responder@fitpro.com>}") String remitente) {
        this.mailSender = mailSender;
        this.remitente = remitente;
    }

    @Async
    public void enviarEnSegundoPlano(String para, String asunto, String cuerpo) {
        enviar(para, asunto, cuerpo);
    }

    public boolean enviar(String para, String asunto, String cuerpo) {
        if (para == null || para.isBlank()) {
            return false;
        }
        JavaMailSender sender = mailSender.getIfAvailable();
        if (sender == null) {
            log.warn("Correo no configurado. No se pudo enviar una notificación.");
            return false;
        }
        try {
            SimpleMailMessage mensaje = new SimpleMailMessage();
            mensaje.setFrom(remitente);
            mensaje.setTo(para);
            mensaje.setSubject(asunto);
            mensaje.setText(cuerpo);
            sender.send(mensaje);
            return true;
        } catch (MailException e) {
            log.warn("El proveedor SMTP rechazó o no pudo entregar una notificación.");
            return false;
        }
    }
}
