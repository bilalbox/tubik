import java.io.File
import java.util.zip.ZipFile
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
    id("quality-kit.kmp")
}

// Single source: desktopApp/version.txt (About, update check, packageVersion, desktop-v* tags).
val desktopPackageVersion: String =
    layout.projectDirectory.file("version.txt").asFile.readText().trim().also { version ->
        require(version.isNotEmpty() && version.none { it.isWhitespace() }) {
            "desktopApp/version.txt must contain a single non-empty version token"
        }
    }

// bytedeco classifiers (linux-x86_64 / macosx-arm64 / windows-x86_64). Plan 036 widens CI.
val javacppPlatform: String =
    providers.gradleProperty("javacppPlatform").orNull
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

val desktopVersionDir = layout.buildDirectory.dir("generated/desktopVersion/kotlin")
val desktopPackageVersionValue = desktopPackageVersion
val generateDesktopVersion =
    tasks.register("generateDesktopVersion") {
        val version = desktopPackageVersionValue
        val outDir = desktopVersionDir
        inputs.property("version", version)
        outputs.dir(outDir)
        doLast {
            val dir = outDir.get().asFile.resolve("com/github/libretube/desktop")
            dir.mkdirs()
            dir.resolve("DesktopVersion.kt")
                .writeText(
                    """
                    package com.github.libretube.desktop

                    /** Generated from desktopApp/version.txt — do not edit. */
                    object DesktopVersion {
                        const val NAME = "$version"
                    }
                    """
                        .trimIndent() + "\n",
                )
        }
    }

kotlin {
    jvm { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

    sourceSets {
        jvmMain {
            kotlin.srcDir(files(desktopVersionDir).builtBy(generateDesktopVersion))
        }
        jvmMain.dependencies {
            api(project(":shared-ui"))
            api(project(":core-data"))
            api(project(":core-domain"))
            api(project(":core-downloads"))
            api(project(":core-model"))
            api(project(":core-player"))
            api(project(":core-youtube"))
            implementation(project(":core-youtube-proto"))
            api(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.datetime)
            // lifecycleScope / Dispatchers.Main need a Swing MainDispatcherFactory on desktop.
            runtimeOnly(libs.kotlinx.coroutines.swing)
            implementation(compose.desktop.currentOs)
            implementation(libs.compose.multiplatform.foundation)
            implementation(libs.compose.multiplatform.material3)
            implementation(libs.compose.multiplatform.ui)
            implementation(libs.compose.multiplatform.ui.skiko)
            implementation(libs.compose.multiplatform.animation)
            implementation(libs.compose.multiplatform.animation.core)
            implementation(libs.compose.multiplatform.ui.tooling.preview.desktop)
            api(libs.skiko.awt)
            implementation(libs.lifecycle.common)
            implementation(libs.lifecycle.runtime.desktop)
            api(libs.okhttp)
            implementation(libs.okio)
            implementation(libs.kotlinx.serialization)
            implementation(libs.coil.core)
            implementation(libs.coil.network.core)
            implementation(libs.coil.network.okhttp)
            implementation("org.bytedeco:javacv:${libs.versions.javacv.get()}") {
                isTransitive = false
            }
            // Platform classifier carries the natives; the plain javacpp jar is unused to DAGP.
            implementation("org.bytedeco:javacpp:${libs.versions.javacv.get()}:$javacppPlatform")
            implementation("org.bytedeco:ffmpeg:${libs.versions.ffmpegJavaCv.get()}")
            implementation(
                "org.bytedeco:ffmpeg:${libs.versions.ffmpegJavaCv.get()}:$javacppPlatform",
            )
        }

        jvmTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.junit)
            implementation(libs.compose.multiplatform.ui.test.junit4)
            implementation(libs.compose.multiplatform.ui.util)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.kotlinx.datetime)
            implementation(libs.mockwebserver)
            implementation(libs.okio)
            implementation(libs.newpipeextractor)
            implementation(libs.google.protobuf.javalite)
            implementation(project(":core-youtube-proto"))
        }
    }
}

// Host DSP + pre-extracted JavaCPP/FFmpeg natives → Compose appResourcesRootDir/<os>/.
val hostDspLibDir = project(":app").layout.buildDirectory.dir("generated/host-tubik-dsp-jni/lib")
val desktopAppResources = layout.buildDirectory.dir("generated/desktop-app-resources")
val desktopResourcesOsDir: String =
    System.getProperty("os.name").lowercase().let { os ->
        when {
            os.contains("linux") -> "linux"
            os.contains("mac") -> "macos"
            os.contains("win") -> "windows"
            else -> "unsupported"
        }
    }
val desktopResourcesOsDirValue = desktopResourcesOsDir
val syncDesktopDspLibs =
    tasks.register("syncDesktopDspLibs") {
        // Linux/macOS: require :app:buildHostTubikDspJni. Windows: copy when present; empty
        // resources keep Music Removal fail-closed until the Windows DSP job succeeds.
        // -Ptubik.desktop.hostDspOptional=true forces the Windows-style missing-dir path (CI
        // repro).
        val osDir = desktopResourcesOsDirValue
        val libDir = hostDspLibDir
        val hostDspOptional =
            osDir == "windows" ||
                providers.gradleProperty("tubik.desktop.hostDspOptional").orNull == "true"
        if (!hostDspOptional) {
            dependsOn(":app:buildHostTubikDspJni")
            // Dir is produced by buildHostTubikDspJni; declare it as a real input.
            inputs.dir(libDir)
        } else {
            // Windows DSP is best-effort (CI continue-on-error). Gradle 9 still validates
            // inputs.dir(...).optional(true) and fails when the directory is absent, so track
            // presence via a fingerprint property instead.
            inputs.property(
                "hostDspLibFingerprint",
                libDir.map { dir ->
                    val root = dir.asFile
                    if (!root.isDirectory) {
                        "missing"
                    } else {
                        root
                            .listFiles()
                            ?.sortedBy { it.name }
                            ?.joinToString("|") { "${it.name}:${it.length()}:${it.lastModified()}" }
                            .orEmpty()
                            .ifEmpty { "empty" }
                    }
                },
            )
        }
        val outDir = desktopAppResources.map { it.dir(osDir) }
        outputs.dir(outDir)
        doLast {
            val dest =
                outDir.get().asFile.apply {
                    // Keep javacpp-cache/ / models/ if already synced; only refresh DSP libs.
                    mkdirs()
                }
            val src = libDir.get().asFile
            if (!src.isDirectory) {
                if (hostDspOptional) {
                    println(
                        "Host DSP libs absent; packaging with empty $osDir/ DSP resources (fail-closed Music Removal)",
                    )
                }
                return@doLast
            }
            var copied = 0
            src.listFiles()
                ?.filter { file ->
                    val name = file.name
                    name.endsWith(".so") ||
                        name.endsWith(".dylib") ||
                        name.endsWith(".dll") ||
                        name == "libonnxruntime.so.1"
                }
                ?.forEach { file ->
                    file.copyTo(File(dest, file.name), overwrite = true)
                    copied++
                }
            if (hostDspOptional) {
                println("Synced $copied DSP lib(s) into ${dest.absolutePath}")
            }
        }
    }

val androidModelAssetsPath =
    rootProject.layout.projectDirectory.dir("app/src/main/assets").asFile.absolutePath
val syncDesktopModels =
    tasks.register("syncDesktopModels") {
        val osDir = desktopResourcesOsDirValue
        val modelsSrc = androidModelAssetsPath
        val modelsOut = desktopAppResources.map { it.dir("$osDir/models") }
        inputs.dir(modelsSrc)
        outputs.dir(modelsOut)
        doLast {
            val dest =
                modelsOut.get().asFile.apply {
                    deleteRecursively()
                    mkdirs()
                }
            File(modelsSrc)
                .listFiles()
                ?.filter { it.isFile && it.name.endsWith(".onnx") }
                ?.forEach { it.copyTo(File(dest, it.name), overwrite = true) }
        }
    }

val desktopJavacppNatives =
    configurations.create("desktopJavacppNatives") {
        isCanBeConsumed = false
        isCanBeResolved = true
        isTransitive = false
    }

dependencies {
    desktopJavacppNatives("org.bytedeco:javacpp:${libs.versions.javacv.get()}:$javacppPlatform")
    desktopJavacppNatives(
        "org.bytedeco:ffmpeg:${libs.versions.ffmpegJavaCv.get()}:$javacppPlatform",
    )
}

val javacppPlatformValue = javacppPlatform

val syncDesktopJavacppNatives =
    tasks.register("syncDesktopJavacppNatives") {
        val platform = javacppPlatformValue
        val osDir = desktopResourcesOsDirValue
        val outDir = desktopAppResources.map { it.dir("$osDir/javacpp-cache") }
        inputs.files(configurations.named("desktopJavacppNatives"))
        inputs.property("javacppPlatform", platform)
        outputs.dir(outDir)
        doLast {
            val dest =
                outDir.get().asFile.apply {
                    deleteRecursively()
                    mkdirs()
                }
            val jars = inputs.files.files.filter { it.isFile }
            if (jars.isEmpty()) {
                println("No JavaCPP/FFmpeg platform jars for $platform; skipping pre-extract")
                return@doLast
            }
            for (jar in jars) {
                ZipFile(jar).use { zip ->
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        if (entry.isDirectory) continue
                        val target = File(dest, entry.name)
                        target.parentFile.mkdirs()
                        zip.getInputStream(entry).use { input ->
                            target.outputStream().use { output -> input.copyTo(output) }
                        }
                    }
                }
            }
            println("Pre-extracted ${jars.size} JavaCPP/FFmpeg jars into ${dest.absolutePath}")
        }
    }

tasks.withType<Test>().configureEach {
    dependsOn(syncDesktopDspLibs, syncDesktopModels)
    if (desktopResourcesOsDir == "linux" || desktopResourcesOsDir == "macos") {
        dependsOn(":app:buildHostTubikDspJni")
        systemProperty(
            "tubik.dsp.nativeDir",
            hostDspLibDir.map { it.asFile.absolutePath }.get(),
        )
    } else if (desktopResourcesOsDir == "windows") {
        // Point at the host DSP output when present (after build_windows_tubik_dsp_jni.ps1).
        systemProperty(
            "tubik.dsp.nativeDir",
            hostDspLibDir.map { it.asFile.absolutePath }.get(),
        )
    }
    systemProperty("tubik.models", rootProject.file("app/src/main/assets").absolutePath)
}

dependencies {
    constraints {
        add("jvmTestRuntimeOnly", libs.guava) {
            because("ui-test-junit4 pulls guava 28.1 through truth, which has known CVEs")
        }
    }
}

compose.desktop {
    application {
        mainClass = "com.github.libretube.desktop.MainKt"
        jvmArgs +=
            listOf(
                "-Xshare:auto",
                "-XX:+UseStringDeduplication",
                "-Dsun.java2d.dpiaware=true",
            )

        buildTypes.release.proguard {
            configurationFiles.from(project.file("proguard-rules.pro"))
            // Open source, and stack traces from users should stay readable.
            obfuscate.set(false)
            // ProGuard's optimizer narrows return types into unverifiable bytecode (Okio's
            // Okio.buffer → VerifyError), which breaks every packaged OkHttp request.
            optimize.set(false)
        }

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Deb, TargetFormat.Dmg)
            packageName = "Tubik"
            // From suggestRuntimeModules, plus EC ciphers for TLS on JDK 21.
            // java.scripting: NewPipeExtractor runs YouTube player JS via Rhino
            // (javax.script). Missing it makes packaged search/feed fail as "Network error"
            // while :desktopApp:run (full JDK) still works.
            modules(
                "java.instrument",
                "java.net.http",
                "java.scripting",
                "jdk.dynalink",
                "jdk.unsupported",
                "jdk.crypto.ec",
            )
            packageVersion = desktopPackageVersion
            description = "A YouTube client for children: subscribed channels only, music removed"
            vendor = "Tubik"
            // Host DSP + pre-extracted JavaCPP/FFmpeg (synced into linux/ macos/ windows/).
            appResourcesRootDir.set(desktopAppResources)

            windows {
                iconFile.set(project.file("icons/tubik.ico"))
                menu = true
                menuGroup = "Tubik"
                shortcut = true
                dirChooser = true
                // Fixed for the product's lifetime: a new MSI upgrades the installed one in
                // place (one Apps entry, clean uninstall) instead of installing alongside it.
                upgradeUuid = "1f76c123-d61c-4675-b27d-6dd21b4dae65"
            }
            linux {
                iconFile.set(project.file("src/jvmMain/resources/tubik-icon.png"))
                shortcut = true
                menuGroup = "AudioVideo"
                appCategory = "AudioVideo"
            }
        }
    }
}

tasks
    .matching { it.name.startsWith("prepare") && it.name.contains("AppResources") }
    .configureEach {
        dependsOn(syncDesktopDspLibs, syncDesktopJavacppNatives, syncDesktopModels)
    }

tasks
    .matching { it.name.contains("createDistributable") || it.name.contains("run") }
    .configureEach {
        dependsOn(syncDesktopDspLibs, syncDesktopJavacppNatives, syncDesktopModels)
    }

// :run needs models + DSP dir as JVM system properties (Compose resources.dir is also set by
// the plugin for packaged/prepareAppResources paths).
tasks.withType<JavaExec>().configureEach {
    if (!name.contains("run", ignoreCase = true)) return@configureEach
    systemProperty("tubik.models", rootProject.file("app/src/main/assets").absolutePath)
    systemProperty("tubik.dsp.nativeDir", hostDspLibDir.get().asFile.absolutePath)
}

tasks.matching { it.name.startsWith("detekt") }.configureEach { dependsOn(generateDesktopVersion) }

// Compose Multiplatform artifacts resolve to their -desktop variants, so DAGP 3.20.0 reports each
// declared artifact as unused and each redirect as undeclared (as in :shared-ui). The OS runtime
// (desktop-jvm-<os>) carries Skiko's natives and is needed although no class references it.
extensions.configure<com.autonomousapps.DependencyAnalysisSubExtension>("dependencyAnalysis") {
    issues {
        onUnusedDependencies {
            exclude(
                "org.jetbrains.compose.desktop:desktop-jvm-linux-x64",
                "org.jetbrains.compose.hot-reload:hot-reload-runtime-api",
                "org.jetbrains.compose.foundation:foundation",
                "org.jetbrains.compose.material3:material3",
                "org.jetbrains.compose.ui:ui",
                "org.jetbrains.compose.ui:ui-test-junit4",
                // Platform-classifier natives; DAGP sees no Java class refs.
                "org.bytedeco:javacpp",
                "org.bytedeco:ffmpeg",
            )
        }
        onUsedTransitiveDependencies {
            exclude(
                "androidx.compose.runtime:runtime",
                "androidx.compose.runtime:runtime-desktop",
                // DAGP 3.21+ also reports the pre-redirect JetBrains coordinates.
                "org.jetbrains.compose.foundation:foundation-layout",
                "org.jetbrains.compose.ui:ui-graphics",
                "org.jetbrains.compose.ui:ui-text",
                "org.jetbrains.compose.ui:ui-unit",
                "org.jetbrains.compose.ui:ui-test",
                "org.jetbrains.compose.foundation:foundation-desktop",
                "org.jetbrains.compose.foundation:foundation-layout-desktop",
                "org.jetbrains.compose.material3:material3-desktop",
                "org.jetbrains.compose.ui:ui-desktop",
                "org.jetbrains.compose.ui:ui-graphics-desktop",
                "org.jetbrains.compose.ui:ui-text-desktop",
                "org.jetbrains.compose.ui:ui-unit-desktop",
                "org.jetbrains.compose.ui:ui-test-desktop",
                "org.jetbrains.compose.ui:ui-test-junit4-desktop",
                // Declared in jvmMain; DAGP asks to repeat them in jvmTest (same as :core-domain).
                ":core-data",
                ":core-domain",
                ":core-downloads",
                ":core-player",
                ":core-youtube",
                "org.jetbrains.kotlinx:kotlinx-coroutines-core",
            )
        }
        // CMP redirects make api-vs-implementation advice a false positive.
        onIncorrectConfiguration {
            exclude(
                "org.jetbrains.compose.material3:material3",
                "org.jetbrains.compose.ui:ui",
            )
        }
    }
}
