import com.android.build.api.dsl.LibraryExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.lint) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}

// Settings every module shares. A module's own file holds its namespace and
// its dependencies, nothing else.
subprojects {
    tasks.withType<KotlinJvmCompile>().configureEach {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
            allWarningsAsErrors.set(true)
        }
    }

    tasks.withType<Test>().configureEach {
        // One Android runtime per fork; two forks fit the CI machine.
        maxParallelForks = 2
        maxHeapSize = "3g"
        systemProperty("robolectric.pixelCopyRenderMode", "hardware")
        systemProperty("roborazzi.test.record", "true")
        // Which of the four variants a capture is drawn in, all if nobody says; and whether every screen is also touched.
        systemProperty("healthlog.variants", providers.gradleProperty("healthlog.variants").getOrElse(""))
        systemProperty("healthlog.probes", providers.gradleProperty("healthlog.probes").getOrElse("false"))
        // Expected values the Swift code computed, see port/vectors.
        val vectors = rootDir.resolve("port/vectors/values")
        inputs.dir(vectors).withPathSensitivity(PathSensitivity.RELATIVE)
        systemProperty("healthlog.vectors", vectors.path)
        // The same for the calculation cores, see tools/vectors.
        val cores = rootDir.resolve("tools/vectors/values")
        inputs.dir(cores).withPathSensitivity(PathSensitivity.RELATIVE)
        systemProperty("healthlog.vectors.cores", cores.path)
        // The world of the iOS UI tests, see tools/requests.
        val hermetic = rootDir.resolve("testing/hermetic")
        inputs.dir(hermetic).withPathSensitivity(PathSensitivity.RELATIVE)
        systemProperty("healthlog.hermetic", hermetic.path)
        // Declared, so a result from the build cache brings its captures along.
        outputs.dir(project.layout.buildDirectory.dir("outputs/captures")).withPropertyName("captures")
        testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    }

    plugins.withId("com.android.library") {
        extensions.configure<LibraryExtension> {
            // Compose 1.13 needs the 37.1 platform; the app still targets 36.
            compileSdk {
                version = release(37) {
                    minorApiLevel = 1
                }
            }
            defaultConfig {
                minSdk = 28
            }
            compileOptions {
                sourceCompatibility = JavaVersion.VERSION_17
                targetCompatibility = JavaVersion.VERSION_17
            }
            testOptions {
                unitTests.isIncludeAndroidResources = true
            }
        }
    }

    plugins.withId("org.jetbrains.kotlin.jvm") {
        extensions.configure<JavaPluginExtension> {
            sourceCompatibility = JavaVersion.VERSION_17
            targetCompatibility = JavaVersion.VERSION_17
        }
    }
}
