plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "dev.healthlog.android.feature.coach"
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(project(":data"))
    implementation(project(":designsystem"))
    // The sheet asks for the consent of the settings and opens their past conversations; the links for a doctor are managed there.
    implementation(project(":feature:settings"))
    // The offers of help stand in a conversation as they do in a questionnaire.
    implementation(project(":feature:wellbeing"))
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)

    testImplementation(project(":testing"))
}
