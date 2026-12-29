plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    id("io.github.servablekit.app") apply false
}

subprojects { group = "indexers" }
