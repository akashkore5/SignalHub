package com.khetisetu.event.notifications.model;

import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * A notification template that admins edit from the dashboard, stored in Mongo
 * so a change needs no deploy. Written by the KhetiSetu admin API, read here
 * when a notification is sent.
 *
 * <p>There are two kinds:
 * <ul>
 *   <li><b>CONTENT</b> — the subject and body of one notification, for one
 *       channel (EMAIL, SMS, PUSH) and one language.</li>
 *   <li><b>LAYOUT</b> — the outer email shell (banner, logo, footer). Its body
 *       must contain {@code {{{content}}}}, which is where the email goes.</li>
 * </ul>
 *
 * <p>Placeholders use {@code {{name}}} (HTML-escaped) and {@code {{{name}}}}
 * (inserted as-is). See {@link com.khetisetu.event.notifications.util.PlaceholderRenderer}.
 */
@Data
@Document(collection = NotificationTemplateDoc.COLLECTION)
public class NotificationTemplateDoc {

    public static final String COLLECTION = "notification_templates";

    public static final String KIND_CONTENT = "CONTENT";
    public static final String KIND_LAYOUT = "LAYOUT";

    public static final String CHANNEL_EMAIL = "EMAIL";
    public static final String CHANNEL_SMS = "SMS";
    public static final String CHANNEL_PUSH = "PUSH";

    @Id
    private String id;

    /** Product this template belongs to, e.g. "khetisetu". */
    private String tenantId;

    /** {@link #KIND_CONTENT} or {@link #KIND_LAYOUT}. */
    private String kind;

    /** Content: the template name producers send, e.g. "equipment_booking_created_owner". Layout: e.g. "default", "diwali-2026". */
    private String name;

    /** EMAIL, SMS or PUSH. Content only; empty for layouts. */
    private String channel;

    /** en, hi, mr, kn, ta or te. */
    private String language;

    /** Email subject or push title. Can use {{placeholders}}. */
    private String subject;

    /** HTML for emails and layouts, plain text for SMS and push. */
    private String body;

    /** Placeholders this template expects. Shown to admins as help; not enforced. */
    private List<String> placeholders = new ArrayList<>();

    /** Short note for admins, e.g. "Sent to the equipment owner when someone books". */
    private String description;

    /** Disabled templates are ignored, so the file template in the jar is used instead. */
    private boolean enabled = true;

    // ---- Layout only ----

    /** The layout used when no scheduled layout is active. One per tenant. */
    private boolean defaultLayout;

    /** A scheduled layout (festival, offer) is used from this moment. Null = not scheduled. */
    private Instant activeFrom;

    /** ...until this moment. Null = no end date. */
    private Instant activeTo;

    // ---- Audit ----

    private int version;
    private Instant createdAt;
    private Instant updatedAt;
    private String updatedBy;
}
