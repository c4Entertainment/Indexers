// Indexers: one Torznab feed over the search sites its owner adds, an app on ServableKit (servablekit.github.io/docs).
// The kit is its published one, or its source where that is beside this project.

pluginManagement {
    if (file("../../servablekit/gradle-plugin").isDirectory) includeBuild("../../servablekit/gradle-plugin")
    plugins { id("io.github.servablekit.app") version "0.1.0" }
    repositories {
        maven("https://servablekit.github.io/docs/maven") { content { includeGroupAndSubgroups("io.github.servablekit") } }
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        maven("https://servablekit.github.io/docs/maven") { content { includeGroupAndSubgroups("io.github.servablekit") } }
        google()
        mavenCentral()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "indexers"

include(":indexers-servable")

// Run by itself, this build has the app too.
if (gradle.parent == null) {
    include(":app")
    if (file("../../servablekit").isDirectory) {
        includeBuild("../../servablekit") {
            dependencySubstitution {
                substitute(module("io.github.servablekit:servable")).using(project(":servable"))
                substitute(module("io.github.servablekit:servable-android")).using(project(":servable-android"))
            }
        }
    }
}
