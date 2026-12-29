package dev.liooil.gtnhwebterminal;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/** Read only the installed 1.7.10 sound objects. No client audio is shipped in the mod. */
final class MiningSounds {
    private static final Pattern ALLOWED = Pattern.compile(
        "(?:(?:step|dig)/(?:wood|gravel|sand|grass|stone)[1-4]|liquid/splash)[.]ogg");
    private static volatile MinecraftObjects objects;

    private MiningSounds() {}

    static void install(MinecraftObjects source) { objects = source; }

    static byte[] read(String name) {
        MinecraftObjects source = objects;
        if (source == null || name == null || !ALLOWED.matcher(name).matches()) return null;
        byte[] bytes = source.read("minecraft/sounds/" + name);
        return bytes != null && bytes.length >= 4 && "OggS".equals(new String(bytes, 0, 4, StandardCharsets.US_ASCII))
            ? bytes : null;
    }
}
