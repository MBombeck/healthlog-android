plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "dev.healthlog.android.designsystem"
    buildFeatures {
        compose = true
    }
}

// Every building block, drawn on Compose Foundation. No Material here and none
// in the screens (port/forbidden.py).
dependencies {
    api(project(":core"))
    api(libs.compose.foundation)
    api(libs.compose.animation)
    api(libs.compose.ui)
    implementation(libs.haze)
    implementation(libs.haze.blur)
    implementation(libs.haze.glass)
    api(libs.navigation3.ui)
    api(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.core)
    implementation(libs.activity.compose)
    implementation(libs.zxing.core)

    testImplementation(project(":testing"))
}
