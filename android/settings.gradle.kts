pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "pakka"
include(":core")
include(":ir-codec")
project(":ir-codec").projectDir = file("third_party/ir-codec")
include(":app")
