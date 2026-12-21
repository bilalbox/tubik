import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    id("quality-kit.kmp")
}

kotlin {
    android {
        namespace = "com.github.libretube.core.data"
        compileSdk { version = release(37) { minorApiLevel = 1 } }
        minSdk = 26

        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }

    jvm { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

    sourceSets {
        commonMain.dependencies {
            api(project(":core-model"))
            api(libs.room.common)
            api(libs.room.runtime)
            api(libs.androidx.sqlite)
            api(libs.kotlinx.coroutines.core)
            api(libs.kotlinx.datetime)
            api(libs.kotlinx.serialization.core)
            implementation(libs.kotlinx.serialization)
        }

        androidMain.dependencies {
            implementation(libs.androidx.collection)
            implementation(libs.androidx.core)
        }

        jvmMain.dependencies {
            api(project(":core-model"))
            api(libs.androidx.sqlite.bundled)
            implementation(libs.androidx.collection)
        }

        jvmTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.junit)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("exportSchema", "true")
}

dependencies {
    add("kspAndroid", libs.room.compiler)
    add("kspJvm", libs.room.compiler)
}
