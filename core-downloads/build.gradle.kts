import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    id("quality-kit.kmp")
}

kotlin {
    android {
        namespace = "com.github.libretube.core.downloads"
        compileSdk { version = release(37) { minorApiLevel = 1 } }
        minSdk = 26

        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }

    jvm { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

    sourceSets {
        commonMain.dependencies {
            api(project(":core-model"))
            api(project(":core-data"))
            api(project(":core-youtube"))
            api(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.datetime)
            api(libs.okhttp)
            api(libs.okio)
        }

        jvmTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.junit)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.okhttp)
            implementation(libs.google.protobuf.javalite)
        }
    }
}

// Workaround for DAGP 3.20.0 KMP + AGP 9.5.3 false positive on non-suffixed commonMain deps
// that are already explicitly declared (or arrive via :core-youtube api) above.
extensions.configure<com.autonomousapps.DependencyAnalysisSubExtension>("dependencyAnalysis") {
    issues {
        onUsedTransitiveDependencies {
            exclude(
                ":core-model",
                ":core-data",
                ":core-youtube",
                ":core-youtube-proto",
                "com.github.TeamNewPipe:NewPipeExtractor",
            )
        }
    }
}
