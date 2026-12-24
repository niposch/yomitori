import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Everything that doesn't need Android: dictionaries, lookups, Japanese, the results' HTML, Anki
// card formatting. Plain Kotlin on the JVM, so the app (and any later desktop app) shares it.
plugins {
    id("org.jetbrains.kotlin.jvm")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

// Programs for the computer, never in the app: ImportDictionaries (scripts/emulator.sh)
val tools by sourceSets.creating {
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
}

dependencies {
    // Android has org.json built in, so core only compiles against it; whoever runs core elsewhere
    // brings an org.json of their own. This org.json has a few methods Android's lacks
    // (JSONArray isn't Iterable on Android, for one): stick to the ones Android documents.
    compileOnly("org.json:json:20240303")
    // Splits sentences into words for the grammar pointed out (Apache-2.0); its dictionary is
    // downloaded in the app (GrammarData) and for the tests (:sudachiDictionary)
    implementation("com.worksap.nlp:sudachi:0.7.5")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    // PaddleOcr's tests run its models as the app does, with ONNX Runtime (here the JVM's), on
    // saved screens' screenshots (WebP, which the JVM can't read by itself)
    testImplementation("com.microsoft.onnxruntime:onnxruntime:1.32.0")
    testImplementation("com.twelvemonkeys.imageio:imageio-webp:3.12.0")
    "toolsImplementation"("org.json:json:20240303")
}

// What's said of each language's grammar, which GrammarFiles reads
tasks.processResources {
    from(rootProject.layout.projectDirectory.dir("grammar")) {
        include("*.md")
        exclude("README.md")
        into("de/niposch/yomitori/grammar")
    }
}

// Imports dictionaries as the app would, for the emulator (scripts/emulator.sh):
// -Pout=<empty folder> -Pdictionaries=<file listing the zips, a path a line, in their order>
tasks.register<JavaExec>("importDictionaries") {
    classpath = tools.runtimeClasspath
    mainClass.set("de.niposch.yomitori.tools.ImportDictionariesKt")
    maxHeapSize = "4g"
    val out = providers.gradleProperty("out")
    val list = providers.gradleProperty("dictionaries")
    argumentProviders.add(CommandLineArgumentProvider {
        listOf(out.get()) + file(list.get()).readLines().filter { it.isNotBlank() }
    })
}

// Looks words up in a language's dictionaries as the app would (LookUpWords says what the arguments are):
// -Pkept=<folder> -Pzips=<folder> -Pcases=<file>
tasks.register<JavaExec>("lookUpWords") {
    classpath = tools.runtimeClasspath
    mainClass.set("de.niposch.yomitori.tools.LookUpWordsKt")
    maxHeapSize = "4g"
    val given = listOf("kept", "zips", "cases").map { providers.gradleProperty(it) }
    val frequencies = rootProject.layout.projectDirectory.dir("app/src/main/assets/frequency").asFile.path
    argumentProviders.add(CommandLineArgumentProvider { listOf(given[0].get(), given[1].get(), frequencies, given[2].get()) })
}

// The OCR models (the root build.gradle.kts), for PaddleOcrModelsTest
tasks.test {
    dependsOn(":ocrModels", ":sudachiDictionary")
    systemProperty("yomitori.sudachi", rootProject.layout.buildDirectory.file("sudachi/system_small.dic").get().asFile.absolutePath)
    systemProperty("yomitori.ocrModels", rootProject.layout.buildDirectory.dir("ocr-models/ocr").get().asFile.absolutePath)
    // The models and the screenshots they read take more than Gradle's default 512 MB
    maxHeapSize = "2g"
}
