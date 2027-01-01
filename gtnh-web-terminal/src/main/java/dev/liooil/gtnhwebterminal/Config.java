package dev.liooil.gtnhwebterminal;

import java.io.File;

import net.minecraftforge.common.config.Configuration;

public final class Config {

    public static boolean enabled = true;
    public static String bindAddress = "127.0.0.1";
    public static int httpPort = 8765;
    public static String microsoftClientId = "";
    public static int sessionHours = 12;
    public static boolean secureCookies = false;
    public static int maxNodes = 400;
    public static boolean includeChests = true;
    public static int containerRadius = 16;
    public static int maxWorkshopChunks = 4;
    public static boolean allowPlatformBuild = false;
    public static boolean allowProgression = false;
    public static String webLocale = "zh_CN";
    static final java.util.Properties assets = new java.util.Properties();

    private Config() {}

    public static void synchronizeConfiguration(File configFile) {
        // Forge may create the file in its constructor. Capture this before loading.
        // On upgrades keep existing operator files byte-for-byte intact, including retired keys.
        boolean createDefaults = !configFile.exists();
        Configuration configuration = new Configuration(configFile);
        configuration.load();
        allowProgression = configuration.getBoolean("allowProgression", Configuration.CATEGORY_GENERAL, false,
            "Enable per-player starter plots and progression on this trusted server.");
        maxWorkshopChunks = configuration.getInt("maxWorkshopChunks", "performance", 4, 1, 48,
            "Maximum personal Terminal claims, including reservations and paused sites. Independent of SU.");
        allowPlatformBuild = configuration.getBoolean("allowPlatformBuild", Configuration.CATEGORY_GENERAL, false,
            "Allow paid construction on personal Terminal claims. Trusted private worlds only.");

        enabled = configuration.getBoolean(
            "enabled",
            Configuration.CATEGORY_GENERAL,
            enabled,
            "Start the Web Terminal HTTP service on a dedicated or integrated server.");
        bindAddress = configuration.getString(
            "bindAddress",
            Configuration.CATEGORY_GENERAL,
            bindAddress,
            "Address to bind. Keep 127.0.0.1 unless a TLS reverse proxy or trusted network fronts it.").trim();
        httpPort = configuration.getInt(
            "httpPort",
            Configuration.CATEGORY_GENERAL,
            httpPort,
            0,
            65535,
            "Web service TCP port. 0 picks an ephemeral port (the actual port is logged at startup).");
        microsoftClientId = configuration.getString(
            "microsoftClientId",
            Configuration.CATEGORY_GENERAL,
            microsoftClientId,
            "Microsoft Entra public client ID for device-code sign-in on online-mode servers. Enable public client flows in the app registration. Leave empty on offline-mode servers.").trim();
        sessionHours = clamp(
            configuration.getInt(
                "sessionHours",
                "authentication",
                sessionHours,
                1,
                168,
                "Lifetime of an in-memory web player session. Invalidated when the server restarts."),
            1,
            168);
        secureCookies = configuration.getBoolean(
            "secureCookies",
            "authentication",
            secureCookies,
            "Add the Secure attribute to the session cookie. Enable only when the page is served over HTTPS.");
        maxNodes = clamp(
            configuration.getInt(
                "maxNodes",
                "performance",
                maxNodes,
                1,
                5000,
                "Maximum machines/chests included in one loaded-block snapshot."),
            1,
            5000);
        includeChests = configuration.getBoolean(
            "includeChests",
            "prototype",
            includeChests,
            "Include loaded vanilla chests so the first machine loop can move real stacks in both directions.");
        containerRadius = clamp(
            configuration.getInt(
                "containerRadius",
                "prototype",
                containerRadius,
                0,
                128,
                "Legacy switch for vanilla chests in personal workshops. 0 disables chests."),
            0,
            128);

        webLocale = GtnhI18n.normalizeLocale(configuration.getString(
            "webLocale",
            Configuration.CATEGORY_GENERAL,
            webLocale,
            "Web labels: zh_CN or en_US. Missing translations fall back to English and server labels.").trim());
        for (String key : new String[] { "clientDir", "launcherRoot", "minecraftClientJar", "minecraftAssets",
            "resourcePacks", "packMode", "textureCacheMiB" }) {
            String fallback = key.equals("packMode") ? "fill" : key.equals("textureCacheMiB") ? "16" : "";
            assets.setProperty(key, configuration.getString(key, "assets", fallback,
                "Optional local assets. Overridden by -Dgtweb." + key + ". See release documentation.").trim());
        }

        if (createDefaults && configuration.hasChanged()) {
            configuration.save();
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
