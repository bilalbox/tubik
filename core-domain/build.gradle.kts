import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    id("quality-kit.kmp")
}

kotlin {
    android {
        namespace = "com.github.libretube.core.domain"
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
            implementation(libs.newpipeextractor)
            implementation(libs.okhttp)
            implementation(libs.room.runtime)
        }

        jvmTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.junit)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.kotlinx.datetime)
            implementation(libs.newpipeextractor)
        }
    }
}

// Workaround for DAGP 3.20.0 KMP + AGP 9.5.3 false positive on non-suffixed commonMain deps
// that are already explicitly declared in commonMain.dependencies above.
extensions.configure<com.autonomousapps.DependencyAnalysisSubExtension>("dependencyAnalysis") {
    issues {
        onUsedTransitiveDependencies {
            exclude(
                ":core-data",
                ":core-model",
                ":core-youtube",
                "com.github.TeamNewPipe:NewPipeExtractor",
            )
        }
    }
}
