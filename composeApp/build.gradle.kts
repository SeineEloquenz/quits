import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
    alias(libs.plugins.aboutLibraries)
}

room3 {
    schemaDirectory("$projectDir/schemas")
}

aboutLibraries {
    collect {
        configPath = file("licenses")
    }
    export {
        outputFile = file("src/commonMain/composeResources/files/aboutlibraries.json")
    }
}

tasks.named("copyNonXmlValueResourcesForCommonMain") {
    dependsOn("exportLibraryDefinitions")
}

// JitPack has no iOS build of compose-kit, so iOS also needs LOCAL_COMPOSE_KIT. Other systems than macOS can only compile it.
val iosEnabled =
    System.getProperty("os.name").contains("Mac", ignoreCase = true) || providers.gradleProperty("quits.ios").isPresent

val generateBuildInfo by tasks.registering {
    val versionName = providers.gradleProperty("quits.versionName").getOrElse("0.0.0")
    val versionCode = providers.gradleProperty("quits.versionCode").getOrElse("0")
    val outputDir = layout.buildDirectory.dir("generated/buildinfo/kotlin")
    inputs.property("versionName", versionName)
    inputs.property("versionCode", versionCode)
    outputs.dir(outputDir)
    doLast {
        val file = outputDir.get().file("nz/eloque/quits/BuildInfo.kt").asFile
        file.parentFile.mkdirs()
        file.writeText(
            """
            |package nz.eloque.quits
            |
            |/** Generated from the quits.version* gradle properties — do not edit by hand. */
            |object BuildInfo {
            |    const val VERSION: String = "$versionName"
            |    const val VERSION_CODE: Int = $versionCode
            |}
            |
            """.trimMargin(),
        )
    }
}

compose.resources {
    publicResClass = true
    packageOfResClass = "nz.eloque.quits.resources"
    generateResClass = always
}

// JitPack serves compose-kit's klib but not the multiplatform resources artifact
val composeKitWebResources =
    if (providers.environmentVariable("LOCAL_COMPOSE_KIT").orNull.isNullOrBlank()) {
        val klibDependency = configurations.dependencyScope("composeKitWasmKlib")
        val klib =
            configurations.resolvable("composeKitWasmKlibFiles") {
                extendsFrom(klibDependency.get())
                isTransitive = false
            }
        val module = libs.compose.kit.get().module
        dependencies.add(
            klibDependency.name,
            "${module.group}:${module.name}-wasm-js:${libs.versions.composeKit.get()}@klib",
        )
        tasks.register<Sync>("unpackComposeKitWebResources") {
            from(zipTree(klib.flatMap { it.elements }.map { it.first().asFile })) {
                include("composeResources/**")
            }
            into(layout.buildDirectory.dir("composeKitWebResources"))
        }
    } else {
        null
    }

val onnxRuntimeWeb =
    tasks.register<Sync>("onnxRuntimeWeb") {
        dependsOn(":kotlinWasmNpmInstall")
        from(rootProject.layout.buildDirectory.dir("wasm/node_modules/onnxruntime-web/dist")) {
            include("ort.wasm.min.mjs", "ort-wasm-simd-threaded.mjs", "ort-wasm-simd-threaded.wasm")
        }
        into(layout.buildDirectory.dir("onnxRuntimeWeb/ort"))
        doLast { check(outputs.files.asFileTree.files.size == 3) { "onnxruntime-web no longer ships the expected files" } }
    }

kotlin {
    compilerOptions {
        // Disable expect actual warnings
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    android {
        namespace = "nz.eloque.quits.shared"
        compileSdk {
            val (api, minor) =
                libs.versions.compileSdk
                    .get()
                    .split(".")
                    .map(String::toInt)
            version = release(api) { minorApiLevel = minor }
        }
        buildToolsVersion = libs.versions.buildTools.get()
        minSdk = libs.versions.minSdk.get().toInt()

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
        androidResources {
            enable = true
        }
        withHostTest {
            // Robolectric needs the merged Android resources/manifest on the host test classpath.
            isIncludeAndroidResources = true
        }
    }

    if (iosEnabled) {
        listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
            target.binaries.framework {
                baseName = "ComposeApp"
                isStatic = true
            }
        }
    }

    // Web target: Compose for the browser via Kotlin/Wasm.
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser()
        binaries.executable()
    }

    sourceSets {
        commonMain {
            kotlin.srcDir(generateBuildInfo)
        }
        commonMain.dependencies {
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.material.icons.extended)
            implementation(libs.compose.ui)
            implementation(libs.compose.components.resources)
            implementation(libs.compose.components.ui.tooling.preview)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.kotlinx.datetime)
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.serialization.kotlinx.json)
            implementation(libs.koin.core)
            implementation(libs.koin.compose)
            implementation(libs.koin.compose.viewmodel)
            implementation(libs.nav3.ui)
            implementation(libs.nav3.viewmodel)
            implementation(libs.room.runtime)
            implementation(libs.multiplatform.settings)
            implementation(libs.compose.kit)
            implementation(libs.cryptography.core)
            implementation(libs.cryptography.provider.optimal)
            implementation(libs.kermit)
            implementation(libs.aboutlibraries.core)
            implementation(libs.aboutlibraries.compose.m3)
            implementation(libs.qrose)
        }
        androidMain.dependencies {
            implementation(libs.ktor.client.okhttp)
            implementation(libs.koin.android)
            implementation(libs.androidx.activity.compose)
            implementation(libs.androidx.work.runtime)
            implementation(libs.androidx.sqlite.bundled)
        }
        wasmJsMain {
            composeKitWebResources?.let { resources.srcDir(it) }
            resources.srcDir(files(layout.buildDirectory.dir("onnxRuntimeWeb")).builtBy(onnxRuntimeWeb))
            resources.srcDir(rootProject.file("models"))
        }
        wasmJsMain.dependencies {
            implementation(libs.ktor.client.js)
            implementation(libs.kotlinx.browser)
            implementation(project(":sqliteWebWorker"))
            implementation(npm("onnxruntime-web", libs.versions.onnxruntime.get()))
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.ktor.client.mock)
        }
        // Room runs on the android target, whose builder needs a Context — Robolectric supplies one.
        getByName("androidHostTest").dependencies {
            implementation(libs.robolectric)
            implementation(libs.onnxruntime.desktop)
            implementation(libs.androidx.test.core)
        }
    }

    if (iosEnabled) {
        sourceSets.iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
            implementation(libs.androidx.sqlite.bundled)
        }
    }
}

// Room's annotation processor must run for every Kotlin target's main compilation.
dependencies {
    add("kspAndroid", libs.room.compiler)
    add("kspWasmJs", libs.room.compiler)
    if (iosEnabled) {
        add("kspIosArm64", libs.room.compiler)
        add("kspIosSimulatorArm64", libs.room.compiler)
    }
}
