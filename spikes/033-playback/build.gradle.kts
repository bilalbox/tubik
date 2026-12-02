plugins {
    kotlin("jvm") version "2.4.21"
    id("org.jetbrains.compose") version "1.12.2"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21"
}

// -Pplatform=windows-x86_64 builds a fat jar for Windows from Linux.
val platform: String =
    (findProperty("platform") as String?)
        ?: run {
            val os = System.getProperty("os.name").lowercase()
            val arch = System.getProperty("os.arch").lowercase()
            val a = if (arch.contains("aarch64") || arch.contains("arm64")) "arm64" else "x86_64"
            when {
                os.contains("win") -> "windows-$a"
                os.contains("mac") -> "macosx-$a"
                else -> "linux-$a"
            }
        }
val skikoOs =
    when {
        platform.startsWith("windows") -> "windows-x64"
        platform.startsWith("macosx-arm64") -> "macos-arm64"
        platform.startsWith("macosx") -> "macos-x64"
        else -> "linux-x64"
    }

kotlin { jvmToolchain(21) }

dependencies {
    implementation("org.bytedeco:javacv:1.5.14") { isTransitive = false }
    implementation("org.bytedeco:javacpp:1.5.14")
    implementation("org.bytedeco:javacpp:1.5.14:$platform")
    implementation("org.bytedeco:ffmpeg:8.1.2-1.5.14")
    implementation("org.bytedeco:ffmpeg:8.1.2-1.5.14:$platform")
    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.27.1")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("org.jetbrains.compose.desktop:desktop-jvm-$skikoOs:1.12.2")
    implementation("org.jetbrains.compose.material3:material3:1.9.0")
    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
}

val dspDir = rootDir.resolve("../../app/build/generated/host-tubik-dsp-jni/lib").canonicalPath
val modelDir = rootDir.resolve("../../app/src/main/assets").canonicalPath

tasks.test {
    systemProperty("tubik.dsp.nativeDir", dspDir)
    systemProperty("tubik.models", modelDir)
    testLogging { showStandardStreams = true }
}

fun JavaExec.spikeDefaults() {
    classpath = sourceSets.main.get().runtimeClasspath
    systemProperty("tubik.dsp.nativeDir", dspDir)
    systemProperty("tubik.models", modelDir)
    jvmArgs("-Xmx2g")
}

tasks.register<JavaExec>("httpdebug") {
    mainClass.set("spike.HttpDebugKt")
    spikeDefaults()
    args((findProperty("benchArgs") as String? ?: "").split(" ").filter { it.isNotBlank() })
}

tasks.register<JavaExec>("bench") {
    mainClass.set("spike.BenchKt")
    spikeDefaults()
    args((findProperty("benchArgs") as String? ?: "").split(" ").filter { it.isNotBlank() })
}

tasks.register<JavaExec>("player") {
    mainClass.set("spike.PlayerWindowKt")
    spikeDefaults()
    args((findProperty("playerArgs") as String? ?: "").split(" ").filter { it.isNotBlank() })
}

tasks.register<Jar>("fatJar") {
    archiveFileName.set("tubik-playback-spike-$platform.jar")
    manifest { attributes["Main-Class"] = "spike.PlayerWindowKt" }
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from(sourceSets.main.get().output)
    dependsOn(configurations.runtimeClasspath)
    from(
        {
            configurations.runtimeClasspath.get().map { if (it.isDirectory) it else zipTree(it) }
        },
    ) {
        exclude(
            "META-INF/*.SF",
            "META-INF/*.DSA",
            "META-INF/*.RSA",
            "META-INF/versions/**/module-info.class",
        )
    }
    // The models travel inside the jar for the Windows hand test.
    from(modelDir) { into("models") }
}
