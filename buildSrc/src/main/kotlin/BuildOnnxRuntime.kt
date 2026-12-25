import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject

/** Builds an ONNX Runtime AAR from the submodule with only the operators in [operators]. */
@CacheableTask
abstract class BuildOnnxRuntime
    @Inject
    constructor(
        private val exec: ExecOperations,
        private val files: FileSystemOperations,
    ) : DefaultTask() {
        @get:Input
        abstract val version: Property<String>

        @get:Input
        abstract val commit: Property<String>

        @get:InputFiles
        @get:PathSensitive(PathSensitivity.NAME_ONLY)
        abstract val patches: ConfigurableFileCollection

        @get:InputFile
        @get:PathSensitive(PathSensitivity.NONE)
        abstract val operators: RegularFileProperty

        @get:InputFile
        @get:PathSensitive(PathSensitivity.NONE)
        abstract val settings: RegularFileProperty

        @get:Input
        abstract val ndkVersion: Property<String>

        @get:Internal
        abstract val source: DirectoryProperty

        @get:Internal
        abstract val buildDir: DirectoryProperty

        @get:Internal
        abstract val sdk: DirectoryProperty

        @get:Internal
        abstract val ndk: DirectoryProperty

        /** Gradle executable for ONNX Runtime's own Java build, instead of its bundled wrapper. */
        @get:Internal
        abstract val gradle: Property<String>

        @get:OutputFile
        abstract val aar: RegularFileProperty

        @TaskAction
        fun build() {
            val src = source.get().asFile.canonicalFile
            val out = buildDir.get().asFile.canonicalFile
            files.delete { delete(out) }
            // Without its own .git, git would work on the surrounding repository instead.
            if (src.resolve(".git").exists()) restorePatchedFiles(src)
            exec.exec { commandLine("git", "submodule", "update", "--init", "--recursive", "--depth", "1", src.path) }
            val checkedOut = src.resolve("VERSION_NUMBER").readText().trim()
            check(checkedOut == version.get()) { "The submodule is ONNX Runtime $checkedOut, but the version catalog says ${version.get()}" }
            exec.exec { commandLine(listOf("git", "-C", src.path, "apply") + patches.files.sorted().map { it.path }) }
            // Reproducible builds need the checkout and build paths, and the LTO symbol names that hash them, kept out.
            val prefixMap = "-ffile-prefix-map=$src=onnxruntime -ffile-prefix-map=$out=build"
            exec.exec {
                workingDir = src
                environment("CFLAGS", prefixMap)
                environment("CXXFLAGS", prefixMap)
                environment("LDFLAGS", "-Wl,--strip-all")
                gradle.orNull?.let { environment("ORT_GRADLE", it) }
                commandLine(
                    "python3",
                    "-I",
                    "tools/ci_build/github/android/build_aar_package.py",
                    "--android_sdk_path=${sdk.get()}",
                    "--android_ndk_path=${ndk.get()}",
                    "--build_dir=$out",
                    "--config=MinSizeRel",
                    "--include_ops_by_config=${operators.get()}",
                    settings.get().asFile.path,
                )
            }
            out
                .resolve("aar_out/MinSizeRel/com/microsoft/onnxruntime/onnxruntime-android/$checkedOut/onnxruntime-android-$checkedOut.aar")
                .copyTo(aar.get().asFile, overwrite = true)
        }

        /** Leaves deleted files alone, since F-Droid removes some before it builds. */
        private fun restorePatchedFiles(src: File) {
            val modified = ByteArrayOutputStream()
            exec.exec {
                commandLine("git", "-C", src.path, "diff", "--name-only", "-z", "--diff-filter=M", "--ignore-submodules=all")
                standardOutput = modified
            }
            if (modified.size() == 0) return
            exec.exec {
                commandLine("git", "-C", src.path, "checkout", "--pathspec-from-file=-", "--pathspec-file-nul")
                standardInput = modified.toByteArray().inputStream()
            }
        }
    }
