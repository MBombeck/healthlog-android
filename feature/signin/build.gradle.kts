plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "dev.healthlog.android.feature.signin"
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(project(":data"))
    implementation(project(":designsystem"))
    // Fields of the profile look and answer the same in the setup and in the settings.
    implementation(project(":feature:settings"))
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.activity.compose)
    // The QR code of a server's address, read on the device.
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    implementation(libs.zxing.core)

    testImplementation(project(":testing"))
}
