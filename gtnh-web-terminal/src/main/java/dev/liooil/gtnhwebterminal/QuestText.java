package dev.liooil.gtnhwebterminal;

import java.util.UUID;
import java.util.regex.Pattern;
import betterquesting.api.utils.UuidConverter;
import com.google.gson.JsonObject;

/** Visible BQ fields only. The terminal preloads GtnhI18n for Config.webLocale at startup. */
enum QuestText {
    NAME("quest", "name", "name"),
    DESCRIPTION("quest", "desc", "description"),
    LINE_NAME("questline", "name", "name"),
    LINE_DESCRIPTION("questline", "desc", "description");

    private static final Pattern COLOR = Pattern.compile("§.");
    private final String prefix, suffix, field;

    QuestText(String type, String property, String field) {
        this.prefix = "betterquesting." + type + ".";
        this.suffix = "." + property;
        this.field = field;
    }

    String key(UUID id) {
        return prefix + UuidConverter.encodeUuidStripPadding(id) + suffix;
    }

    void put(JsonObject row, UUID id, String raw) {
        String original = plain(raw);
        // An intentionally empty BQ field must stay empty, even with an older language pack.
        if (!original.trim().isEmpty() && "zh_CN".equals(Config.webLocale)) {
            String translated = lookup(id);
            if (translated == null) row.addProperty(field + "Fallback", true);
            else if (!translated.equals(original)) {
                row.addProperty(field, translated);
                row.addProperty(field + "Original", original);
                return;
            }
        }
        row.addProperty(field, original);
    }

    private String lookup(UUID id) {
        try {
            String key = key(id);
            String value = GtnhI18n.name(key);
            if (value == null || key.equals(value)) return null;
            String translated = plain(decode(value));
            String trimmed = translated.trim();
            return trimmed.isEmpty() || key.equals(trimmed) ? null : translated;
        } catch (RuntimeException | LinkageError unavailable) {
            // Never turn a dictionary/adapter failure into a failed quest request.
            return null;
        }
    }

    private static String plain(String value) {
        if (value == null) return "";
        return value.indexOf('§') < 0 ? value : COLOR.matcher(value).replaceAll("");
    }

    // Only translation templates use Formatter escapes. Never interpret arbitrary format strings.
    private static String decode(String value) {
        if (value.indexOf('%') < 0) return value;
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '%' && i + 1 < value.length()) {
                char next = value.charAt(i + 1);
                if (next == 'n' || next == '%') {
                    c = next == 'n' ? '\n' : '%';
                    i++;
                }
            }
            out.append(c);
        }
        return out.toString();
    }
}
