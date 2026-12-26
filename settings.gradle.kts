pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "healthlog-android"

include(":core")
include(":core-sync")
include(":data")
include(":designsystem")
include(":platform")
include(":feature:medications")
include(":feature:charts")
include(":feature:signin")
include(":feature:settings")
include(":feature:healthrecord")
include(":feature:wellbeing")
include(":feature:home")
include(":feature:movement")
include(":feature:coach")
include(":app")
include(":testing")
