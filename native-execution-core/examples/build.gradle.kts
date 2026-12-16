plugins { application }

evaluationDependsOn(":java-api")
val hostPlatform = rootProject.extra["hostPlatform"] as String
val nativeJar = project(":java-api").tasks.named("nativeJar-$hostPlatform")
dependencies {
    implementation(project(":java-api"))
    runtimeOnly(files(nativeJar))
}
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

application { mainClass = "com.dishanhai.rnec.examples.SnapshotExample" }
tasks.named<JavaExec>("run") {
    jvmArgs("-Xcheck:jni")
}
tasks.check { dependsOn(tasks.named("run")) }
