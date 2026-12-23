plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    // Not an Android module; without it the lint run of :app passes it by.
    alias(libs.plugins.android.lint)
}

kotlin {
    compilerOptions {
        // JDK 21 adds members such as List.removeFirst() that Android 9 lacks.
        // Compiled against 17, the name means Kotlin's own function.
        freeCompilerArgs.add("-Xjdk-release=17")
    }
}

// Models, rules and formats. No Android import: this module stays exchangeable
// and its tests need no Android runtime. The Compose runtime is here for
// mutableStateOf only, the counterpart of @Observable, and okio for
// ByteString, bytes that compare by content as Data does.
dependencies {
    api(platform(libs.compose.bom))
    api(libs.compose.runtime)
    api(libs.coroutines.core)
    api(libs.serialization.json)
    api(libs.okio)

    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}
