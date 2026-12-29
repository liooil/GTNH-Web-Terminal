package dev.liooil.gtnhwebterminal;

import java.nio.charset.StandardCharsets;

/** Offline check against the local launcher's content-addressed 1.7.10 objects. */
public final class MiningSoundsCheck {
    private static void verify(String path) {
        byte[] data = MiningSounds.read(path);
        if (data == null || !new String(data, 0, Math.min(64, data.length), StandardCharsets.US_ASCII).contains("vorbis"))
            throw new AssertionError("Missing/invalid Ogg Vorbis asset: " + path);
    }

    public static void main(String[] args) {
        MiningSounds.install(RuntimeAssets.sounds(RuntimeAssets.configure(new AssetIndex(), java.util.List.of())));
        for (String type : new String[] { "step", "dig" }) {
            for (String sound : new String[] { "wood", "gravel", "stone", "grass", "sand" }) {
                for (int i = 1; i <= 4; i++) verify(type + "/" + sound + i + ".ogg");
            }
        }
        verify("liquid/splash.ogg");
        for (String invalid : new String[] { null, "../indexes/1.7.10.json", "dig/wood0.ogg", "dig/wood1.ogg/..",
            "mob/spider/death.ogg", "step/wood1.wav" }) {
            if (MiningSounds.read(invalid) != null) throw new AssertionError("Unexpected sound: " + invalid);
        }
        System.out.println("PASS 41 native sound objects and 6 rejected paths");
    }
}
