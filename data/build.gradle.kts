plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

android {
    namespace = "dev.healthlog.android.data"
}

// Network, cache, outbox, repositories and stores.
dependencies {
    api(project(":core"))
    implementation(libs.coroutines.android)
    api(libs.okhttp)
    // The contract of the dialog of Health Connect, see HealthSync.
    api(libs.activity)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    testImplementation(project(":testing"))
    testImplementation(libs.okhttp.mockwebserver)
}
