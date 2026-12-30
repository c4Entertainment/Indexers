// Indexers on a computer (a Mac, Linux): the program `indexers`, on ServableKit. package.sh makes what is installed of it.

plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

version = "0.2.2"

kotlin { jvmToolchain(libs.versions.jvmTarget.get().toInt()) }

application {
    applicationName = "indexers"
    mainClass.set("indexers.computer.MainKt")
}

dependencies {
    implementation("io.github.servablekit:servable-jvm:0.1.7")
    implementation(project(":indexers-servable"))
    runtimeOnly(libs.slf4j.nop)
}

// The version, for the manager.
tasks.jar { manifest { attributes("Implementation-Version" to project.version) } }
