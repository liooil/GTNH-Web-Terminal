
plugins {
    id("com.gtnewhorizons.gtnhconvention")
}

// Guard upgrades from workspaces containing historical local exports.
tasks.withType<org.gradle.language.jvm.tasks.ProcessResources>().configureEach {
    exclude("assets/gtnhwebterminal/art/**", "assets/gtnhwebterminal/i18n/**", "assets/gtnhwebterminal/web/*.png")
}
