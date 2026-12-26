plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "dev.healthlog.android.feature.charts"
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(project(":data"))
    implementation(project(":designsystem"))
    // The rows of "related" are the same everywhere.
    implementation(project(":feature:medications"))
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.navigation3.runtime)

    testImplementation(project(":testing"))
}
