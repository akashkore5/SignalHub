# Notification template seed files

Starting templates that SignalHub copies into Mongo (`notification_templates`) on startup.
After that, admins edit them from the admin dashboard — **Mongo is the source of truth, not these files.**

## Insert-only

`NotificationTemplateSeeder` only inserts templates that don't exist yet
(same tenant + kind + name + channel + language). It never overwrites, so admin edits survive every deploy.

To push a changed seed file to an environment: delete that template in the admin dashboard
(or in Mongo) and restart SignalHub.

Turn seeding off with `notification.templates.seed.enabled=false`.

## Folder layout

```
<tenant>/
  templates.json              which templates exist, their description and placeholders
  <lang>/subjects.json        email subjects, by template name
  <lang>/layouts/<name>.html  layouts — must contain {{{content}}}
  <lang>/email/<name>.html    email bodies (only the content; the layout adds banner and footer)
  <lang>/sms/<name>.txt       SMS text
```

Languages: `en hi mr kn ta te`.

## Placeholders

- `{{name}}` — value, HTML-escaped
- `{{{name}}}` — value inserted as-is (only `{{{content}}}` in layouts)

Every email also gets: `tenantName`, `siteUrl`, `logoUrl`, `year`, `createdDate`, `recipientEmail`, `notificationId`,
and `notificationUrl` — this email's page in the app (`siteUrl` + `/profile/notifications/` + `notificationId`),
used by the "View booking" buttons.

## Booking templates — values KhetiSetu must send

| Template | Values |
|---|---|
| `equipment_booking_created_owner` | ownerName, userName, equipmentName, equipmentType, startDate, endDate, totalPrice, status, bookingId, confirmUrl, rejectUrl |
| `equipment_booking_created_user` | userName, ownerName, equipmentName, equipmentType, village, startDate, endDate, totalPrice, status, bookingId |
| `equipment_booking_status` | recipientName, equipmentName, equipmentType, startDate, endDate, totalPrice, status, bookingId |
| `job_booking_created_employer` | ownerName (employer), userName (worker), jobTitle, jobType, startDate, endDate, status, bookingId, confirmUrl, rejectUrl |
| `job_booking_created_worker` | userName (worker), ownerName (employer), jobTitle, jobType, wage, village, startDate, endDate, status, bookingId |
| `job_booking_status` | recipientName, jobTitle, jobType, startDate, endDate, status, bookingId |
| `equipment_booking_created_sms` | bookingId, equipmentName, startDate, status |
| `equipment_booking_status_sms` | bookingId, equipmentName, status |
| `job_booking_created_sms` | bookingId, jobTitle, startDate, status |
| `job_booking_status_sms` | bookingId, jobTitle, status |

`totalPrice` and `wage` are numbers only — the template adds the ₹ sign.

## Translations

`kn`, `ta` and `te` were machine-written and **need a native-speaker review** before go-live.
`hi` and `mr` reuse the wording of the old templates where possible.
