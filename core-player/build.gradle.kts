import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    id("quality-kit.kmp")
}

kotlin {
    android {
        namespace = "com.github.libretube.core.player"
        compileSdk { version = release(37) { minorApiLevel = 1 } }
        minSdk = 26

        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }

    jvm { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

    sourceSets {
        commonMain.dependencies {
            api(project(":core-model"))
            implementation(project(":core-domain"))
            api(project(":core-youtube"))
            api(libs.kotlinx.coroutines.core)
        }

        jvmTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.junit)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.okhttp)
            implementation(libs.newpipeextractor)
        }
    }
}

// Host DSP libs for NativeMusicRemovalEngineTest (same task as :app unit tests).
val hostDspLibDir = project(":app").layout.buildDirectory.dir("generated/host-tubik-dsp-jni/lib")

tasks.withType<Test>().configureEach {
    dependsOn(":app:buildHostTubikDspJni")
    systemProperty(
        "tubik.dsp.nativeDir",
        hostDspLibDir.map { it.asFile.absolutePath }.get(),
    )
}

extensions.configure<com.autonomousapps.DependencyAnalysisSubExtension>("dependencyAnalysis") {
    issues {
        onUsedTransitiveDependencies {
            exclude(
                ":core-model",
                ":core-domain",
                ":core-youtube",
            )
        }
    }
}
