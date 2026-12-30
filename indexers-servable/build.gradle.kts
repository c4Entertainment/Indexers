plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin { jvmToolchain(libs.versions.jvmTarget.get().toInt()) }

dependencies {
    api("io.github.servablekit:servable:0.1.8")
    implementation(libs.ktor.server.html.builder)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.ktor.server.test.host)
}

// Your own sites, in a build of your own: a folder with `kotlin` (an indexers.PopularSites, which is an ExtraSites) and
// `resources` (indexers/first.txt, the ids the list begins with). None are in this project.
providers.gradleProperty("indexers.popular").orNull?.let { folder ->
    sourceSets.main { resources.srcDir("$folder/resources") }
    kotlin.sourceSets.main { kotlin.srcDir("$folder/kotlin") }
}

tasks.test { useJUnitPlatform() }
