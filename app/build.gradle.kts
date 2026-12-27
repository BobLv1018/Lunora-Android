import java.net.URI
import java.security.MessageDigest
import java.util.Properties
import java.util.zip.ZipFile

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("androidx.baselineprofile")
}

val lunoraUiChecks = providers.gradleProperty("lunoraUiChecks").orNull == "true"
if (lunoraUiChecks) {
    // Robolectric's FileDescriptor shadow uses the JVM descriptor for the native image decoder.
    tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
        jvmArgs("--add-opens=java.base/java.io=ALL-UNNAMED")
    }
}

fun String.asKotlinStringLiteral(): String = buildString {
    append('"')
    this@asKotlinStringLiteral.forEach { character ->
        when (character) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> append(character)
        }
    }
    append('"')
}

fun currentGitSha(): String {
    fun exec(vararg args: String): String = try {
        val process = ProcessBuilder(*args).redirectErrorStream(true).start()
        val result = process.inputStream.bufferedReader().use { it.readText().trim() }
        if (process.waitFor() == 0 && result.matches(Regex("[0-9a-fA-F]{40,64}"))) result else ""
    } catch (_: Throwable) {
        ""
    }
    return listOf("git", "rev-parse", "HEAD").let { exec(*it.toTypedArray()) }
        .ifBlank { "" }
        .take(40)
}

// ───────────────────────────────────────────────────────────────────────────
// ONNX Runtime
//
// Upstream publishes no Android artifact on GitHub Releases (the release
// assets only cover Linux/macOS/Windows), so the Android runtime is fetched
// as a pinned archive whose SHA-256 is verified before it is used. The build
// can be pointed at a GitHub release asset:
//
//   ./gradlew :app:assembleRelease \
//     -PmeloxOnnxRuntimeUrl="https://github.com/<owner>/<repo>/releases/download/<tag>/<file>" \
//     -PmeloxOnnxRuntimeSha256="<sha256>"
//
// The Java classes come from the archive while the native libraries are
// staged separately, so the reduced runtime produced by
// `app/onnxruntime/build-onnxruntime.sh` can replace the upstream ones.
// ───────────────────────────────────────────────────────────────────────────
val onnxRuntimeVersion = "1.31.0"
val onnxRuntimeAarUrl: String = (project.findProperty("meloxOnnxRuntimeUrl") as String?)
    ?: "https://repo1.maven.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/" +
        "$onnxRuntimeVersion/onnxruntime-android-$onnxRuntimeVersion.aar"
val onnxRuntimeAarSha256: String = (project.findProperty("meloxOnnxRuntimeSha256") as String?)
    ?: "72683787a80d0608a3121b967d8e1239aef48286826661c953211626690540a7"

val onnxRuntimeStageDir = layout.buildDirectory.dir("onnxruntime")
val onnxRuntimeClassesJar = onnxRuntimeStageDir.map { it.file("classes.jar") }
val onnxRuntimeJniLibsDir = layout.buildDirectory.dir("onnxruntime/jniLibs").get().asFile
val onnxRuntimeCacheDir = File(gradle.gradleUserHomeDir, "melox/onnxruntime")
val onnxRuntimePrebuiltDir = file("onnxruntime/prebuilt")

// UI targets choose a shell only. All targets retain the same app id, shared data and service.
val lunoraTarget = providers.gradleProperty("lunoraTarget").orNull?.trim()?.lowercase() ?: "auto"
val lunoraPackage = providers.gradleProperty("lunoraPackage").getOrElse("com.luna.music")
require(lunoraPackage in setOf("com.kugou.android", "com.luna.music")) { "Unknown Lunora package" }
require(lunoraTarget in setOf("auto", "mobile", "tv")) { "lunoraTarget must be auto, mobile or tv" }
val buildUniversalApk = providers.gradleProperty("lunoraUniversal").orNull?.toBooleanStrictOrNull() ?: true
val supportedLunoraAbis = listOf("arm64-v8a", "armeabi-v7a", "x86_64")
val lunoraAbis = providers.gradleProperty("lanyinSplits").orNull
    ?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct()
    .orEmpty().ifEmpty { supportedLunoraAbis }
require(lunoraAbis.all { it in supportedLunoraAbis }) {
    "Use a complete native runtime from " + supportedLunoraAbis.joinToString()
}

val downloadOnnxRuntime by tasks.registering {
    val targetAbis = lunoraAbis
    inputs.property("targetAbis", targetAbis)
    group = "build"
    description = "Downloads the ONNX Runtime Android archive and verifies its SHA-256."
    val url = onnxRuntimeAarUrl
    val sha256 = onnxRuntimeAarSha256
    val cacheDir = onnxRuntimeCacheDir
    val stageDir = onnxRuntimeStageDir
    val prebuilt = onnxRuntimePrebuiltDir
    inputs.property("url", url)
    inputs.property("sha256", sha256)
    // A locally built reduced runtime (app/onnxruntime/prebuilt/<abi>/*.so) may
    // appear after this task has already been cached. The file tree is
    // snapshotted when the task runs, so a new or replaced reduced library
    // invalidates the task and gets staged into the APK.
    inputs.files(fileTree(prebuilt) { include("**/*.so") })
    outputs.dir(stageDir)
    doLast {
        fun sha256Of(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(1 shl 16)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        val archive = File(cacheDir, "onnxruntime-android-$onnxRuntimeVersion.aar")
        if (!archive.isFile || sha256Of(archive) != sha256) {
            cacheDir.mkdirs()
            val part = File(cacheDir, "${archive.name}.part")
            URI(url).toURL().openStream().use { input ->
                part.outputStream().use { output -> input.copyTo(output) }
            }
            val actual = sha256Of(part)
            if (actual != sha256) {
                part.delete()
                throw GradleException("ONNX Runtime checksum mismatch: expected $sha256 but got $actual")
            }
            if (!part.renameTo(archive)) {
                part.copyTo(archive, overwrite = true)
                part.delete()
            }
        }

        val stage = stageDir.get().asFile
        stage.deleteRecursively()
        stage.mkdirs()
        ZipFile(archive).use { zip ->
            val classes = zip.getEntry("classes.jar")
                ?: throw GradleException("ONNX Runtime archive does not contain classes.jar")
            zip.getInputStream(classes).use { input ->
                File(stage, "classes.jar").outputStream().use { output -> input.copyTo(output) }
            }
            for (abi in targetAbis) {
                val target = File(stage, "jniLibs/$abi")
                target.mkdirs()
                for (name in listOf("libonnxruntime.so", "libonnxruntime4j_jni.so")) {
                    val entry = zip.getEntry("jni/$abi/$name") ?: continue
                    val reduced = File(prebuilt, "$abi/$name")
                    if (reduced.isFile) {
                        reduced.copyTo(File(target, name), overwrite = true)
                    } else {
                        zip.getInputStream(entry).use { input ->
                            File(target, name).outputStream().use { output -> input.copyTo(output) }
                        }
                    }
                }
            }
        }
    }
}

tasks.named("preBuild").configure { dependsOn(downloadOnnxRuntime) }

val serviceFields = Properties().apply {
    rootProject.file("service-fields.properties").inputStream().use { load(it) }
}
val distribution = providers.gradleProperty("lunoraDistribution").orNull == "true"
val localServices = Properties().apply {
    if (distribution) return@apply
    rootProject.file("secrets.properties").takeIf { it.isFile }?.inputStream()?.use { load(it) }
}

android {
    namespace = "com.lladlam.melox"
    compileSdk = 37

    // OpenJTalk G2P frontend (Japanese AutoSync). Sources are vendored under
    // app/src/main/cpp/third_party/open_jtalk (Modified BSD).
    ndkVersion = "29.0.14206865"

    // The universal APK is the primary artifact. Smaller per-ABI builds remain available.
    splits {
        abi {
            isEnable = !distribution
            reset()
            include(*lunoraAbis.toTypedArray())
            isUniversalApk = buildUniversalApk
        }
    }

    defaultConfig {
        // Keep the source namespace stable for JNI, resources and existing class names.
        applicationId = lunoraPackage
        resValue("string", "lunora_shortcut_package", lunoraPackage)
        buildConfigField("String", "LUNORA_TARGET", lunoraTarget.asKotlinStringLiteral())
        for (key in serviceFields.stringPropertyNames().sorted()) {
            if (!key.startsWith("INNERTUBE_")) {
                buildConfigField("String", key, localServices.getProperty(key, "").asKotlinStringLiteral())
            }
        }
        manifestPlaceholders["lunoraTvRequired"] = (lunoraTarget == "tv").toString()
        manifestPlaceholders["lunoraTouchRequired"] = (lunoraTarget == "mobile").toString()
        minSdk = 24
        targetSdk = 37
        versionCode = 149
        versionName = "0.10.35"
        testInstrumentationRunner = providers.gradleProperty("meloxTestInstrumentationRunner")
            .getOrElse("com.lladlam.melox.core.autosync.AutoSyncDeviceRunner")
        // ⚠ 不要在这里加 ndk.abiFilters：本工程用的是 splits.abi（见上方 splits 块），
        // 两者同时存在会被 AGP 判为 "Conflicting configuration"。
        // 也不要再用 `-Pandroid.injected.build.abi=...`：任何 android.injected.* 都会让
        // AGP 给产物加上 android:testOnly="true"，导致 INSTALL_FAILED_TEST_ONLY。
        // 要只出某一个 ABI，用 `-PlanyinSplits=arm64-v8a`（见下方 splits 块）。
        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=c++_shared")
            }
        }
        buildConfigField(
            "String",
            "SPOTIFY_CLIENT_ID",
            (if (distribution) "" else providers.gradleProperty("meloxSpotifyClientId").orNull.orEmpty()).asKotlinStringLiteral(),
        )
        buildConfigField(
            "String",
            "GIT_SHA",
            currentGitSha().asKotlinStringLiteral(),
        )
        // Window size and input mode drive layout in every build type.
    }

    androidResources {
        // Keep only the locales declared in res/xml/locales_config.xml. AndroidX
        // and Material ship dozens of unused translations; filtering them trims
        // resources.arsc and the per-locale configuration set.
        localeFilters += listOf("en", "zh-rCN", "zh-rTW", "ja", "tr")
    }

    // ── Release signing ─────────────────────────────────────────────────────
    // Resolution order (first hit wins) for each value:
    //   1. -PmeloxRelease*  or  $GRADLE_USER_HOME/gradle.properties
    //   2. Local, ignored keystore.properties. Never publish credentials or signing files.
    //
    // Use the original Lunora signing certificate when updating existing installs.
    // Android refuses to *update* an installed app whose new APK carries a
    // different key (INSTALL_FAILED_UPDATE_INCOMPATIBLE). Mixing a throwaway
    // debug key with a real release key — as this project used to — makes every
    // install fail until the old package is uninstalled. Never swap this key.
    val signingFile = providers.environmentVariable("LUNORA_SIGNING_CONFIG").orNull?.let { rootProject.file(it) }
        ?: rootProject.file("keystore.properties")
    val meloxKeystoreProperties = signingFile
        .takeIf { it.isFile }
        ?.let { file -> Properties().apply { file.inputStream().use { load(it) } } }

    fun meloxSigningValue(key: String): String? =
        providers.gradleProperty(key).orNull?.takeIf { it.isNotBlank() }
            ?: meloxKeystoreProperties?.getProperty(key)?.takeIf { it.isNotBlank() }

    val keystorePath = meloxSigningValue("meloxReleaseStoreFile")
    val keystorePassword = meloxSigningValue("meloxReleaseStorePassword")
    val keyAliasValue = meloxSigningValue("meloxReleaseKeyAlias")
    val keyPasswordValue = meloxSigningValue("meloxReleaseKeyPassword")
    val meloxReleaseSigning = if (
        keystorePath != null && keystorePassword != null && keyAliasValue != null && keyPasswordValue != null
    ) {
        signingConfigs.create("meloxRelease") {
            storeFile = File(keystorePath).let { if (it.isAbsolute) it else signingFile.parentFile.resolve(it) }
            storePassword = keystorePassword
            keyAlias = keyAliasValue
            keyPassword = keyPasswordValue
            // All supported Android versions (API 24+) understand v2 signing.
            enableV2Signing = true
            enableV3Signing = true
            enableV4Signing = false
        }
    } else null

    buildTypes {
        getByName("debug") {
            // Opt-in device build with the existing signing key and normal orientation.
            // Keep ordinary development builds debuggable.
            if (providers.gradleProperty("lanyinOptimizedInstall").orNull.toBoolean()) {
                isDebuggable = false
            }
            // Only use the local release key if explicitly requested.
            val samePackageAsRelease = providers.gradleProperty("meloxDebugSamePackage")
                .orNull?.toBoolean() == true
            if (samePackageAsRelease) {
                applicationIdSuffix = ""
                meloxReleaseSigning?.let { signingConfig = it }
            } else {
                applicationIdSuffix = ""
            }
        }

        create("debugPerf") {
            initWith(getByName("debug"))
            applicationIdSuffix = ""
            // ⚠ 核心开关：ART 恢复优化 + 手写 Baseline Profile 才会被真正用于 AOT。
            isDebuggable = false
            isMinifyEnabled = true
            // :baselineprofile（com.android.test）只暴露 dev / release 两种变体，
            // 新增的 debugPerf 必须声明回退，否则 baselineProfile 依赖解析直接失败。
            matchingFallbacks += listOf("dev", "debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }

        getByName("release") {
            meloxReleaseSigning?.let { signingConfig = it }

            // ── Package id ──────────────────────────────────────────────────
            // Lunora users upgrading in place need the same applicationId and key.
            // For a side-by-side test build pass
            // -PmeloxReleaseIdSuffix=.fork explicitly.
            val releaseIdSuffix = providers.gradleProperty("meloxReleaseIdSuffix").orNull.orEmpty()
            if (releaseIdSuffix.isNotBlank()) {
                applicationIdSuffix = releaseIdSuffix
            }

            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    buildFeatures {
        resValues = true
        compose = true
        prefab = System.getProperty("melox.prebuiltJniDir") == null
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    packaging {
        // Some AARs also ship x86 libraries. A partial ABI breaks installation on devices
        // whose preferred ABI then lacks our player or lyric JNI libraries.
        for (abi in (supportedLunoraAbis + "x86") - lunoraAbis.toSet()) {
            jniLibs.excludes += "lib/$abi/**"
        }
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        resources.excludes += "/google/protobuf/**"
        // Build-time profile source. ART consumes the compiled
        // assets/dexopt/baseline.prof; shipping the 1.3 MB text copy only
        // bloats the APK.
        resources.excludes += "/baseline-prof.txt"
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = lunoraUiChecks
    }

    // The bottom-chrome animation runs a per-frame Compose semantics diff
    // whenever a third-party accessibility service is bound. Device-driven
    // BaselineProfileGenerator is unusable on the target vivo (instrumentation
    // crashes, logcat blocked), so a hand-authored profile covering the
    // animation / recomposition / semantics / glass-shader hot path is
    // shipped instead. Regenerate with `tmp/gen_baseline_profile.py`.
    baselineProfile {
        saveInSrc = true
    }

    // Feed the authored profile into every variant that ships to a device.
    sourceSets {
        // Share the activity, but declare the TV feature and entry point together, only
        // in APKs that can actually dispatch to the living-room UI.
        if (lunoraTarget != "mobile") {
            listOf("debug", "debugPerf", "release").forEach { build ->
                getByName(build).manifest.srcFile("src/tv/AndroidManifest.xml")
            }
        }
        if (lunoraUiChecks) getByName("test").kotlin.srcDir("src/roboTest/kotlin")
        getByName("main") {
            resources.srcDir("src/main/baselineProfiles")
            // Translations live outside `res/` so a contributor can add one folder
            // per language without touching code or the default strings.
            // See `android/app/i18n/README.md`.
            res.srcDir("i18n")
            // ONNX Runtime native libraries, staged by the `downloadOnnxRuntime`
            // task (see the ONNX Runtime block at the top of this script).
            jniLibs.srcDir(onnxRuntimeJniLibsDir)
        }
    }

    // ── Never emit an unsigned release APK ──────────────────────────────────
    // Without a signing config AGP still reports success and writes
    // `app-release-unsigned.apk`, which can never be installed on any device.
    // That silent downgrade is exactly what made release installs fail.
    // Fail loudly and early instead, with instructions on how to supply the key.
    val meloxSigningHint = """
        Release build requested but no signing material is available.
        Provide one of the following:
          - android/keystore.properties (copy it plus the keystore/ directory to this machine)
          - -PmeloxReleaseStoreFile=... -PmeloxReleaseStorePassword=... -PmeloxReleaseKeyAlias=... -PmeloxReleaseKeyPassword=...
          - the same four keys in ${'$'}GRADLE_USER_HOME/gradle.properties
        Refusing to build an unsigned release APK.
    """.trimIndent()

    val meloxReleaseTaskRequested = gradle.startParameter.taskNames.any { task ->
        val name = task.substringAfterLast(':').lowercase()
        name.contains("release") || name == "build" || name == "bundle" ||
            name == "install" || name == "publish"
    }

    if (meloxReleaseSigning == null && meloxReleaseTaskRequested) {
        throw GradleException(meloxSigningHint)
    }

    // Belt and braces: the configure-time check above is skipped by tooling that
    // does not populate startParameter (notably IDE sync). Anchor a guard on the
    // release packaging tasks themselves.
    tasks.matching {
        it.name == "preReleaseBuild" || it.name == "assembleRelease" ||
            it.name == "bundleRelease" || it.name == "packageRelease"
    }.configureEach {
        doFirst {
            if (meloxReleaseSigning == null) throw GradleException(meloxSigningHint)
        }
    }
}

kotlin {
        compilerOptions {
            optIn.add("androidx.compose.material3.ExperimentalMaterial3Api")
        }
    }

dependencies {
    implementation("xyz.gianlu.librespot:librespot-lib:1.6.5")
    implementation(project(":innertube"))
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")

    // Optional official Apple MusicKit for Android AARs. Download them from
    // Apple Developer and place only these two files in app/libs/:
    // musickitauth-release-*.aar and mediaplayback-release-*.aar.
    // The app remains catalog-capable when the optional files are absent.
    implementation(fileTree("libs") {
        include("musickitauth-release-*.aar", "mediaplayback-release-*.aar")
    })

    val composeBom = platform("androidx.compose:compose-bom:2026.06.00")
    implementation(composeBom)

    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.window:window:1.5.0")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.navigation:navigation-compose:2.9.8")

    // Kyant0/AndroidLiquidGlass (Backdrop). The high-level MeloX controls in
    // ui/glass are adapted from the project's official LiquidButton and
    // LiquidBottomTabs examples while preserving MeloX's iOS geometry.
    implementation("io.github.kyant0:backdrop:2.0.0")
    implementation("io.github.kyant0:shapes:1.2.0")
    implementation("io.github.kyant0:capsule:2.1.3")
    // Sonify PageGradient / TrackBackdropGradient quantizer (material-color-utilities
    // Java port used by the upstream Sonify project). GPL-3.0-compatible dependency.
    implementation("me.tatarka.google.material:material-color-utilities:0.1.2")

    implementation("androidx.media3:media3-common:1.10.1")
    implementation("androidx.media3:media3-datasource:1.10.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.10.1")
    implementation("androidx.media3:media3-exoplayer:1.10.1")
    // Offline packaging supplies the same ABI-specific Oboe and C++ runtime with the JNI libs.
    if (System.getProperty("melox.prebuiltJniDir") == null) {
        implementation("com.google.oboe:oboe:1.9.3")
    }
    implementation("androidx.media3:media3-session:1.10.1")
    // Prebuilt Media3 FFmpeg audio decoder by Jellyfin (GPL-3.0); software FLAC fallback
    // for devices whose platform FLAC decoder is broken (QtiFlacDecoderWorkaround).
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.9.0+1")

    // AutoSync word-level lyric alignment. Inference is fully local (ONNX
    // Runtime on CPU); weights are supplied per language, never bundled here.
    // The runtime archive is fetched and checksum-verified by the
    // `downloadOnnxRuntime` task instead of being resolved as a Maven artifact.
    implementation(files(onnxRuntimeClassesJar).builtBy(downloadOnnxRuntime))

    implementation("io.coil-kt.coil3:coil-compose:3.5.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.5.0")
    implementation("com.squareup.okhttp3:okhttp:5.3.0")
    implementation("com.squareup.okhttp3:okhttp-dnsoverhttps:5.3.0")
    // LX Music-compatible user source scripts run in an isolated QuickJS context.
    implementation("wang.harlon.quickjs:wrapper-android:3.2.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.google.zxing:core:3.5.4")

    // External lyric integrations.
    implementation("io.github.proify.lyricon:provider:0.1.70")
    implementation("com.github.HChenX:SuperLyricApi:3.4")
    // HyperOS Focus / Super Island notification payload builder.
    implementation("com.xzakota.hyper.notification:focus-api:1.4")
    // bzip2 decoder for the BSDIFF40 incremental-update patches.
    implementation("org.apache.commons:commons-compress:1.27.1")

    if (lunoraUiChecks) testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")

    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    baselineProfile(project(":baselineprofile"))
}
