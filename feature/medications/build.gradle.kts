plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "dev.healthlog.android.feature.medications"
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(project(":data"))
    implementation(project(":designsystem"))
    implementation(libs.lifecycle.runtime.compose)

    testImplementation(project(":testing"))
    testImplementation(libs.activity.compose)
}
