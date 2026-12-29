import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.net.URI
import java.security.MessageDigest
import javax.inject.Inject

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

/**
 * The commit the APK is built from and its date, for the About page: from podman-build-apk.sh
 * (the build container has no .git), else from git itself (a build on the computer).
 */
fun git(vararg args: String): String? = runCatching {
    val process = ProcessBuilder("git", *args).directory(rootDir).redirectErrorStream(true).start()
    process.inputStream.bufferedReader().readText().trim().takeIf { process.waitFor() == 0 && it.isNotEmpty() }
}.getOrNull()

val gitCommit = System.getenv("GIT_COMMIT")?.takeIf { it.isNotEmpty() }
    ?: git("rev-parse", "--short", "HEAD")?.let { if (git("status", "--porcelain") != null) "$it-dirty" else it }
    ?: "unknown"
val gitDate = System.getenv("GIT_DATE")?.takeIf { it.isNotEmpty() } ?: git("log", "-1", "--format=%cs").orEmpty()

/**
 * Yomitori's version is CHANGELOG.md's newest, its first "## X.Y.Z" heading, so the two can't differ.
 * Android's version code follows from it (1.2.3 is 1002003), so every new version installs over
 * the one before. The headings are checked as the app reads them (core's Changelog): versions
 * only, newest first.
 */
val versions = rootProject.file("CHANGELOG.md").readLines().filter { it.startsWith("## ") }.map { heading ->
    val numbers = Regex("""## (\d+)\.(\d+)\.(\d+)""").matchEntire(heading.trimEnd())?.groupValues?.drop(1)?.map(String::toInt)
    require(numbers != null && numbers[0] <= 2_000 && numbers[1] < 1_000 && numbers[2] < 1_000) {
        "CHANGELOG.md: \"$heading\" isn't a version, ## X.Y.Z (minor and patch under 1000)"
    }
    numbers[0] * 1_000_000 + numbers[1] * 1_000 + numbers[2] to heading.removePrefix("## ").trim()
}
require(versions.isNotEmpty()) { "CHANGELOG.md has no version (## X.Y.Z)" }
require(versions.zipWithNext().all { (newer, older) -> newer.first > older.first }) { "CHANGELOG.md: versions aren't newest first" }
val (yomitoriVersionCode, yomitoriVersionName) = versions.first()

/** Puts CHANGELOG.md in the APK's assets, for What's new */
abstract class ChangelogAsset : DefaultTask() {
    @get:InputFile
    abstract val changelog: RegularFileProperty

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun copy() {
        changelog.get().asFile.copyTo(output.get().file("CHANGELOG.md").asFile, overwrite = true)
    }
}

/**
 * Puts the licences' texts in the APK's assets, under licenses/, for About: Yomitori's own, the
 * libraries' (app/licenses) and those of the C++ it's built with (nativeSources).
 */
abstract class LicenseAssets : DefaultTask() {
    @get:InputFile
    abstract val gpl: RegularFileProperty

    @get:InputFile
    abstract val apache: RegularFileProperty

    @get:InputDirectory
    abstract val libraries: DirectoryProperty

    @get:InputDirectory
    abstract val native: DirectoryProperty

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun copy() {
        val out = output.get().dir("licenses").asFile
        out.deleteRecursively()
        gpl.get().asFile.copyTo(File(out, "Yomitori (GPL 3.0).txt"))
        apache.get().asFile.copyTo(File(out, "Apache License 2.0.txt"))
        libraries.get().asFile.listFiles()!!.forEach { it.copyTo(File(out, it.name)) }
        val sources = native.get().asFile
        for ((name, dir) in listOf(
            "slimt" to "slimt", "SentencePiece" to "slimt/3rd-party/sentencepiece", "ruy" to "slimt/3rd-party/ruy",
            "cpuinfo" to "slimt/3rd-party/ruy/third_party/cpuinfo", "llama.cpp" to "llama.cpp",
        )) {
            val from = File(sources, dir)
            if (!from.isDirectory) continue
            val license = checkNotNull(from.listFiles { file -> file.isFile && Regex("(LICEN[CS]E|COPYING)(\\.\\w+)?").matches(file.name) }!!.minByOrNull { it.name }) { "No licence in $dir" }
            license.copyTo(File(out, "$name.txt"))
        }
    }
}

/** Puts the OCR models the root build downloads (its ocrModels task) in the APK's assets, under ocr/ */
abstract class OcrAssets : DefaultTask() {
    @get:InputDirectory
    abstract val models: DirectoryProperty

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun copy() {
        models.get().asFile.copyRecursively(output.get().asFile, overwrite = true)
    }
}

/** Files the build downloads, checked against their SHA-256 and kept in Gradle's cache */
object Downloads {
    /** [url] as [file], downloaded unless [file] is already there as it should be */
    fun fetch(url: String, expected: String, file: File): File {
        if (file.isFile && hash(file) == expected) return file
        file.parentFile.mkdirs()
        val part = File(file.path + ".part")
        URI(url).toURL().openStream().use { input -> part.outputStream().use { input.copyTo(it) } }
        check(hash(part) == expected) { "$url: SHA-256 isn't $expected" }
        check(part.renameTo(file)) { "can't rename $part" }
        return file
    }

    private fun hash(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

/**
 * Whether the APK has llama.cpp, which runs LFM2, the better, slower translation: by default;
 * `./gradlew -Pyomitori.lfm2=false`, or `./podman-build-apk.sh --no-lfm2`, leaves it out, and LFM2
 * isn't offered then. The model itself is never in it: the app downloads it when asked to.
 */
val lfm2 = providers.gradleProperty("yomitori.lfm2").map(String::toBoolean).getOrElse(true)

/**
 * The sources of the translation's C++ (app/src/main/cpp): slimt, which runs Firefox's models, with
 * the libraries it builds with, and llama.cpp, which runs LFM2 ([lfm2]). Downloaded from GitHub at the
 * commits below, checked against their SHA-256 and kept in Gradle's cache, then unpacked, slimt's
 * libraries as its git submodules would be.
 */
abstract class NativeSources : DefaultTask() {
    /** Each archive's URL, its SHA-256 and the directory it goes in */
    @get:Input
    abstract val archives: ListProperty<Triple<String, String, String>>

    @get:Internal
    abstract val cache: DirectoryProperty

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @get:Inject
    abstract val files: FileSystemOperations

    @get:Inject
    abstract val archiveOperations: ArchiveOperations

    @TaskAction
    fun unpack() {
        val out = output.get().asFile
        files.delete { delete(out) }
        // slimt before its libraries, which go inside it
        for ((url, sha256, dir) in archives.get().sortedBy { it.third.length }) {
            val archive = Downloads.fetch(url, sha256, cache.get().file("$sha256.tar.gz").asFile)
            files.copy {
                from(archiveOperations.tarTree(archiveOperations.gzip(archive)))
                // GitHub's archives have everything in one directory, named after the repository and commit
                eachFile { relativePath = RelativePath(true, *relativePath.segments.drop(1).toTypedArray()) }
                includeEmptyDirs = false
                into(File(out, dir))
            }
        }
    }
}

val nativeSources = tasks.register<NativeSources>("nativeSources") {
    archives.set(
        listOf(
            // DavidVentura's slimt, which runs Firefox's newer models (two vocabularies, more layers)
            Triple("https://github.com/DavidVentura/slimt/archive/fdc0f98706b193bf17cb419f2fe08bf1d9913607.tar.gz", "b49c8d3b9fc2294cfbc0619e04334b381a017a14cd6c4cc2b92df88452811072", "slimt"),
            Triple("https://github.com/browsermt/sentencepiece/archive/8cbdf13794284c30877936f91c6f31e2c1d5aef7.tar.gz", "9886d4590faaae5f795ed2e4991f109d84ea3d18f84e7012adc70f969bbd7bf1", "slimt/3rd-party/sentencepiece"),
            Triple("https://github.com/google/ruy/archive/c04e5e52ae6b144f74ac032652e3c538bda15c9b.tar.gz", "b28e82104e1f13c4377ee8709a4f46aef84c2337a3e6b4928badf0fa1dfa2618", "slimt/3rd-party/ruy"),
            Triple("https://github.com/pytorch/cpuinfo/archive/082deffc80ce517f81dc2f3aebe6ba671fcd09c9.tar.gz", "4379348ec3127b37e854a0a66f85ea1d3c606e5f3a6dce235dc9c69ce663c026", "slimt/3rd-party/ruy/third_party/cpuinfo"),
        ) + (
            // llama.cpp's release b13171, for LFM2
            if (lfm2) listOf(Triple("https://github.com/ggml-org/llama.cpp/archive/refs/tags/b13171.tar.gz", "87436fb8d5c089eb4949cb6cc5374108dfb30617b9f57cf4f886295cc4133499", "llama.cpp")) else emptyList()
        ),
    )
    cache.set(File(gradle.gradleUserHomeDir, "caches/hiroi-native-sources"))
    output.set(layout.buildDirectory.dir("native-sources"))
}

/** `-Pyomitori.unsigned=true`: the release APK isn't signed (.github/workflows/release.yml) */
val unsigned = providers.gradleProperty("yomitori.unsigned").map(String::toBoolean).getOrElse(false)

/** Where Yomitori's updates come from, with a / at the end; another place only to try updating out */
val releases = providers.gradleProperty("yomitori.releases").getOrElse("https://github.com/niposch/yomitori/releases/")

/**
 * The versions of the lookup intent (docs/lookup-intent.md) Yomitori understands. The newest goes up
 * only when an app written for the one before would go wrong; the oldest when support for it ends.
 */
val lookUpVersion = 1
val lookUpMinVersion = 1

android {
    namespace = "de.niposch.yomitori"
    compileSdk = 35

    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        applicationId = "de.niposch.yomitori"
        minSdk = 30
        targetSdk = 35
        versionCode = yomitoriVersionCode
        versionName = yomitoriVersionName
        buildConfigField("String", "GIT_COMMIT", "\"$gitCommit\"")
        buildConfigField("String", "GIT_DATE", "\"$gitDate\"")
        buildConfigField("String", "RELEASES", "\"$releases\"")
        buildConfigField("int", "LOOKUP_VERSION", "$lookUpVersion")
        buildConfigField("int", "LOOKUP_MIN_VERSION", "$lookUpMinVersion")
        manifestPlaceholders["lookUpVersion"] = lookUpVersion
        manifestPlaceholders["lookUpMinVersion"] = lookUpMinVersion
        // What runs LFM2 in the APK (unless -Pyomitori.lfm2=false)
        buildConfigField("boolean", "LFM2", "$lfm2")
        // Kikitori builds these sources as a part of its own (docs/embedding.md)
        buildConfigField("boolean", "EMBEDDED", "false")
        // Instrumented tests (scripts/emulator.sh ocr-test): OCR on saved screens
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // ONNX Runtime and the translation (slimt, llama.cpp) come with native code; only phones
        // (arm64) and the emulator (x86_64).
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                val sources = layout.buildDirectory.dir("native-sources").get().asFile.absolutePath
                arguments += listOf("-DSLIMT_SOURCE_DIR=$sources/slimt", "-DLLAMA_SOURCE_DIR=$sources/llama.cpp", "-DYOMITORI_LFM2=${if (lfm2) "ON" else "OFF"}")
                // Only Yomitori's libraries, not SentencePiece's tools
                targets += listOf("yomitori_translation") + (if (lfm2) listOf("yomitori_llm") else emptyList())
            }
        }
    }

    ndkVersion = "28.0.13004108"

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Unsigned for the release workflow, which signs it in a job of its own. Else with the
            // debug key, to try it out: it doesn't install over a published one, nor the other way round.
            signingConfig = if (unsigned) null else signingConfigs.getByName("debug")
        }
        debug {
            // An app of its own, beside the published one, with its own data (src/debug: its name and colour)
            applicationIdSuffix = ".debug"
        }
    }

    // The saved screens core's tests read (core/src/test/resources/captures), for the OCR test on a phone
    sourceSets.getByName("androidTest").assets.srcDir(rootProject.file("core/src/test/resources"))

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

androidComponents {
    onVariants { variant ->
        val task = tasks.register<ChangelogAsset>("${variant.name}ChangelogAsset") {
            changelog.set(rootProject.layout.projectDirectory.file("CHANGELOG.md"))
        }
        variant.sources.assets?.addGeneratedSourceDirectory(task, ChangelogAsset::output)
        val ocr = tasks.register<OcrAssets>("${variant.name}OcrAssets") {
            dependsOn(":ocrModels")
            models.set(rootProject.layout.buildDirectory.dir("ocr-models"))
        }
        variant.sources.assets?.addGeneratedSourceDirectory(ocr, OcrAssets::output)
        val licenses = tasks.register<LicenseAssets>("${variant.name}LicenseAssets") {
            gpl.set(rootProject.layout.projectDirectory.file("LICENSE"))
            apache.set(rootProject.layout.projectDirectory.file("docs/LICENSE-APACHE-2.0.txt"))
            libraries.set(layout.projectDirectory.dir("licenses"))
            native.set(nativeSources.flatMap { it.output })
        }
        variant.sources.assets?.addGeneratedSourceDirectory(licenses, LicenseAssets::output)
    }
}

// CMake needs the sources before it configures
tasks.named("preBuild") { dependsOn(nativeSources) }

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":core"))
    // OCR and handwriting: PaddleOCR's models (in the assets, the root build.gradle.kts) run with ONNX Runtime.
    // Both open source (Apache-2.0, MIT).
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.32.0")
    // The camera page: CameraX (Apache-2.0), at the newest that builds with compileSdk 35. The page
    // is a plain Activity with a lifecycle of its own (LifecycleRegistry) for it.
    implementation("androidx.camera:camera-camera2:1.5.3")
    implementation("androidx.camera:camera-view:1.5.3")
    implementation("androidx.lifecycle:lifecycle-runtime:2.8.7")
    testImplementation("junit:junit:4.13.2")
    // android.jar only has stubs of org.json; unit tests need the real thing.
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
