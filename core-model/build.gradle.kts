import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    alias(libs.plugins.kotlin.serialization)
    id("quality-kit.kmp")
}

kotlin {
    android {
        namespace = "com.github.libretube.core.model"
        compileSdk { version = release(37) { minorApiLevel = 1 } }
        minSdk = 26

        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }

    jvm { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

    sourceSets {
        commonMain.dependencies {
            api(libs.androidx.collection)
            api(libs.kotlinx.datetime)
            api(libs.kotlinx.serialization.core)
            api(libs.kotlinx.serialization)
        }

        jvmTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.junit)
        }
    }
}
