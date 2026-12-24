pluginManagement { repositories { mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { mavenCentral() } }
rootProject.name = "keevo-server"
include(":core")
project(":core").projectDir = file("../android/core")
