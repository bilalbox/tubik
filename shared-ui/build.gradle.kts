import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
    id("quality-kit.kmp")
}

kotlin {
    android {
        namespace = "com.github.libretube.shared.ui"
        compileSdk { version = release(37) { minorApiLevel = 1 } }
        minSdk = 26

        androidResources { enable = true }
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }

    jvm { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

    sourceSets {
        commonMain.dependencies {
            api(project(":core-data"))
            api(project(":core-domain"))
            api(project(":core-model"))
            api(project(":core-youtube"))
            api(libs.compose.multiplatform.runtime)
            implementation(libs.compose.multiplatform.runtime.annotation)
            api(libs.coil.core)
            implementation(libs.coil.compose.core)
            api(libs.kotlinx.coroutines.core)
            api(libs.lifecycle.common)
            api(libs.lifecycle.runtime)
            implementation(libs.compose.multiplatform.foundation)
            implementation(libs.compose.multiplatform.material3)
            api(libs.compose.multiplatform.resources)
            implementation(libs.compose.multiplatform.ui)
            implementation(libs.compose.multiplatform.ui.tooling.preview)
        }

        jvmTest.dependencies {
            implementation(compose.desktop.currentOs)
            implementation(libs.compose.multiplatform.ui.test.junit4)
            implementation(libs.junit)
            implementation(libs.kotlinx.datetime)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

dependencies {
    constraints {
        add("jvmTestRuntimeOnly", libs.guava) {
            because("ui-test-junit4 pulls guava 28.1 through truth, which has known CVEs")
        }
    }
}

compose.resources { packageOfResClass = "com.github.libretube.shared.ui.resources" }

// Compose Multiplatform artifacts redirect to androidx.compose on Android and to -desktop on JVM.
// DAGP 3.20.0 compares the resolved coordinates with the declared ones, so it reports every
// declared artifact as unused and every redirect as undeclared.
extensions.configure<com.autonomousapps.DependencyAnalysisSubExtension>("dependencyAnalysis") {
    issues {
        onUnusedDependencies {
            exclude(
                "org.jetbrains.compose.ui:ui-test-junit4",
                "org.jetbrains.compose.foundation:foundation",
                "org.jetbrains.compose.material3:material3",
                "org.jetbrains.compose.runtime:runtime",
                "org.jetbrains.compose.ui:ui-tooling-preview",
                "org.jetbrains.compose.ui:ui",
                // Added by the Compose plugin for hot reload.
                "org.jetbrains.compose.desktop:desktop-jvm-linux-x64",
                "org.jetbrains.compose.hot-reload:hot-reload-runtime-api",
            )
        }
        onUsedTransitiveDependencies {
            exclude(
                "androidx.compose.runtime:runtime-saveable",
                "androidx.compose.runtime:runtime-saveable-desktop",
                "org.jetbrains.compose.ui:ui-test-desktop",
                "org.jetbrains.compose.ui:ui-test-junit4-desktop",
                // lifecycle-runtime resolves to -desktop on JVM; commonMain declares
                // lifecycle-runtime.
                "androidx.lifecycle:lifecycle-runtime-desktop",
                // Declared above; same false positive as in :core-domain.
                ":core-data",
                ":core-domain",
                ":core-model",
                ":core-youtube",
                "androidx.compose.foundation:foundation-layout",
                "androidx.compose.foundation:foundation",
                "androidx.compose.material3:material3",
                "androidx.compose.runtime:runtime-desktop",
                "androidx.compose.runtime:runtime",
                "androidx.compose.animation:animation-core",
                "androidx.compose.animation:animation",
                "androidx.compose.ui:ui-geometry",
                "androidx.compose.ui:ui-graphics",
                "androidx.compose.ui:ui-text",
                "androidx.compose.ui:ui-tooling-preview",
                "androidx.compose.ui:ui-unit",
                "androidx.compose.ui:ui",
                // DAGP 3.21+ also reports the pre-redirect JetBrains coordinates.
                "org.jetbrains.compose.animation:animation",
                "org.jetbrains.compose.animation:animation-core",
                "org.jetbrains.compose.foundation:foundation-layout",
                "org.jetbrains.compose.ui:ui-geometry",
                "org.jetbrains.compose.ui:ui-graphics",
                "org.jetbrains.compose.ui:ui-text",
                "org.jetbrains.compose.ui:ui-unit",
                "org.jetbrains.compose.ui:ui-test",
                "org.jetbrains.compose.components:components-resources-desktop",
                "org.jetbrains.compose.foundation:foundation-desktop",
                "org.jetbrains.compose.foundation:foundation-layout-desktop",
                "org.jetbrains.compose.material3:material3-desktop",
                "org.jetbrains.compose.animation:animation-core-desktop",
                "org.jetbrains.compose.animation:animation-desktop",
                "org.jetbrains.compose.ui:ui-desktop",
                "org.jetbrains.compose.ui:ui-geometry-desktop",
                "org.jetbrains.compose.ui:ui-graphics-desktop",
                "org.jetbrains.compose.ui:ui-text-desktop",
                "org.jetbrains.compose.ui:ui-tooling-preview-desktop",
                "org.jetbrains.compose.ui:ui-unit-desktop",
            )
        }
        // CMP redirects make api-vs-implementation advice a false positive.
        onIncorrectConfiguration {
            exclude(
                "org.jetbrains.compose.foundation:foundation",
                "org.jetbrains.compose.material3:material3",
                "org.jetbrains.compose.ui:ui",
            )
        }
    }
}
