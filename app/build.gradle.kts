// Indexers, the app: the Android kit as a library, this servable, and Rackett (engine/README.md).

plugins {
    id("io.github.servablekit.app")
}

android {
    namespace = "indexers.app"

    defaultConfig {
        applicationId = "com.c4entertainment.indexers"
        versionCode = 7
        versionName = "0.2.4"
    }
}

servableApp {
    purpose("Answers searches from the owner's own programs for as long as it is switched on.")
    signedWith("indexers.release")
}

dependencies {
    implementation("io.github.servablekit:servable-android:0.1.8")
    implementation(project(":indexers-servable"))
}
