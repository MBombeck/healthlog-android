plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "dev.healthlog.android"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = providers.gradleProperty("healthlog.applicationId").get()
        minSdk = 28
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug {
            applicationIdSuffix = ".debug"
        }
        // The release without what Google Play does not allow, see src/play.
        create("play") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    lint {
        // One run covers every module.
        checkDependencies = true
        // The debug run has seen the same code already.
        checkReleaseBuilds = false
        // Tests are compiled with every warning as an error; lint looks at what ships.
        ignoreTestSources = true
        abortOnError = true
        warningsAsErrors = true
        // Dependabot reports new versions.
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
        // Subviews keep the lower case names they have in Swift.
        disable += "ComposableNaming"
        // The first parameter of a Swift initialiser stays the first here, also when it has a default.
        disable += "ModifierParameter"
        // The texts are those of the iOS catalogue, letter by letter.
        disable += setOf("Typos", "TypographyDashes", "TypographyEllipsis", "TypographyFractions", "TypographyQuotes", "TypographyOther")
        // `edit { }` does not say whether the commit worked, and the Keychain has to know.
        disable += "UseKtx"
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    packaging {
        resources.excludes += setOf("META-INF/AL2.0", "META-INF/LGPL2.1", "META-INF/*.kotlin_module")
    }

    // Reproducible APKs: no build-time metadata in the archive.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":data"))
    implementation(project(":designsystem"))
    implementation(project(":platform"))
    implementation(project(":feature:medications"))
    implementation(project(":feature:charts"))
    implementation(project(":feature:signin"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:healthrecord"))
    implementation(project(":feature:wellbeing"))
    implementation(project(":feature:home"))
    implementation(project(":feature:movement"))
    implementation(project(":feature:coach"))
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)

    testImplementation(project(":testing"))
    testImplementation(libs.okhttp.mockwebserver)

    // Against a real server, see .github/workflows/server.yml.
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
