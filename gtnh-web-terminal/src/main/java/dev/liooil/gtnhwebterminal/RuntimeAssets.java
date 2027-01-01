package dev.liooil.gtnhwebterminal;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Comparator;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.ModContainer;

/** Once per logical server, using only this instance's optional client paths. Nothing is written to the inputs or the global game registries. */
final class RuntimeAssets {
    private RuntimeAssets() {}

    private static String option(String key) {
        return System.getProperty("gtweb." + key, Config.assets.getProperty(key, "")).trim();
    }

    private static Set<Path> activeMods(AssetIndex index) {
        Set<Path> sources = new TreeSet<>(Comparator.comparing((Path p) -> p.getFileName().toString())
            .thenComparing(Path::toString));
        Path own = null;
        try {
            for (ModContainer mod : Loader.instance().getActiveModList()) {
                try {
                    File file = mod.getSource();
                    if (file == null) continue;
                    Path source = AssetIndex.local(file.getPath());
                    if (GtnhWebTerminal.MODID.equals(mod.getModId())) own = source;
                    else sources.add(source);
                } catch (IOException | RuntimeException | LinkageError ignored) { index.skipped++; }
            }
        } catch (RuntimeException | LinkageError ignored) { index.skipped++; }
        if (own != null) sources.remove(own);
        return sources;
    }

    private static void packs(AssetIndex index, boolean override) {
        String[] packs = option("resourcePacks").split(Pattern.quote(File.pathSeparator), 33);
        for (int i = 0; i < Math.min(32, packs.length); i++) {
            String path = packs[i].trim();
            if (path.isEmpty()) continue;
            try {
                Path file = AssetIndex.local(path);
                if (Files.isDirectory(file) || path.toLowerCase(Locale.ROOT).endsWith(".zip")) {
                    String order = (override ? "4" : "0") + (100 + i);
                    index.add(file, AssetIndex.Kind.PACK, order);
                } else index.skipped++;
            } catch (IOException | RuntimeException ignored) { index.skipped++; }
        }
    }

    private static String launcher(File game) {
        String configured = option("launcherRoot");
        if (!configured.isEmpty() || game == null) return configured;
        try {
            Path dir = AssetIndex.local(game.getPath());
            Path parent = dir.getParent();
            if (parent == null) return "";
            Path instances = parent.getParent();
            if ((dir.endsWith(".minecraft") || dir.endsWith("minecraft")) && instances != null
                && instances.endsWith("instances") && instances.getParent() != null)
                return instances.getParent().toString();
            if (Files.isDirectory(dir.resolve("versions")) || Files.isDirectory(dir.resolve("assets")))
                return dir.toString();
        } catch (IOException | RuntimeException ignored) {}
        return "";
    }

    private static Path[] candidates(String launcher, String option, String... layouts) {
        String direct = option(option);
        if (direct.isEmpty() && launcher.isEmpty()) return new Path[0];
        if (!direct.isEmpty()) layouts = new String[] { direct };
        java.util.List<Path> result = new java.util.ArrayList<>();
        for (String path : layouts) {
            try {
                result.add(direct.isEmpty() ? AssetIndex.child(AssetIndex.local(launcher), path) : AssetIndex.local(path));
            } catch (IOException | RuntimeException ignored) {}
        }
        return result.toArray(new Path[0]);
    }

    static MinecraftObjects configure(AssetIndex index, Iterable<Path> mods) {
        return configure(index, mods, null);
    }

    static MinecraftObjects configure(AssetIndex index, Iterable<Path> mods, File game) {
        String launcher = launcher(game);
        String clientDir = option("clientDir");
        if (clientDir.isEmpty() && game != null) clientDir = game.getPath();
        boolean override = "override".equalsIgnoreCase(option("packMode"));
        if (!override) packs(index, false);
        boolean client = false;
        for (Path file : candidates(launcher, "minecraftClientJar", "libraries/com/mojang/minecraft/1.7.10/minecraft-1.7.10-client.jar",
            "versions/1.7.10/1.7.10.jar", ".minecraft/versions/1.7.10/1.7.10.jar")) {
            if (index.add(file, AssetIndex.Kind.CLIENT, "1")) { client = true; break; }
        }
        if (!client && (!option("minecraftClientJar").isEmpty() || !launcher.isEmpty())) index.skipped++;
        for (Path file : mods) index.add(file, AssetIndex.Kind.MOD, "2");
        if (override) packs(index, true);
        if (!clientDir.isEmpty()) {
            try {
                Path tx = AssetIndex.child(AssetIndex.local(clientDir), "config/txloader");
                index.add(tx, AssetIndex.Kind.TX, "3");
            } catch (IOException | RuntimeException ignored) { index.skipped++; }
        }
        for (Path root : candidates(launcher, "minecraftAssets", "assets", ".minecraft/assets")) {
            try { return new MinecraftObjects(root); }
            catch (IOException | RuntimeException ignored) { index.skipped++; }
        }
        if (!option("minecraftAssets").isEmpty() || !launcher.isEmpty()) index.skipped++;
        return null;
    }

    static MinecraftObjects sounds(MinecraftObjects explicit) {
        if (explicit != null || !option("minecraftAssets").isEmpty()) return explicit;
        try { return new MinecraftObjects(AssetIndex.local("../Prism-Portable/assets")); }
        catch (IOException | RuntimeException unavailable) { return null; }
    }

    static void start(File game) {
        long started = System.nanoTime();
        AssetIndex index = new AssetIndex();
        try {
            Set<Path> mods = activeMods(index);
            MinecraftObjects objects = configure(index, mods, game);
            GtnhI18n.install(new AssetLanguages().load(index, Config.webLocale, objects));
            MiningSounds.install(game == null ? sounds(objects) : objects);
            int mib = 16;
            try { mib = Integer.parseInt(option("textureCacheMiB")); } catch (NumberFormatException ignored) {}
            GtnhArtwork.install(new TextureStore(index, mib));
            GtnhWebTerminal.LOG.info("Local sources: {} mods, {} textures, {} labels, {} conflicts, {} skipped in {} ms",
                mods.size(), index.textures.size(), GtnhI18n.size(), index.conflicts, index.skipped, (System.nanoTime() - started) / 1_000_000L);
        } catch (RuntimeException | LinkageError failure) {
            index.close();
            stop();
            GtnhWebTerminal.LOG.warn("Local assets unavailable. Using fallback labels and graphics.");
        }
    }

    static void stop() {
        GtnhArtwork.install(new TextureStore(new AssetIndex(), 0));
        GtnhI18n.install(Collections.emptyMap());
        MiningSounds.install(null);
    }
}
