plugins {
    kotlin("jvm")
    `java-library`
    `maven-publish`
}

val generated = rootProject.layout.buildDirectory.dir("generated/bindings/kotlin")
val nativeResources = rootProject.layout.buildDirectory.dir("native-resources")
kotlin {
    compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    sourceSets.main { kotlin.srcDir(generated) }
}
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
    withSourcesJar()
}
tasks.named("compileKotlin") { dependsOn(":generateBindings") }
tasks.named("sourcesJar") { dependsOn(":generateBindings") }

dependencies {
    api(project(":java-api"))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    testImplementation(kotlin("test-junit5"))
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.13.4")
}

tasks.test {
    useJUnitPlatform()
    dependsOn(":stageNative")
    classpath += files(nativeResources)
    jvmArgs("-Xcheck:jni")
}

publishing {
    publications { create<MavenPublication>("rnecKotlin") { from(components["java"]) } }
    repositories {
        providers.gradleProperty("rnecMavenUrl").orNull?.let { repository ->
            maven {
                name = "rnec"
                url = uri(repository)
                credentials {
                    username = providers.environmentVariable("GITHUB_ACTOR").orNull
                    password = providers.environmentVariable("GITHUB_TOKEN").orNull
                }
            }
        }
    }
}
