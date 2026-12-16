plugins {
    `java-library`
    `maven-publish`
}

val bindings = rootProject.layout.buildDirectory.dir("generated/bindings/java")
val nativeResources = rootProject.layout.buildDirectory.dir("native-resources")
val hostPlatform = rootProject.extra["hostPlatform"] as String
val platformBundle = providers.gradleProperty("nativeBundleDirectory")

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
    withSourcesJar()
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 17
    options.encoding = "UTF-8"
}
sourceSets.main { java.srcDir(bindings) }
tasks.named("compileJava") { dependsOn(":generateBindings") }
tasks.named("sourcesJar") { dependsOn(":generateBindings") }

val jmh by sourceSets.creating {
    java.srcDir(rootProject.file("benchmarks/jvm"))
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
}

dependencies {
    testImplementation("org.junit.jupiter:junit-jupiter:5.13.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    add(jmh.implementationConfigurationName, "org.openjdk.jmh:jmh-core:1.37")
    add(jmh.annotationProcessorConfigurationName, "org.openjdk.jmh:jmh-generator-annprocess:1.37")
}

tasks.test {
    useJUnitPlatform()
    dependsOn(":stageNative")
    classpath += files(nativeResources)
    systemProperty("rnec.testResources", nativeResources.get().asFile.absolutePath)
    jvmArgs("-Xcheck:jni")
}

tasks.register<JavaExec>("jmh") {
    dependsOn(jmh.classesTaskName, ":stageNative")
    classpath = jmh.runtimeClasspath + files(nativeResources)
    mainClass = "org.openjdk.jmh.Main"
}

val platforms = if (platformBundle.isPresent) listOf(
    "windows-x86_64", "windows-aarch64", "linux-x86_64", "linux-aarch64", "macos-x86_64", "macos-aarch64",
) else listOf(hostPlatform)

val nativeJars = platforms.map { platform ->
    tasks.register<Jar>("nativeJar-" + platform) {
        archiveBaseName = "java-api"
        archiveClassifier = platform
        if (platformBundle.isPresent) {
            val resources = rootProject.file(platformBundle.get()).resolve(platform)
            from(resources)
            doFirst {
                require(resources.resolve("META-INF/rnec/$platform").listFiles()?.size == 2) {
                    "Missing native library and checksum for $platform in $resources"
                }
            }
        } else {
            dependsOn(":stageNative")
            from(nativeResources)
        }
    }
}

tasks.assemble { dependsOn(nativeJars) }

publishing {
    publications {
        create<MavenPublication>("rnecJava") {
            from(components["java"])
            nativeJars.forEach { artifact(it) }
        }
    }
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
