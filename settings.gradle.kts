pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Prefer the public mirror for ZXing to avoid Maven Central's HTTP 429 responses.
        maven("https://maven-central.storage-download.googleapis.com/maven2/") {
            content { includeGroup("com.google.zxing") }
        }
        mavenCentral()
    }
}
rootProject.name = "Phosphor"
include(":app")
if (providers.gradleProperty("performance").orNull == "true") include(":benchmark")
