import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "dev.healthlog.sync"
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

// Taken over from the separate sync app, see README.md. It is not held to what the rest of this repository asks of its own code.
tasks.withType<KotlinJvmCompile>().configureEach {
    compilerOptions {
        allWarningsAsErrors.set(false)
        // Mindfulness sessions are still marked experimental in connect-client 1.1.0.
        optIn.add("androidx.health.connect.client.feature.ExperimentalMindfulnessSessionApi")
    }
}

// Reads Health Connect and sends it to the server. Knows nothing of the app around it, see SyncEnvironment.
dependencies {
    api(libs.okhttp)
    api(libs.health.connect)
    implementation(libs.work.runtime)
    implementation(libs.datastore.preferences)
    implementation(libs.serialization.json)
    implementation(libs.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.work.testing)
}
