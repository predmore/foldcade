pluginManagement {
    includeBuild("build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "foldcade"
include(
    ":api",
    ":language",
    ":app",
    ":baselineprofile",
    ":host",
    ":plugins:aps3e",
    ":plugins:xendroid",
    ":plugins:hokkaido",
    ":plugins:fractal",
    ":plugins:swap2-native",
    ":plugins:gba-ds",
    ":plugins:armsx2",
    ":plugins:azahar",
    ":plugins:droiddeck",
    ":plugins:duckstation",
    ":plugins:dolphin",
    ":plugins:ppsspp",
    ":plugins:explus",
    ":plugins:eden",
    ":plugins:emulators",
    ":plugins:gamenative",
    ":plugins:local-folder",
    ":plugins:melonds",
    ":plugins:retroarch",
    ":plugins:recomp",
    ":plugins:moonlight",
    ":plugins:sample",
    ":plugins:romm",
    ":samples:out-of-tree",
    ":romm",
    ":net",
    ":gamestream",
    ":artwork",
)

// :api, :host, :net, :artwork, :romm, :gamestream, and every :plugins:* module apply foldcade.jvm-api33.
// New plugin modules inherit the API 33 Animal Sniffer check the same way.
gradle.lifecycle.afterProject {
    val appJvmModule = path == ":api" || path == ":host" || path == ":net" || path == ":artwork" || path == ":romm" || path == ":gamestream" || path.startsWith(":plugins:")
    if (appJvmModule && !pluginManager.hasPlugin("foldcade.jvm-api33")) {
        error("$path must apply id(\"foldcade.jvm-api33\")")
    }
}
