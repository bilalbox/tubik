import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
    id("quality-kit.kmp")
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

kotlin {
    jvm { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

    sourceSets {
        jvmMain.dependencies {
            api(project(":shared-ui"))
            api(project(":core-data"))
            api(project(":core-domain"))
            api(project(":core-downloads"))
            api(project(":core-model"))
            api(project(":core-player"))
            implementation(project(":core-youtube"))
            api(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.datetime)
            // lifecycleScope / Dispatchers.Main need a Swing MainDispatcherFactory on desktop.
            runtimeOnly(libs.kotlinx.coroutines.swing)
            implementation(compose.desktop.currentOs)
            implementation(libs.compose.multiplatform.foundation)
            implementation(libs.compose.multiplatform.material3)
            implementation(libs.compose.multiplatform.ui)
            implementation("org.jetbrains.compose.ui:ui-tooling-preview-desktop:1.12.2")
            api("org.jetbrains.skiko:skiko-awt:0.150.2")
            implementation(libs.lifecycle.common)
            implementation("androidx.lifecycle:lifecycle-runtime-desktop:2.11.1")
            api(libs.okhttp)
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
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.kotlinx.datetime)
            implementation(libs.mockwebserver)
            implementation(libs.okio)
        }
    }
}

// Host DSP libs from :app:buildHostTubikDspJni → Compose app resources (linux/macos only).
val hostDspLibDir = project(":app").layout.buildDirectory.dir("generated/host-tubik-dsp-jni/lib")
val desktopDspAppResources = layout.buildDirectory.dir("generated/dsp-app-resources")
val desktopDspOsDir: String =
    System.getProperty("os.name").lowercase().let { os ->
        when {
            os.contains("linux") -> "linux"
            os.contains("mac") -> "macos"
            else -> "unsupported" // Windows until plan 036: empty resources dir
        }
    }
val syncDesktopDspLibs =
    tasks.register<Copy>("syncDesktopDspLibs") {
        dependsOn(":app:buildHostTubikDspJni")
        into(desktopDspAppResources.map { it.dir(desktopDspOsDir) })
        if (desktopDspOsDir != "unsupported") {
            from(hostDspLibDir)
        }
    }

tasks.withType<Test>().configureEach {
    dependsOn(syncDesktopDspLibs)
    dependsOn(":app:buildHostTubikDspJni")
    systemProperty(
        "tubik.dsp.nativeDir",
        hostDspLibDir.map { it.asFile.absolutePath }.get(),
    )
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

        buildTypes.release.proguard {
            configurationFiles.from(project.file("proguard-rules.pro"))
            // Open source, and stack traces from users should stay readable.
            obfuscate.set(false)
        }

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Deb, TargetFormat.Dmg)
            packageName = "Tubik"
            // From suggestRuntimeModules, plus EC ciphers for TLS on JDK 21.
            modules(
                "java.instrument",
                "java.net.http",
                "jdk.dynalink",
                "jdk.unsupported",
                "jdk.crypto.ec",
            )
            packageVersion = "0.1.0"
            description = "A YouTube client for children: subscribed channels only, music removed"
            vendor = "Tubik"
            // Host DSP libs (synced by syncDesktopDspLibs into linux/ or macos/).
            appResourcesRootDir.set(desktopDspAppResources)
        }
    }
}

tasks
    .matching { it.name.startsWith("prepare") && it.name.contains("AppResources") }
    .configureEach {
        dependsOn(syncDesktopDspLibs)
    }

tasks
    .matching { it.name.contains("createDistributable") || it.name.contains("run") }
    .configureEach {
        dependsOn(syncDesktopDspLibs)
    }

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
                "androidx.compose.runtime:runtime-desktop",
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
    }
}
