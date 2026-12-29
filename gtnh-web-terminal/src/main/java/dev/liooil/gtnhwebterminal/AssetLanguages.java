package dev.liooil.gtnhwebterminal;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Ordered .lang overlays, with a single budget shared between locales. */
final class AssetLanguages {
    private final Map<String, String> labels = new HashMap<>();
    private int remaining = 64 << 20;

    Map<String, String> load(AssetIndex index, String locale, MinecraftObjects objects) {
        apply(index, "en_us.lang/0"); // fill packs
        apply(index, "en_us.lang/1"); // client
        try (InputStream in = AssetLanguages.class.getResourceAsStream("/assets/minecraft/lang/en_US.lang")) {
            if (in != null) parse(AssetIndex.bounded(in, Math.min(remaining, AssetIndex.LANG_LIMIT)));
        } catch (IOException | RuntimeException ignored) { index.skipped++; }
        overlays(index, "en_us.lang/");
        if ("zh_CN".equals(locale)) {
            apply(index, "zh_cn.lang/0");
            apply(index, "zh_cn.lang/1");
            if (objects != null) {
                byte[] bytes = objects.read("minecraft/lang/zh_CN.lang");
                try {
                    if (bytes != null && bytes.length <= remaining) parse(bytes);
                    else index.skipped++;
                } catch (IOException ignored) { index.skipped++; }
            }
            overlays(index, "zh_cn.lang/");
        }
        return labels;
    }

    private void overlays(AssetIndex index, String prefix) {
        apply(index, prefix + "2"); // mods sorted by namespace
        apply(index, prefix + "3"); // txloader sorted by relative path
        apply(index, prefix + "4"); // override packs
    }

    private void apply(AssetIndex index, String prefix) {
        for (Map.Entry<String, AssetIndex.Entry> file : index.languages.entrySet()) {
            if (!file.getKey().startsWith(prefix)) continue;
            for (AssetIndex.Entry e = file.getValue(); e != null; e = e.next) {
                if (e.size > remaining) { index.skipped++; continue; }
                try {
                    parse(index.read(e));
                    break;
                } catch (IOException | RuntimeException ignored) { index.skipped++; }
            }
        }
    }

    private void parse(byte[] bytes) throws IOException {
        remaining -= bytes.length;
        String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        int start = text.startsWith("\ufeff") ? 1 : 0;
        while (start < text.length()) {
            int end = text.indexOf('\n', start);
            if (end < 0) end = text.length();
            int next = end + 1;
            if (end > start && text.charAt(end - 1) == '\r') end--;
            if (end > start && text.charAt(start) != '#' && end - start <= 66561) {
                String line = text.substring(start, end);
                int eq = line.indexOf('=');
                if (eq >= 0 && eq <= 1024 && line.length() - eq <= 65537) {
                    String key = line.substring(0, eq);
                    if (labels.size() < 200000 || labels.containsKey(key)) labels.put(key, line.substring(eq + 1));
                }
            }
            start = next;
        }
    }
}
