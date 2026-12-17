pluginManagement {
    repositories {
        // Google's read-only mirror of Maven Central. GitHub's runner egress IPs are
        // rate-limited by repo.maven.apache.org itself (persistent HTTP 429), which
        // otherwise fails the whole build before compilation even starts.
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        google()
        mavenCentral()
    }
}

rootProject.name = "SkyDivePhone"
include(":app")
