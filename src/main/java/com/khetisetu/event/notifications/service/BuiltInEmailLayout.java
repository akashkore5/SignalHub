package com.khetisetu.event.notifications.service;

/**
 * Plain layout used when a tenant has no layout in the DB yet, or its layout is
 * broken (no {{{content}}} slot). Keeps emails readable instead of failing.
 * Uses only the shared values every email gets (see EmailTemplateRenderer).
 */
final class BuiltInEmailLayout {

    private BuiltInEmailLayout() {
    }

    static final String HTML = """
            <!DOCTYPE html>
            <html>
            <head>
              <meta charset="UTF-8">
              <meta name="viewport" content="width=device-width, initial-scale=1.0">
            </head>
            <body style="margin:0;padding:0;background:#f4f4f4;font-family:Arial,Helvetica,sans-serif;">
              <div style="max-width:640px;margin:30px auto;background:#ffffff;border-radius:12px;overflow:hidden;">
                <div style="padding:20px;text-align:center;border-bottom:1px solid #eeeeee;">
                  <img src="{{logoUrl}}" alt="{{tenantName}}" style="max-width:80px;">
                </div>
                <div style="padding:20px;color:#333333;font-size:15px;line-height:1.6;">
                  {{{content}}}
                </div>
                <div style="padding:20px;text-align:center;font-size:13px;color:#999999;border-top:1px solid #eeeeee;">
                  &copy; {{year}} {{tenantName}} &middot; <a href="{{siteUrl}}" style="color:#28a745;">{{siteUrl}}</a>
                </div>
              </div>
            </body>
            </html>
            """;
}
