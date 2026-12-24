plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "dev.healthlog.android.testing"
    buildFeatures {
        compose = true
    }
}

// Test support for the other modules: captures with their accessibility tree,
// the account wipe and tolerant decoding checks. Its own tests also hold the
// worked examples of PORTING.md, so the rulebook compiles.
dependencies {
    api(project(":core"))
    api(project(":designsystem"))
    api(libs.junit)
    api(libs.androidx.test.core)
    api(libs.coroutines.test)
    api(libs.compose.ui.test.junit4)
    api(libs.robolectric)
    api(libs.roborazzi)
    // The world of the iOS UI tests answers below the client.
    api(libs.okhttp)
    implementation(libs.activity.compose)

    testImplementation(libs.navigation3.ui)
    testImplementation(libs.lifecycle.viewmodel.compose)
    testImplementation(libs.lifecycle.viewmodel.navigation3)
}
