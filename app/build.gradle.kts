import com.google.protobuf.gradle.id
import java.io.File
import java.nio.file.Files
import java.util.Properties
import java.util.zip.ZipFile
import javax.inject.Inject
import org.gradle.process.ExecOperations
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.androidApplication)
    id("quality-kit.android")
    alias(libs.plugins.kotlin.parcelize)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.androidx.navigation.safeargs)
    alias(libs.plugins.baselineprofile)
    alias(libs.plugins.ksp)
    alias(libs.plugins.google.protobuf)
}

configurations.configureEach {
    if (name.endsWith("RuntimeClasspath") || name.endsWith("CompileClasspath")) {
        resolutionStrategy.activateDependencyLocking()
    }
}

/*
'keystore.properties' should look like the following:

storeFile=my.keystore
storePassword=my_store_password
keyAlias=my_key_alias
keyPassword=my_key_password
 */

val keystoreProperties = Properties()
val keystoreFileExists = rootProject.file("keystore.properties").exists()

if (keystoreFileExists) {
    keystoreProperties.load(rootProject.file("keystore.properties").inputStream())
}

android {
    compileSdk = 37
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "dev.twenty3p.tubik"
        minSdk = 26
        targetSdk = 36
        versionCode = 93
        versionName = "1.3.2"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        resValue("string", "app_name", "Tubik")

        val ortNativeDir = layout.buildDirectory.dir("generated/onnxruntime-native").get().asFile
        externalNativeBuild {
            cmake {
                arguments +=
                    listOf(
                        "-DTUBIK_DSP_ORT_INCLUDE_DIR=${ortNativeDir.absolutePath}/headers",
                        "-DTUBIK_DSP_ORT_JNI_DIR=${ortNativeDir.absolutePath}/jni",
                    )
            }
        }
    }

    ksp {
        arg("room.schemaLocation", "$projectDir/schemas")
        arg("exportSchema", "true")
    }

    viewBinding {
        enable = true
    }

    signingConfigs {
        if (keystoreFileExists) {
            create("release") {
                storeFile = keystoreProperties["storeFile"]?.let { file(it as String) }
                storePassword = keystoreProperties["storePassword"] as String
                keyAlias = keystoreProperties["keyAlias"] as String
                keyPassword = keystoreProperties["keyPassword"] as String
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.findByName("release")?.takeIf { it.storeFile != null }
            externalNativeBuild {
                cmake {
                    cppFlags += listOf("-O2", "-DTUBIK_ENFORCE_INTEGRITY=1")
                }
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }

        getByName("debug") {
            isDebuggable = true
            applicationIdSuffix = ".debug"
            resValue("string", "app_name", "Tubik Debug")
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget = JvmTarget.JVM_17
            javaParameters = true
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    packaging {
        jniLibs.excludes.add("lib/armeabi-v7a/*_neon.so")
    }

    tasks.register("testClasses")

    buildFeatures {
        buildConfig = true
        resValues = true
    }

    dependenciesInfo {
        // Disables dependency metadata when building APKs.
        includeInApk = false
        // Disables dependency metadata when building Android App Bundles.
        includeInBundle = false
    }

    // language preference for Android 13 and above
    androidResources {
        generateLocaleConfig = true
    }

    namespace = "com.github.libretube"
}

dependencies {
    /* Android Core */
    implementation(libs.androidx.activity)
    implementation(libs.androidx.annotation)
    implementation(libs.androidx.annotation.experimental)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.appcompat.resources)
    implementation(libs.androidx.cardview)
    implementation(libs.androidx.collection)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.coordinatorlayout)
    implementation(libs.androidx.core)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.documentfile)
    implementation(libs.androidx.drawerlayout)
    implementation(libs.androidx.fragment)
    implementation(libs.androidx.loader)
    implementation(libs.androidx.media3.transformer)
    implementation(libs.androidx.navigation.common)
    implementation(libs.androidx.navigation.fragment)
    implementation(libs.androidx.navigation.runtime)
    implementation(libs.androidx.navigation.ui)
    implementation(libs.androidx.preference)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.swiperefreshlayout)
    implementation(libs.androidx.vectordrawable)
    implementation(libs.androidx.vectordrawable.animated)
    implementation(libs.androidx.viewpager)
    implementation(libs.androidx.viewpager2)
    implementation(libs.androidx.work.runtime)

    /* Android Lifecycle */
    implementation(libs.lifecycle.common)
    implementation(libs.lifecycle.livedata)
    implementation(libs.lifecycle.livedata.core)
    implementation(libs.lifecycle.runtime)
    implementation(libs.lifecycle.service)
    implementation(libs.lifecycle.viewmodel.savedstate)

    /* Design */
    implementation(libs.material)

    /* ExoPlayer */
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.database)
    implementation(libs.androidx.media3.datasource)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.exoplayer.dash)
    implementation(libs.androidx.media3.extractor)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.ui)

    /* Retrofit, Networking, and Serialization */
    implementation(libs.converter.kotlinx.serialization)
    implementation(libs.google.protobuf.javalite)
    implementation(libs.guava)
    implementation(libs.jspecify)
    implementation(libs.kotlin.parcelize.runtime)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.datetime)
    implementation(libs.kotlinx.serialization)
    implementation(libs.kotlinx.serialization.core)
    debugImplementation(libs.logging.interceptor)
    implementation(libs.okhttp)
    implementation(libs.okio)
    implementation(libs.square.retrofit)

    /* NewPipe Extractor */
    implementation(libs.newpipeextractor)

    /* Coil */
    coreLibraryDesugaring(libs.desugaring)
    implementation(libs.coil)
    implementation(libs.coil.core)
    implementation(libs.coil.network.core)
    implementation(libs.coil.network.okhttp)

    /* Room */
    ksp(libs.room.compiler)
    implementation(libs.androidx.sqlite)
    implementation(libs.room.common)
    implementation(libs.room.runtime)

    /* Baseline profile generation */
    runtimeOnly(libs.androidx.profileinstaller)
    baselineProfile(project(":baselineprofile"))

    /* AndroidX Paging */
    implementation(libs.androidx.paging.common)
    implementation(libs.androidx.paging.runtime)

    /* ONNX Runtime for Music Removal (native libonnxruntime.so packaged via runtimeOnly) */
    runtimeOnly(libs.onnxruntime.android)

    /* Testing */
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.robolectric.annotations)
    testImplementation(libs.robolectric.shadows.framework)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.monitor)
    androidTestImplementation(libs.junit)
}

abstract class ExtractOrtAndroidTask : DefaultTask() {
    @get:InputFiles abstract val aarFiles: ConfigurableFileCollection

    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun extract() {
        val outRoot = outputDir.get().asFile
        outRoot.deleteRecursively()
        outRoot.mkdirs()
        val aar = aarFiles.singleFile
        ZipFile(aar).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                if (!entry.name.startsWith("headers/") && !entry.name.startsWith("jni/")) continue
                val dest = File(outRoot, entry.name)
                dest.parentFile.mkdirs()
                zip.getInputStream(entry).use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                }
            }
        }
    }
}

abstract class BuildHostTubikDspJniTask : DefaultTask() {
    @get:InputFiles abstract val aarFiles: ConfigurableFileCollection

    @get:InputFiles abstract val hostJarFiles: ConfigurableFileCollection

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val cppSourceDir: DirectoryProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val nativeDspDir: DirectoryProperty

    @get:Input abstract val cmakeExecutable: Property<String>

    @get:Input @get:Optional abstract val ninjaExecutable: Property<String>

    @get:OutputDirectory abstract val outputLibDir: DirectoryProperty

    @get:Inject abstract val execOps: ExecOperations

    @TaskAction
    fun buildHostJni() {
        val work = temporaryDir.apply {
            deleteRecursively()
            mkdirs()
        }
        val ortInc = File(work, "ort-inc").apply { mkdirs() }
        val libOut =
            outputLibDir.get().asFile.apply {
                deleteRecursively()
                mkdirs()
            }

        ZipFile(aarFiles.singleFile).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory || !entry.name.startsWith("headers/")) continue
                val dest = File(ortInc, entry.name.removePrefix("headers/"))
                dest.parentFile.mkdirs()
                zip.getInputStream(entry).use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                }
            }
        }

        val osName = System.getProperty("os.name").lowercase()
        val arch = System.getProperty("os.arch").lowercase()
        val (plat, ortLibName, jniLibName) =
            when {
                osName.contains("linux") -> {
                    val p =
                        if (arch.contains("aarch64") || arch.contains("arm64")) "linux-aarch64"
                        else "linux-x64"
                    Triple(p, "libonnxruntime.so", "libtubik_dsp_jni.so")
                }
                osName.contains("mac") -> {
                    val p =
                        if (arch.contains("aarch64") || arch.contains("arm64")) "osx-aarch64"
                        else "osx-x86_64"
                    Triple(p, "libonnxruntime.dylib", "libtubik_dsp_jni.dylib")
                }
                else -> error("Unsupported host OS for tubik_dsp_jni: $osName")
            }

        val hostOrtLib = File(libOut, ortLibName)
        ZipFile(hostJarFiles.singleFile).use { zip ->
            val entry =
                zip.getEntry("ai/onnxruntime/native/$plat/$ortLibName")
                    ?: error(
                        "Missing ai/onnxruntime/native/$plat/$ortLibName in ${hostJarFiles.singleFile}",
                    )
            zip.getInputStream(entry).use { input ->
                hostOrtLib.outputStream().use { output -> input.copyTo(output) }
            }
        }
        if (osName.contains("linux")) {
            val sonameLink = File(libOut, "libonnxruntime.so.1").toPath()
            Files.deleteIfExists(sonameLink)
            Files.createSymbolicLink(sonameLink, hostOrtLib.toPath().fileName)
        }

        val cmakeBuild = File(work, "cmake-build")
        val cfgArgs =
            mutableListOf(
                cmakeExecutable.get(),
                "-S",
                cppSourceDir.get().asFile.absolutePath,
                "-B",
                cmakeBuild.absolutePath,
                "-DCMAKE_BUILD_TYPE=Release",
                "-DTUBIK_DSP_HOST_JNI_ONLY=ON",
                "-DTUBIK_DSP_ORT_INCLUDE_DIR=${ortInc.absolutePath}",
                "-DTUBIK_DSP_ORT_LIBRARY=${hostOrtLib.absolutePath}",
            )
        val ninja = ninjaExecutable.orNull
        if (!ninja.isNullOrBlank()) {
            cfgArgs.addAll(listOf("-G", "Ninja", "-DCMAKE_MAKE_PROGRAM=$ninja"))
        }
        execOps.exec { commandLine(cfgArgs) }
        execOps.exec {
            commandLine(
                cmakeExecutable.get(),
                "--build",
                cmakeBuild.absolutePath,
                "--target",
                "tubik_dsp_jni",
                "--parallel",
            )
        }
        val builtLib = File(cmakeBuild, jniLibName)
        builtLib.copyTo(File(libOut, jniLibName), overwrite = true)
    }
}

val ortAndroidNative =
    configurations.create("ortAndroidNative") {
        isCanBeConsumed = false
        isCanBeResolved = true
        isTransitive = false
    }
val ortHostNative =
    configurations.create("ortHostNative") {
        isCanBeConsumed = false
        isCanBeResolved = true
        isTransitive = false
    }

dependencies {
    ortAndroidNative(libs.onnxruntime.android)
    ortHostNative(libs.onnxruntime.jvm)
}

val extractOnnxRuntimeAndroidNative =
    tasks.register<ExtractOrtAndroidTask>("extractOnnxRuntimeAndroidNative") {
        aarFiles.from(ortAndroidNative)
        outputDir.set(layout.buildDirectory.dir("generated/onnxruntime-native"))
    }

val hostDspLibDir = layout.buildDirectory.dir("generated/host-tubik-dsp-jni/lib")
val sdkCmakeDir = androidComponents.sdkComponents.sdkDirectory.map { it.dir("cmake/3.22.1/bin") }

val buildHostTubikDspJni =
    tasks.register<BuildHostTubikDspJniTask>("buildHostTubikDspJni") {
        aarFiles.from(ortAndroidNative)
        hostJarFiles.from(ortHostNative)
        cppSourceDir.set(layout.projectDirectory.dir("src/main/cpp"))
        nativeDspDir.set(rootProject.layout.projectDirectory.dir("native/tubik-dsp"))
        cmakeExecutable.set(
            sdkCmakeDir.map { dir ->
                val f = dir.file("cmake").asFile
                if (f.canExecute()) f.absolutePath else "cmake"
            },
        )
        ninjaExecutable.set(
            sdkCmakeDir.map { dir ->
                val f = dir.file("ninja").asFile
                if (f.canExecute()) f.absolutePath else ""
            },
        )
        outputLibDir.set(hostDspLibDir)
    }

tasks
    .matching { it.name.startsWith("configureCMake") || it.name.startsWith("buildCMake") }
    .configureEach { dependsOn(extractOnnxRuntimeAndroidNative) }

tasks.withType<Test>().configureEach {
    dependsOn(buildHostTubikDspJni)
    systemProperty("tubik.dsp.nativeDir", hostDspLibDir.get().asFile.absolutePath)
}

// Required in release builds for SABR streaming (SabrClient / SabrDownloadProvider).
protobuf {
    protoc {
        artifact = libs.protobuf.protoc.get().toString()
    }
    generateProtoTasks {
        all().forEach { task ->
            task.builtins {
                // TODO: only generate kotlin code
                id("java") {
                    option("lite")
                }
                //                id("kotlin") {
                //                    option("lite")
                //                }
            }
        }
    }
}
