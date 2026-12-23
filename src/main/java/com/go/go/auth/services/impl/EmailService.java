package com.go.go.auth.services.impl;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import java.util.Collection;

@Slf4j @Service
public class EmailService {
    private final JavaMailSender mailSender;
    @Value("${app.frontend-url}") private String frontendUrl;
    @Value("${app.mail.from}") private String from;

    public EmailService(ObjectProvider<JavaMailSender> mailSenderProvider) {
        this.mailSender = mailSenderProvider.getIfAvailable();
    }

    public void sendVerification(String email, String token) { send(email, "Verify your account", frontendUrl + "/verify-email?token=" + token); }
    public void sendPasswordReset(String email, String token) { send(email, "Reset your password", frontendUrl + "/reset-password?token=" + token); }

    public void sendDailyReport(Collection<String> recipients, String subject, String html) {
        if (mailSender == null) {
            throw new IllegalStateException("Daily report email delivery is not configured");
        }
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, "UTF-8");
            helper.setFrom(from);
            helper.setTo(recipients.toArray(String[]::new));
            helper.setSubject(subject);
            helper.setText(html, true);
            mailSender.send(message);
        } catch (MessagingException | RuntimeException ex) {
            throw new IllegalStateException("Could not send daily project report", ex);
        }
    }

    /** Plain-text notification email. Best effort: failures are logged, never thrown. */
    public void sendNotification(String to, String subject, String body) {
        sendText(to, subject, body, "Notification");
    }

    private void send(String to, String subject, String link) {
        sendText(to, subject, "Open this link to continue: " + link, "Authentication");
    }

    private void sendText(String to, String subject, String text, String kind) {
        if (mailSender == null) {
            log.info("{} email delivery is not configured", kind);
            return;
        }
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, "UTF-8");
            helper.setFrom(from); helper.setTo(to); helper.setSubject(subject);
            helper.setText(text, false);
            mailSender.send(message);
            log.info("{} email sent to {}", kind, to);
        } catch (MessagingException | RuntimeException ex) {
            log.warn("Could not send {} email to {}: {}", kind.toLowerCase(java.util.Locale.ROOT), maskEmail(to),
                    ex.getClass().getSimpleName());
        }
    }

    private String maskEmail(String email) {
        int at = email.indexOf('@');
        return at <= 1 ? "***" : email.charAt(0) + "***" + email.substring(at);
    }
}
