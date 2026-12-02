import dev.detekt.gradle.Detekt
import dev.detekt.gradle.extensions.DetektExtension
import kotlinx.kover.gradle.plugin.dsl.KoverProjectExtension
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.gradle.api.tasks.testing.logging.TestLogEvent
import org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask

/**
 * Kotlin Multiplatform module plugin. Apply after `org.jetbrains.kotlin.multiplatform`.
 *
 * Wires detekt, Kover, dependency-analysis, dependency locking, allWarningsAsErrors, and the
 * `qualityFast` / `qualityFull` lifecycle tasks for KMP modules.
 */
class QualityKitKmpPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        var configured = false
        project.pluginManager.withPlugin("org.jetbrains.kotlin.multiplatform") {
            if (!configured) {
                configured = true
                project.configureKmpModule()
            }
        }
        project.afterEvaluate {
            if (!configured) {
                throw GradleException(
                    "quality-kit.kmp: ${project.path} must also apply " +
                        "org.jetbrains.kotlin.multiplatform",
                )
            }
        }
    }
}

private const val DEFAULT_MAX_TEST_FORKS = 4

private fun Project.flag(name: String, default: Boolean): Boolean =
    providers.gradleProperty(name).map { it.toBoolean() }.getOrElse(default)

private fun Project.configureKmpModule() {
    pluginManager.apply("dev.detekt")
    pluginManager.apply("org.jetbrains.kotlinx.kover")
    if (rootProject.pluginManager.hasPlugin("quality-kit.root")) {
        pluginManager.apply("com.autonomousapps.dependency-analysis")
    } else {
        logger.warn("quality-kit.kmp: apply quality-kit.root in the root build for buildHealth")
    }

    configureKmpDependencyLocking()
    configureKmpKotlinCompile()
    configureKmpDetekt()
    configureKmpKover()
    configureKmpTests()

    val fast =
        tasks.register(QualityKitTasks.FAST) {
            group = QualityKitTasks.GROUP
            description = "quality-kit fast gate (KMP): detekt + compile all targets"
            // with no Android-only sources, the Android pass checks the same code as the JVM one
            val hasAndroidSources =
                fileTree("src/androidMain").matching { include("**/*.kt") }.files.isNotEmpty()
            dependsOn(
                tasks.withType(Detekt::class.java).matching {
                    hasAndroidSources || it.name != "detektMainAndroid"
                },
            )
            dependsOn(tasks.withType(KotlinCompilationTask::class.java))
        }
    tasks.register(QualityKitTasks.FULL) {
        group = QualityKitTasks.GROUP
        description = "quality-kit full gate (KMP): fast + jvmTest + koverXmlReport"
        dependsOn(fast, "jvmTest", "koverXmlReport")
        dependsOn(tasks.matching { it.name == "lint" || it.name == "lintAndroidMain" })
    }
    tasks.matching { it.name == "koverXmlReport" }.configureEach { mustRunAfter("jvmTest") }
}

private fun Project.configureKmpDependencyLocking() {
    // Compose Desktop resolves OS-suffixed Skiko / desktop-jvm artifacts; ignore only those so
    // Linux-pinned lockfiles still resolve on macOS/Windows CI (plan 036).
    dependencyLocking {
        ignoredDependencies.add("org.jetbrains.skiko:skiko-awt-runtime-*")
        ignoredDependencies.add("org.jetbrains.compose.desktop:desktop-jvm-*")
    }
    configurations.configureEach {
        if (
            (name.endsWith("RuntimeClasspath") || name.endsWith("CompileClasspath")) &&
                !name.startsWith("detekt") &&
                !name.startsWith("ksp")
        ) {
            resolutionStrategy.activateDependencyLocking()
        }
    }
}

private fun Project.configureKmpKotlinCompile() {
    val warningsAsErrors = flag("qualityKit.allWarningsAsErrors", true)
    tasks.withType(KotlinCompilationTask::class.java).configureEach {
        compilerOptions.allWarningsAsErrors.set(warningsAsErrors)
        compilerOptions.freeCompilerArgs.add("-Xexpect-actual-classes")
    }
}

private fun Project.configureKmpDetekt() {
    val baselineFile = file("detekt-baseline.xml")
    extensions.configure(DetektExtension::class.java) {
        buildUponDefaultConfig.set(true)
        parallel.set(true)
        config.setFrom(rootProject.file("config/detekt/detekt.yml"))
        basePath.set(rootProject.layout.projectDirectory)
        if (baselineFile.exists()) baseline.set(baselineFile)
    }
    dependencies.add(
        "detektPlugins",
        "io.nlopez.compose.rules:detekt:${QualityKitVersions.COMPOSE_RULES}",
    )
    tasks.withType(Detekt::class.java).configureEach {
        exclude { it.file.invariantSeparatorsPath.contains("/build/generated/") }
        reports {
            checkstyle.required.set(false)
            html.required.set(false)
            markdown.required.set(false)
        }
    }
}

private fun Project.configureKmpKover() {
    extensions.configure(KoverProjectExtension::class.java) {
        reports {
            filters {
                excludes {
                    annotatedBy("androidx.compose.ui.tooling.preview.Preview", "*.PreviewScreens")
                    classes("*.BuildConfig", "*.ComposableSingletons*")
                    // Generated Compose Multiplatform resource accessors.
                    packages("*.ui.resources")
                }
            }
            total { xml {} }
        }
    }
}

private fun Project.configureKmpTests() {
    val maxForks =
        providers
            .gradleProperty("qualityKit.maxTestForks")
            .map(String::toInt)
            .getOrElse(DEFAULT_MAX_TEST_FORKS)
    val forks =
        (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, maxForks.coerceAtLeast(1))
    tasks.withType(Test::class.java).configureEach {
        systemProperty("java.awt.headless", "true")
        maxHeapSize = "2g"
        maxParallelForks = forks
        testLogging {
            events(TestLogEvent.FAILED)
            exceptionFormat = TestExceptionFormat.FULL
            quiet {
                events(TestLogEvent.FAILED)
                exceptionFormat = TestExceptionFormat.SHORT
            }
        }
    }
}
