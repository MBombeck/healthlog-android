plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "dev.healthlog.android.platform"
}

// What only Android can do: Keystore, browser sign-in, background work, Health
// Connect, widgets. Implements interfaces that :core and :data declare.
dependencies {
    api(project(":data"))
    implementation(project(":core-sync"))
    implementation(libs.coroutines.android)
    implementation(libs.browser)
    implementation(libs.work.runtime)
    implementation(libs.health.connect)
    implementation(libs.glance.appwidget)

    testImplementation(project(":testing"))
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.work.testing)
}
