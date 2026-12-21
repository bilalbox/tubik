import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    alias(libs.plugins.kotlin.serialization)
    id("quality-kit.kmp")
}

kotlin {
    android {
        namespace = "com.github.libretube.core.youtube"
        compileSdk { version = release(37) { minorApiLevel = 1 } }
        minSdk = 26

        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }

    jvm { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

    sourceSets {
        commonMain.dependencies {
            api(project(":core-model"))
            api(project(":core-youtube-proto"))
            api(libs.newpipeextractor)
            api(libs.okhttp)
            api(libs.square.retrofit)
            api(libs.kotlinx.coroutines.core)
            api(libs.kotlinx.serialization)
            api(libs.kotlinx.serialization.core)
            api(libs.google.protobuf.javalite)
            implementation(libs.androidx.collection)
            implementation(libs.okio)
            implementation(libs.converter.kotlinx.serialization)
        }

        jvmTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.junit)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.mockwebserver)
        }
    }
}

// Workaround for DAGP 3.20.0 KMP + AGP 9.5.3 false positive on non-suffixed commonMain deps
// that are already explicitly declared in commonMain.dependencies above.
extensions.configure<com.autonomousapps.DependencyAnalysisSubExtension>("dependencyAnalysis") {
    issues {
        onUsedTransitiveDependencies {
            exclude(
                ":core-model",
                ":core-youtube-proto",
                "com.github.TeamNewPipe:NewPipeExtractor",
                "com.google.protobuf:protobuf-javalite",
                "com.squareup.retrofit2:converter-kotlinx-serialization",
                "com.squareup.retrofit2:retrofit",
            )
        }
    }
}
