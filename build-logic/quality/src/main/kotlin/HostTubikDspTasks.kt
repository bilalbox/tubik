import java.io.File
import java.nio.file.Files
import java.util.zip.ZipFile
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations

/**
 * Resolves [entryName] under [root] and rejects Zip Slip (`..` / absolute paths).
 *
 * Uses the CodeQL-recognized guard: canonical path must start with `root.canonicalPath +
 * File.separator` (see Android Zip Path Traversal guidance).
 */
internal fun zipEntryFile(root: File, entryName: String): File {
    val dest = File(root, entryName)
    val rootCanon = root.canonicalPath
    require(dest.canonicalPath.startsWith(rootCanon + File.separator)) {
        "Refusing zip entry outside extract root: $entryName"
    }
    return dest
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
                val dest = zipEntryFile(outRoot, entry.name)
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

        extractOrtHeaders(ortInc)
        val names = resolveHostLibraryNames()
        val hostOrtLib = extractHostOrtLibrary(libOut, names)
        val (ortInclude, ortImplib) = resolveWindowsOrtSdk(ortInc, libOut, names.isWindows)
        runCmake(names, hostOrtLib, ortInclude, ortImplib, work, libOut)
    }

    private data class HostLibNames(
        val plat: String,
        val ortLibName: String,
        val jniLibName: String,
        val isWindows: Boolean,
    )

    private fun extractOrtHeaders(ortInc: File) {
        ZipFile(aarFiles.singleFile).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory || !entry.name.startsWith("headers/")) continue
                val dest = zipEntryFile(ortInc, entry.name.removePrefix("headers/"))
                dest.parentFile.mkdirs()
                zip.getInputStream(entry).use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                }
            }
        }
    }

    private fun resolveHostLibraryNames(): HostLibNames {
        val osName = System.getProperty("os.name").lowercase()
        val arch = System.getProperty("os.arch").lowercase()
        val arm = arch.contains("aarch64") || arch.contains("arm64")
        return when {
            osName.contains("linux") ->
                HostLibNames(
                    if (arm) "linux-aarch64" else "linux-x64",
                    "libonnxruntime.so",
                    "libtubik_dsp_jni.so",
                    false,
                )
            osName.contains("mac") ->
                HostLibNames(
                    if (arm) "osx-aarch64" else "osx-x86_64",
                    "libonnxruntime.dylib",
                    "libtubik_dsp_jni.dylib",
                    false,
                )
            osName.contains("win") -> {
                if (arm) error("Windows arm64 host DSP is not supported yet")
                HostLibNames("win-x64", "onnxruntime.dll", "tubik_dsp_jni.dll", true)
            }
            else -> error("Unsupported host OS for tubik_dsp_jni: $osName")
        }
    }

    private fun extractHostOrtLibrary(libOut: File, names: HostLibNames): File {
        val hostOrtLib = File(libOut, names.ortLibName)
        ZipFile(hostJarFiles.singleFile).use { zip ->
            val entry =
                zip.getEntry("ai/onnxruntime/native/${names.plat}/${names.ortLibName}")
                    ?: error(
                        "Missing ai/onnxruntime/native/${names.plat}/${names.ortLibName} in ${hostJarFiles.singleFile}",
                    )
            zip.getInputStream(entry).use { input ->
                hostOrtLib.outputStream().use { output -> input.copyTo(output) }
            }
            if (names.isWindows) {
                val providers =
                    zip.getEntry(
                        "ai/onnxruntime/native/${names.plat}/onnxruntime_providers_shared.dll",
                    )
                if (providers != null) {
                    zip.getInputStream(providers).use { input ->
                        File(libOut, "onnxruntime_providers_shared.dll").outputStream().use { output
                            ->
                            input.copyTo(output)
                        }
                    }
                }
            }
        }
        if (!names.isWindows && names.ortLibName.endsWith(".so")) {
            val sonameLink = File(libOut, "libonnxruntime.so.1").toPath()
            Files.deleteIfExists(sonameLink)
            Files.createSymbolicLink(sonameLink, hostOrtLib.toPath().fileName)
        }
        return hostOrtLib
    }

    private fun resolveWindowsOrtSdk(
        ortInc: File,
        libOut: File,
        isWindows: Boolean,
    ): Pair<File, File?> {
        if (!isWindows) return ortInc to null
        // Maven ships the DLL only. Prefer TUBIK_ORT_WIN_DIR (official zip with .lib).
        val winSdk = System.getenv("TUBIK_ORT_WIN_DIR")?.let(::File)
        if (winSdk != null) {
            val sdkInc = File(winSdk, "include")
            val sdkLib = File(winSdk, "lib/onnxruntime.lib")
            if (!sdkInc.isDirectory || !sdkLib.isFile) {
                error(
                    "TUBIK_ORT_WIN_DIR=$winSdk must contain include/ and lib/onnxruntime.lib " +
                        "(from NuGet Microsoft.ML.OnnxRuntime via " +
                        "tools/release/build_windows_tubik_dsp_jni.ps1).",
                )
            }
            return sdkInc to sdkLib
        }
        val sibling = File(libOut, "onnxruntime.lib")
        if (sibling.isFile) return ortInc to sibling
        error(
            "Windows host DSP needs an ONNX Runtime import library. Set TUBIK_ORT_WIN_DIR " +
                "to a tree with include/ + lib/onnxruntime.lib (run " +
                "tools/release/build_windows_tubik_dsp_jni.ps1, which downloads the NuGet " +
                "Microsoft.ML.OnnxRuntime package), or place onnxruntime.lib beside the " +
                "extracted DLL.",
        )
    }

    private fun runCmake(
        names: HostLibNames,
        hostOrtLib: File,
        ortInclude: File,
        ortImplib: File?,
        work: File,
        libOut: File,
    ) {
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
                "-DTUBIK_DSP_ORT_INCLUDE_DIR=${ortInclude.absolutePath}",
                "-DTUBIK_DSP_ORT_LIBRARY=${hostOrtLib.absolutePath}",
            )
        if (ortImplib != null) {
            cfgArgs.add("-DTUBIK_DSP_ORT_IMPLIB=${ortImplib.absolutePath}")
        }
        val ninja = ninjaExecutable.orNull
        if (!ninja.isNullOrBlank()) {
            cfgArgs.addAll(listOf("-G", "Ninja", "-DCMAKE_MAKE_PROGRAM=$ninja"))
        } else if (names.isWindows) {
            val clangCl = System.getenv("CLANG_CL") ?: System.getenv("CXX")
            if (!clangCl.isNullOrBlank()) {
                cfgArgs.addAll(
                    listOf("-DCMAKE_CXX_COMPILER=$clangCl", "-DCMAKE_C_COMPILER=$clangCl"),
                )
            }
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
                "--config",
                "Release",
            )
        }
        val builtLib =
            sequenceOf(
                    File(cmakeBuild, names.jniLibName),
                    File(cmakeBuild, "Release/${names.jniLibName}"),
                    File(cmakeBuild, "Debug/${names.jniLibName}"),
                )
                .firstOrNull { it.isFile }
                ?: error("Built ${names.jniLibName} not found under $cmakeBuild")
        builtLib.copyTo(File(libOut, names.jniLibName), overwrite = true)
    }
}
