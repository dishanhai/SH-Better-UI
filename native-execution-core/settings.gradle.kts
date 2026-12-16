pluginManagement {
    repositories { gradlePluginPortal(); mavenCentral() }
}

dependencyResolutionManagement { repositories { mavenCentral() } }

rootProject.name = "native-execution-core"
include("java-api", "kotlin-api", "examples")
project(":java-api").projectDir = file("jvm/java-api")
project(":kotlin-api").projectDir = file("jvm/kotlin-api")
