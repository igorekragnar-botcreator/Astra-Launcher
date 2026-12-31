import com.android.build.api.variant.FilterConfiguration.FilterType.ABI
import com.android.build.api.variant.impl.VariantOutputImpl
import com.android.build.gradle.tasks.MergeSourceSetFolders
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.hilt)
    id("com.google.devtools.ksp")
    id("kotlinx-serialization")
    id("kotlin-parcelize")
    id("com.movtery.buildkeys")
}

val zalithPackageName = "com.movtery.zalithlauncher"
// Application ID is the fork's own identity; the code namespace stays the
// upstream one so the GPL fork lineage stays mechanically traceable.
val astraApplicationId = "dev.astra.launcher"
val launcherAPPName = project.findProperty("launcher_app_name") as? String ?: error("The \"launcher_app_name\" property is not set in gradle.properties.")
val launcherName = project.findProperty("launcher_name") as? String ?: error("The \"launcher_name\" property is not set in gradle.properties.")
val launcherShortName = project.findProperty("launcher_short_name") as? String ?: error("The \"launcher_short_name\" property is not set in gradle.properties.")
val launcherUrl = project.findProperty("url_home") as? String ?: error("The \"url_home\" property is not set in gradle.properties.")

val launcherVersionCode = (project.findProperty("launcher_version_code") as? String)?.toIntOrNull() ?: error("The \"launcher_version_code\" property is not set as an integer in gradle.properties.")
val launcherVersionName = project.findProperty("launcher_version_name") as? String ?: error("The \"launcher_version_name\" property is not set in gradle.properties.")
val isAstraGoBuild = gradle.startParameter.taskNames.any { it.contains("astrago", ignoreCase = true) }

val defaultOAuthClientID = project.findProperty("oauth_client_id") as? String
val defaultStorePassword = project.findProperty("default_store_password") as? String ?: error("The \"default_store_password\" property is not set in gradle.properties.")
val defaultKeyPassword = project.findProperty("default_key_password") as? String ?: error("The \"default_key_password\" property is not set in gradle.properties.")
val defaultCurseForgeApiKey = project.findProperty("curseforge_api_key") as? String

val projectArch: String = System.getProperty("arch", "all")

/** File name under which the AstraGL Mesa library is bundled into jniLibs. */
val AstraGLLibraryName = "libOSMesa_astragl.so"

fun getKeyFromLocal(envKey: String, fileName: String? = null, default: String? = null): String {
    val key = System.getenv(envKey)
    return key ?: fileName?.let {
        val file = File(rootDir, fileName)
        if (file.canRead() && file.isFile) file.readText() else null
    } ?: default ?: run {
        logger.warn("BUILD: $envKey not set; related features may throw exceptions.")
        ""
    }
}

android {
    namespace = zalithPackageName
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    signingConfigs {
        create("releaseBuild") {
            storeFile = file("astra.jks")
            storePassword = project.findProperty("astra_store_password") as? String
                ?: getKeyFromLocal("STORE_PASSWORD", ".store_password.txt")
            keyAlias = "astra"
            keyPassword = project.findProperty("astra_key_password") as? String
                ?: getKeyFromLocal("KEY_PASSWORD", ".key_password.txt")
            // v1 (JAR) + v2 + v3: some OEM installers and file managers still validate the
            // v1 JAR signature even on Android 8+, where AGP otherwise disables it by default.
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
        create("debugBuild") {
            storeFile = file("astra_debug.jks")
            storePassword = defaultStorePassword
            keyAlias = "movtery_zalith_debug"
            keyPassword = defaultKeyPassword
        }
    }

    defaultConfig {
        applicationId = astraApplicationId
        minSdk = 26
        targetSdk = 34
        // AstraGo is versioned independently from the stable launcher.
        versionCode = if (isAstraGoBuild) 1000001 else launcherVersionCode
        versionName = if (isAstraGoBuild) "1.0.1" else launcherVersionName
        manifestPlaceholders["launcher_name"] = launcherAPPName
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("releaseBuild")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            signingConfig = signingConfigs.getByName("debugBuild")
        }
        // AstraGo: release-signed experimental build with its own application id, so it installs
        // next to the stable launcher (dev.astra.launcher.astrago) instead of replacing it.
        create("astrago") {
            initWith(getByName("release"))
            applicationIdSuffix = ".astrago"
            // AstraGo version overrides are applied in defaultConfig above.
            versionNameSuffix = ""
            manifestPlaceholders["launcher_name"] = "AstraGo"
            signingConfig = signingConfigs.getByName("releaseBuild")
            matchingFallbacks += listOf("release")
        }
    }

    splits {
        val arch = projectArch.takeIf { it != "all" } ?: return@splits
        abi {
            isEnable = true
            reset()
            when (arch) {
                "arm" -> include("armeabi-v7a")
                "arm64" -> include("arm64-v8a")
                "x86" -> include("x86")
                "x86_64" -> include("x86_64")
            }
        }
    }

    ndkVersion = "25.2.9519653"

    externalNativeBuild {
        ndkBuild {
            path = file("src/main/jni/Android.mk")
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            pickFirsts += listOf("**/libbytehook.so")
        }
    }

    compileOptions {
        // sora-editor language-textmate
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
        prefab = true
    }
    sourceSets.getByName("test").resources.directories.add(layout.buildDirectory.dir("generated/gameTestResources").get().asFile.path)
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            //让 android.util.Log 等框架方法在本地单测中返回默认值而非抛出异常
            isReturnDefaultValues = true
        }
    }
}

androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            if (output is VariantOutputImpl) {
                val variantName = variant.name.replaceFirstChar { it.uppercaseChar() }
                afterEvaluate {
                    val task = tasks.named("merge${variantName}Assets").get() as MergeSourceSetFolders
                    task.inputs.property("lwjglArch", projectArch)
                    task.doLast {
                        val assetsDir = task.outputDir.get().asFile
                        val tag = "JREAssetsCleanup"
                        logger.lifecycle("[$tag] arch: $projectArch")
                        val jreList = listOf("jre-8", "jre-17", "jre-21", "jre-25")
                        jreList.forEach { jreVersion ->
                            val runtimeDir = File("$assetsDir/runtimes/$jreVersion")
                            logger.lifecycle("[$tag] runtimeDir: ${runtimeDir.absolutePath}")
                            runtimeDir.listFiles()?.forEach {
                                if (projectArch != "all" && it.name != "version" && !it.name.contains("universal") && it.name != "bin-$projectArch.tar.xz") {
                                    logger.lifecycle("[$tag] delete: $it : ${it.delete()}")
                                }
                            }
                        }

                        if (projectArch == "all") return@doLast
                        val abi = when (projectArch) {
                            "arm" -> "armeabi-v7a"
                            "arm64" -> "arm64-v8a"
                            "x86" -> "x86"
                            "x86_64" -> "x86_64"
                            else -> return@doLast
                        }
                        val lwjglVersions = file("libs").listFiles { f ->
                            f.name.matches(Regex("lwjgl-\\d+\\.\\d+\\.\\d+-natives-release\\.aar"))
                        }
                            ?.map { Regex("lwjgl-(\\d+\\.\\d+\\.\\d+)-natives-release\\.aar").find(it.name)!!.groupValues[1] }
                            ?: emptyList()
                        lwjglVersions.forEach { version ->
                            val nativesDir = File(assetsDir, "app_runtime/lwjgl/$version/natives")
                            if (nativesDir.isDirectory) {
                                nativesDir.listFiles()?.forEach { dir ->
                                    if (dir.isDirectory && dir.name != abi) {
                                        logger.lifecycle("Removing non-target-arch natives: $dir")
                                        dir.deleteRecursively()
                                    }
                                }
                            }
                        }
                    }
                }

                (output.getFilter(ABI)?.identifier ?: "all").let { abi ->
                    val buildLabel = when (variant.buildType) {
                        "release" -> ""
                        "debug" -> "Debug-"
                        "astrago" -> "AstraGo-"
                        else -> "${variant.buildType}-"
                    }
                    val effectiveVersion = if (isAstraGoBuild) "1.0.1" else launcherVersionName
                    val baseName = "$launcherName-$buildLabel$effectiveVersion"
                    output.outputFileName = if (abi == "all") "$baseName.apk" else "$baseName-$abi.apk"
                }
            }
        }
    }
}

// AstraGL: the launcher's own Mesa build (Zink behind the OSMesa interface). Drop the artifact's
// lib/libOSMesa.so.8 (GitHub Actions "AstraGL_<arch>") into astragl/<abi>/ and it is bundled for
// that ABI as libOSMesa_astragl.so. ABIs without the file simply ship without AstraGL: the
// renderer list is decided at runtime by the library's presence (see Renderers.init).
val astraglJniLibsDir = layout.buildDirectory.dir("generated/astraglJniLibs")

val prepareAstraGL by tasks.registering(Copy::class) {
    group = "astra"
    description = "Bundles AstraGL (astragl/<abi>/libOSMesa.so.8) as $AstraGLLibraryName"
    from("astragl") {
        include("**/libOSMesa.so.8")
        rename { AstraGLLibraryName }
    }
    into(astraglJniLibsDir)
    doLast {
        val bundled = fileTree(astraglJniLibsDir) { include("**/$AstraGLLibraryName") }.files
        if (bundled.isEmpty()) {
            logger.lifecycle("[AstraGL] astragl/ has no <abi>/libOSMesa.so.8, the renderer will not be bundled")
        } else {
            logger.lifecycle("[AstraGL] bundled for: ${bundled.joinToString { it.parentFile.name }}")
        }
    }
}

// go-core: the Go launch core (go-core/), cross-compiled with the NDK into libastra_core.so and
// bundled for arm64-v8a. Needs a Go 1.24+ toolchain (GO_CORE_GO or `go` on PATH); when none is
// found the task is skipped with a warning, the APK ships without the library and NativeCore
// stays unavailable at runtime (the rest of the launcher is unaffected).
val goCoreDir = rootProject.file("go-core")
val goCoreJniLibsDir = layout.buildDirectory.dir("go-core/jniLibs")

fun findGoBinary(): String? {
    val explicit = System.getenv("GO_CORE_GO")
    val candidates = buildList {
        if (!explicit.isNullOrBlank()) add(explicit)
        add("go")
        add("go.exe")
        add("C:/Program Files/Go/bin/go.exe")
        add("D:/tools/go/go/bin/go.exe")
        add(System.getProperty("user.home") + "/go/bin/go")
        add("/usr/local/go/bin/go")
    }
    val pathDirs = (System.getenv("PATH") ?: "").split(File.pathSeparator).filter { it.isNotBlank() }
    for (candidate in candidates) {
        val direct = File(candidate)
        if (direct.isAbsolute && direct.isFile) return direct.absolutePath
        for (dir in pathDirs) {
            val exe = File(dir, candidate)
            if (exe.isFile) return exe.absolutePath
        }
    }
    return null
}

val goCoreBinary = findGoBinary()

val buildGoCore by tasks.registering(Exec::class) {
    group = "go-core"
    description = "Builds go-core (libastra_core.so, arm64-v8a) with the Android NDK"
    workingDir = goCoreDir
    val outDir = goCoreJniLibsDir.get().asFile
    val windowsHost = System.getProperty("os.name").lowercase().contains("win")
    inputs.dir(file("$goCoreDir/core"))
    inputs.dir(file("$goCoreDir/internal"))
    inputs.dir(file("$goCoreDir/jni"))
    inputs.dir(file("$goCoreDir/scripts"))
    inputs.file(file("$goCoreDir/go.mod"))
    outputs.dir(outDir)
    onlyIf {
        val ok = goCoreBinary != null
        if (!ok) {
            logger.warn("[go-core] Go toolchain not found (install Go 1.24+ or set GO_CORE_GO); libastra_core.so will not be bundled")
        }
        ok
    }
    doFirst {
        outDir.mkdirs()
        val go = goCoreBinary!!
        environment("OUT_DIR", outDir.absolutePath)
        environment("PATH", File(go).parent + File.pathSeparator + (System.getenv("PATH") ?: ""))
        logger.lifecycle("[go-core] building libastra_core.so with $go")
    }
    doLast {
        val abiDir = outDir.resolve("arm64-v8a")
        val so = abiDir.resolve("libastra_core.so")
        if (!so.isFile) throw GradleException("[go-core] build finished but $so is missing")
        // c-shared also emits the C header next to the library; jniLibs must only contain .so files.
        abiDir.resolve("libastra_core.h").delete()
        logger.lifecycle("[go-core] bundled ${so.length() / 1024} KiB -> $so")
    }
    if (windowsHost) {
        commandLine(
            "powershell", "-NoProfile", "-ExecutionPolicy", "Bypass",
            "-File", file("$goCoreDir/scripts/build-android.ps1").absolutePath,
        )
    } else {
        commandLine("bash", file("$goCoreDir/scripts/build-android.sh").absolutePath)
    }
}

androidComponents {
    onVariants { variant ->
        variant.sources.jniLibs?.addStaticSourceDirectory(astraglJniLibsDir.get().asFile.absolutePath)
        variant.sources.jniLibs?.addStaticSourceDirectory(goCoreJniLibsDir.get().asFile.absolutePath)
    }
}

// The generated folder is wired in as a static jniLibs source, so the merge tasks have to wait
// for the copy explicitly; otherwise they can run before prepareAstraGL and see nothing.
// go-core: the directory is also declared as an input so the merge re-runs when the .so changes.
tasks.matching { it.name.startsWith("merge") && it.name.contains("JniLibFolders") }.configureEach {
    dependsOn(prepareAstraGL)
    dependsOn(buildGoCore)
    inputs.dir(goCoreJniLibsDir).withPropertyName("goCoreJniLibs").optional()
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
        )
    }
}

buildKeys {
    string("OAUTH_CLIENT_ID", getKeyFromLocal("OAUTH_CLIENT_ID", ".oauth_client_id.txt", defaultOAuthClientID), true)
    string("LAUNCHER_NAME", launcherAPPName, true)
    string("LAUNCHER_IDENTIFIER", launcherName, true)
    string("LAUNCHER_SHORT_NAME", launcherShortName, true)
    string("URL_HOME", launcherUrl, true)
    string("CURSEFORGE_API", getKeyFromLocal("CURSEFORGE_API_KEY", ".curseforge_api.txt", defaultCurseForgeApiKey), true)
    string("BUILD_ARCH", projectArch)
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.nav3)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    debugImplementation(libs.androidx.ui.tooling)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.constraintlayout.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.webkit)
    implementation(libs.documentfile)
    implementation(libs.coil.compose)
    implementation(libs.coil.gif)
    implementation(libs.coil.svg)
    implementation(libs.coil.network.ktor3)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.material)
    implementation(libs.material.color.utilities)
    implementation(libs.materialKolor)
    implementation(libs.reorderable)
    implementation(libs.richtext.commonmark)
    implementation(libs.richtext.ui)
    implementation(libs.richtext.ui.material3)
    implementation(platform(libs.editor.bom))
    implementation(libs.editor)
    implementation(libs.editor.language.textmate)
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    //Project
    implementation(project(":LayerController"))
    implementation(project(":engine"))
    implementation(project(":ColorPicker"))
    implementation(project(":CardGrid"))
    implementation(project(":Terracotta"))
    implementation(project(":InputMap"))
    implementation(project(":Guide"))
    //Utils
    implementation(libs.bytehook)
    implementation(libs.gson)
    implementation(libs.commons.io)
    implementation(libs.commons.codec)
    implementation(libs.commons.compress)
    implementation(libs.xz)
    implementation(libs.zip4j)
    implementation(libs.okio)
    implementation(libs.okhttp)
    implementation(libs.ktor.http)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.minidns.hla)
    implementation(libs.toml4j)
    implementation(libs.maven.artifact)
    implementation(libs.mmkv)
    implementation(libs.fishnet)
    implementation(libs.process.phoenix)
    implementation(libs.lunarcalendar)
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.jar", "*.aar"))))
    //Safe
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.sqlcipher.android)
    ksp(libs.androidx.room.compiler)
    //Support
    implementation(libs.proxy.client.android)
    //Hilt
    implementation(libs.dagger.hilt.android)
    ksp(libs.dagger.hilt.android.compiler)
    implementation(libs.androidx.hilt.navigation.compose)
    //Test
    testImplementation(libs.junit)
    testImplementation(libs.mockwebserver3)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.ui.test.junit4)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
}


// Do not copy tables into test fixtures: test the production version/alias data.
val prepareGameTestResources by tasks.registering(Copy::class) {
    from("src/main/assets/game") {
        include("versions.txt", "version-alias.csv")
        into("assets/game")
    }
    into(layout.buildDirectory.dir("generated/gameTestResources"))
}
tasks.matching { it.name == "processDebugUnitTestJavaRes" || it.name == "processReleaseUnitTestJavaRes" }.configureEach {
    dependsOn(prepareGameTestResources)
}
