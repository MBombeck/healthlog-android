plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

// Models, rules and formats. No Android import: this module stays exchangeable
// and its tests need no Android runtime. The Compose runtime is here for
// mutableStateOf only, the counterpart of @Observable.
dependencies {
    api(platform(libs.compose.bom))
    api(libs.compose.runtime)
    api(libs.coroutines.core)
    api(libs.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}
