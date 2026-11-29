package com.khetisetu.event.notifications.provider;

import com.khetisetu.event.notifications.dto.NotificationRequestEvent;
import com.khetisetu.event.notifications.model.Notification;
import com.khetisetu.event.notifications.model.Tenant;
import com.khetisetu.event.notifications.service.EmailTemplateRenderer;
import com.khetisetu.event.notifications.service.EmailTemplateRenderer.RenderedEmail;
import com.khetisetu.event.notifications.service.GlobalRateLimiter;
import com.khetisetu.event.notifications.service.TenantService;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component("EMAIL")
@RequiredArgsConstructor
@Slf4j
public class EmailProvider implements NotificationProvider {

    private final List<EmailSender> emailSenders;
    private final EmailTemplateRenderer emailTemplateRenderer;
    private final GlobalRateLimiter globalRateLimiter;
    private final TenantService tenantService;

    @Value("${email.enabled:true}")
    private boolean enabled;

    @Value("${email.daily.limit:300}")
    private int dailyLimit;

    @Value("${email.provider:BREVO}")
    private String activeProviderName;

    private EmailSender activeSender;

    @PostConstruct
    public void init() {
        // Select active sender
        this.activeSender = emailSenders.stream()
                .filter(s -> s.getProviderName().equalsIgnoreCase(activeProviderName))
                .findFirst()
                .orElse(null);

        if (this.activeSender == null && !emailSenders.isEmpty()) {
            this.activeSender = emailSenders.get(0);
            log.warn("Configured provider '{}' not found. Falling back to '{}'", activeProviderName,
                    activeSender.getProviderName());
        } else if (this.activeSender == null) {
            log.error("No EmailSender implementations found!");
        } else {
            log.info("EmailProvider initialized. Active Sender: {}. Daily Limit: {}", activeSender.getProviderName(),
                    dailyLimit);
        }
    }

    @Override
    public String getType() {
        return "EMAIL";
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }

    @Override
    public void send(NotificationRequestEvent event, Notification notification) throws Exception {
        if (activeSender == null) {
            throw new IllegalStateException("No active EmailSender configured");
        }

        log.info("Sending EMAIL to {} using template {}", event.recipient(), event.templateName());

        if (!globalRateLimiter.tryAcquire("EMAIL", dailyLimit)) {
            log.warn("Daily email limit exceeded. Dropping email to {}", event.recipient());
            throw new RuntimeException("Daily email limit exceeded");
        }

        // 1. Resolve who this is sent on behalf of, from the tenant registry.
        //    Deliberately NOT from event.senderConfig(): that carried SMTP
        //    credentials in the message payload which were never used to send
        //    anything, and hardcoding a khetisetu fallback here would mail
        //    dyopact's users under the wrong brand. An unknown or disabled
        //    tenant throws — a visible failure beats a wrongly-branded email.
        Tenant tenant = tenantService.resolveForSend(event.tenantId());

        // 2. Build subject + HTML: the admin template in Mongo if there is one,
        //    otherwise the template files (see EmailTemplateRenderer).
        //    recipientEmail / notificationId let layouts build unsubscribe and tracking links.
        Map<String, String> values = new HashMap<>(event.params() != null ? event.params() : Map.of());
        values.putIfAbsent("recipientEmail", event.recipient());
        if (notification.getId() != null) {
            values.putIfAbsent("notificationId", notification.getId());
        }
        RenderedEmail email = emailTemplateRenderer.render(tenant, event.templateName(), event.language(), values);
        String subject = email.subject();
        String htmlContent = email.html();

        // 3. Store in notification record for future retrieval
        notification.setSubject(subject);
        notification.setContent(htmlContent);

        // 4. Send via Provider (Strategy)
        try {
            activeSender.sendEmail(
                    tenant.getSenderEmail(),
                    tenant.getSenderName(),
                    event.recipient(),
                    subject,
                    htmlContent);
            log.info("Email sent successfully to {} via {}", event.recipient(), activeSender.getProviderName());
        } catch (Exception e) {
            log.error("Failed to send email to {}: {}", event.recipient(), e.getMessage(), e);
            throw e;
        }
    }
}
