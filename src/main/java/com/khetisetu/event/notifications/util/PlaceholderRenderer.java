package com.khetisetu.event.notifications.util;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fills placeholders in templates that admins edit from the dashboard.
 *
 * <pre>
 *   {{name}}     value, HTML-escaped by {@link #renderHtml} (safe for user input like names)
 *   {{{name}}}   value inserted as-is (only for trusted HTML, e.g. {{{content}}} in a layout)
 * </pre>
 *
 * <p>Why not Thymeleaf? Thymeleaf expressions can run Java code, so a stolen
 * admin login could run commands on this server through a template. Plain
 * value replacement can't do that.
 *
 * <p>Rules:
 * <ul>
 *   <li>Everything is replaced in one pass, so a value that itself contains
 *       {@code {{...}}} is never expanded again.</li>
 *   <li>A placeholder with no value becomes an empty string.
 *       Use {@link #findMissing} to log or show those.</li>
 * </ul>
 */
public final class PlaceholderRenderer {

    /** Matches {{{name}}} (group 1) or {{name}} (group 2). Spaces inside the braces are allowed. */
    private static final Pattern PLACEHOLDER = Pattern.compile(
            "\\{\\{\\{\\s*([A-Za-z0-9_.-]+)\\s*\\}\\}\\}"
                    + "|\\{\\{\\s*([A-Za-z0-9_.-]+)\\s*\\}\\}");

    private PlaceholderRenderer() {
    }

    /** For email bodies and layouts: {{name}} values are HTML-escaped. */
    public static String renderHtml(String template, Map<String, String> values) {
        return render(template, values, true);
    }

    /** For email subjects, SMS and push text: nothing is escaped. */
    public static String renderText(String template, Map<String, String> values) {
        return render(template, values, false);
    }

    /** Names used in the template that have no value (missing or null), in order of first use. */
    public static Set<String> findMissing(String template, Map<String, String> values) {
        Set<String> missing = new LinkedHashSet<>();
        if (template == null || template.isEmpty()) {
            return missing;
        }
        Matcher matcher = PLACEHOLDER.matcher(template);
        while (matcher.find()) {
            String name = placeholderName(matcher);
            if (values == null || values.get(name) == null) {
                missing.add(name);
            }
        }
        return missing;
    }

    /** True when the template contains {{{name}}}, e.g. a layout's {{{content}}} slot. */
    public static boolean hasRawPlaceholder(String template, String name) {
        if (template == null) {
            return false;
        }
        Matcher matcher = PLACEHOLDER.matcher(template);
        while (matcher.find()) {
            boolean isRaw = matcher.group(1) != null;
            if (isRaw && name.equals(matcher.group(1))) {
                return true;
            }
        }
        return false;
    }

    private static String render(String template, Map<String, String> values, boolean escapeHtml) {
        if (template == null || template.isEmpty()) {
            return "";
        }
        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuilder result = new StringBuilder();

        while (matcher.find()) {
            boolean isRaw = matcher.group(1) != null;
            String value = valueOf(placeholderName(matcher), values);

            String replacement = (escapeHtml && !isRaw) ? escapeHtml(value) : value;
            // quoteReplacement: values like "₹500" or "C:\path" must be inserted literally
            matcher.appendReplacement(result, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    private static String placeholderName(Matcher matcher) {
        return matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
    }

    private static String valueOf(String name, Map<String, String> values) {
        if (values == null) {
            return "";
        }
        String value = values.get(name);
        return value == null ? "" : value;
    }

    static String escapeHtml(String text) {
        StringBuilder escaped = new StringBuilder(text.length());
        for (char c : text.toCharArray()) {
            switch (c) {
                case '&' -> escaped.append("&amp;");
                case '<' -> escaped.append("&lt;");
                case '>' -> escaped.append("&gt;");
                case '"' -> escaped.append("&quot;");
                case '\'' -> escaped.append("&#39;");
                default -> escaped.append(c);
            }
        }
        return escaped.toString();
    }
}
