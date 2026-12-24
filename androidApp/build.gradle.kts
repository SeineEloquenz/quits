import javax.inject.Inject

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

android {
    dependenciesInfo {
        // Disables dependency metadata when building APKs.
        includeInApk = false
        // Disables dependency metadata when building Android App Bundles.
        includeInBundle = false
    }

    namespace = "nz.eloque.quits"
    compileSdk {
        val (api, minor) =
            libs.versions.compileSdk
                .get()
                .split(".")
                .map(String::toInt)
        version = release(api) { minorApiLevel = minor }
    }
    buildToolsVersion = libs.versions.buildTools.get()

    defaultConfig {
        applicationId = "nz.eloque.quits"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = (property("quits.versionCode") as String).toInt()
        versionName = property("quits.versionName") as String
    }

    signingConfigs {
        create("release") {
            storeFile = file(System.getProperty("user.home") + "/work/_temp/keystore.jks")
            storePassword = System.getenv("KEYSTORE_PASSWORD")
            keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
            keyAlias = System.getenv("SIGNING_KEY_ALIAS")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs["release"]
        }
        debug {
            applicationIdSuffix = ".dev"
        }
    }

    buildFeatures {
        compose = true
    }

    ndkVersion = libs.versions.ndk.get()

    sourceSets["main"].assets.directories.add(rootProject.file("models").path)

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // don't let AGP re-strip native libraries for reproducibility
    packaging {
        jniLibs {
            keepDebugSymbols += "**/*.so"
        }
    }
}

/** Builds an ONNX Runtime AAR from the submodule with only the operators in [operators]. */
@CacheableTask
abstract class BuildOnnxRuntime
    @Inject
    constructor(
        private val exec: ExecOperations,
    ) : DefaultTask() {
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
            // Without its own .git, git would work on the surrounding repository instead.
            if (src.resolve(".git").exists()) {
                val restore = "cd \"$1\" && git diff --name-only --diff-filter=M --ignore-submodules=all | xargs -r git checkout --"
                exec.exec { commandLine("sh", "-c", restore, "sh", src.path) }
            }
            exec.exec { commandLine("git", "submodule", "update", "--init", "--recursive", "--depth", "1", src.path) }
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
            val version = src.resolve("VERSION_NUMBER").readText().trim()
            out
                .resolve("aar_out/MinSizeRel/com/microsoft/onnxruntime/onnxruntime-android/$version/onnxruntime-android-$version.aar")
                .copyTo(aar.get().asFile, overwrite = true)
        }
    }

val buildOnnxRuntime by tasks.registering(BuildOnnxRuntime::class) {
    val root = layout.projectDirectory.dir("onnxruntime")
    commit =
        providers
            .exec {
                workingDir = rootDir
                commandLine("git", "rev-parse", ":androidApp/onnxruntime/src")
            }.standardOutput.asText
            .map { it.trim() }
    patches.from(root.dir("patches").asFileTree)
    operators = root.file("required_operators.config")
    settings = root.file("build_settings.json")
    ndkVersion = libs.versions.ndk
    source = root.dir("src")
    buildDir = root.dir("build")
    sdk = androidComponents.sdkComponents.sdkDirectory
    ndk = androidComponents.sdkComponents.ndkDirectory
    gradle = providers.gradleProperty("onnxruntime.gradle")
    aar = layout.buildDirectory.file("onnxruntime/onnxruntime-android.aar")
}

dependencies {
    implementation(project(":composeApp"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.compose.runtime)
    implementation(libs.koin.android)
    implementation(files(buildOnnxRuntime.flatMap { it.aar }))
    debugImplementation(libs.kotlinx.coroutines.core)
}
