import java.net.URI
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val engineVersion = "2026.12.12"
val engineSha256 = "64dc23fcd1838b1c085d20b4e60c63add7d8847f93348f58f28dc91ddf9a07cf"
val engineDirectory = layout.buildDirectory.dir("generated/engine")
// INTERNAL x86_64-only source-built candidate: old Maven binary runtime is absent.
val runtimeDirectory = file(System.getenv("KLIPS_SELFBUILT_RUNTIME_DIR")
    ?: layout.buildDirectory.dir("generated/selfbuilt-runtime").get().asFile)
val nativeHashes = mapOf(
    "libffmpeg.so" to "b916dd389d6e8a47153a4af98466c9e9ceabc02d363be737ee40c982634fae4c",
    "libffmpeg.zip.so" to "b38b653b691546573a25f1b1621a4cc94d7cd8fbc4f157d4f151954f02780123",
    "libffprobe.so" to "dba4379f8fdfbd72529148848f5922c68f67107cf12bb7562364704378dfb777",
    "libpython.so" to "894dd7e4f8dcc47dd8e87b5d2696e0e6eb03d125683e8b81475682fb8f619e87",
    "libpython.zip.so" to "7a3d4458fbb945a13fe20ee5beab57e896a201f0f31f5680fed502a25a30d4bb",
    "libqjs.so" to "d295c3d13f5cbd17ac8de1a4e4352ac7099617e3cfa2706977a7c2ac7092b487",
)
val verifyNativeRuntime = tasks.register("verifyNativeRuntime") {
    val directory = runtimeDirectory.resolve("jni/x86_64")
    inputs.dir(directory)
    inputs.property("expectedHashes", nativeHashes)
    doLast {
        check(directory.isDirectory) { "Run the verified x86_64 source staging first." }
        val files = directory.listFiles()?.filter { it.isFile } ?: error("Missing x86_64 staging")
        check(files.map { it.name }.toSet() == nativeHashes.keys) { "Unexpected native runtime inventory" }
        files.forEach { artifact ->
            val md = MessageDigest.getInstance("SHA-256")
            artifact.inputStream().buffered().use { input ->
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    md.update(buffer, 0, count)
                }
            }
            val actual = md.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
            check(actual == nativeHashes[artifact.name]) { "Source-built native runtime SHA-256 mismatch: ${artifact.name}" }
        }
        check(runtimeDirectory.resolve("jni").listFiles()?.filter { it.isDirectory }?.map { it.name }?.toSet() == setOf("x86_64"))
    }
}
val licenseDirectory = layout.buildDirectory.dir("generated/license-assets")
val prepareLicenseAssets = tasks.register<Sync>("prepareLicenseAssets") {
    into(licenseDirectory)
    from(rootProject.file("LICENSE")) { into("licenses") }
    from(rootProject.file("THIRD_PARTY.md")) { into("licenses") }
    from(rootProject.file("licenses")) { into("licenses") }
}

val prepareEngine = tasks.register("prepareEngine") {
    inputs.property("version", engineVersion)
    inputs.property("sha256", engineSha256)
    outputs.dir(engineDirectory)
    doLast {
        val dest = engineDirectory.get().file("yt-dlp").asFile
        val tmp = dest.resolveSibling("yt-dlp.tmp")
        fun hash(file: java.io.File) = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        if (!dest.isFile || hash(dest) != engineSha256) {
            check(dest.parentFile.mkdirs() || dest.parentFile.isDirectory)
            var last: Exception? = null
            for (attempt in 1..3) {
                try {
                    tmp.delete()
                    val connection = URI("https://github.com/yt-dlp/yt-dlp/releases/download/$engineVersion/yt-dlp").toURL().openConnection()
                    connection.connectTimeout = 30_000
                    connection.readTimeout = 90_000
                    connection.getInputStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
                    check(hash(tmp) == engineSha256) { "Unexpected yt-dlp checksum" }
                    check(tmp.renameTo(dest))
                    last = null
                    break
                } catch (e: Exception) {
                    last = e
                    tmp.delete()
                    if (attempt < 3) Thread.sleep(attempt * 2000L)
                }
            }
            last?.let { throw it }
        }
    }
}

android {
    namespace = "app.falseheat.clips"
    if (System.getenv("KLIPS_TEST_RELEASE") == "true") testBuildType = "release"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "app.falseheat.clips"
        minSdk = 29
        targetSdk = 35
        versionCode = System.getenv("KLIPS_VERSION_CODE")?.toIntOrNull() ?: 1
        versionName = System.getenv("KLIPS_VERSION_NAME") ?: "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += listOf("x86_64") }
        buildConfigField("String", "ENGINE_SHA256", "\"$engineSha256\"")
        buildConfigField("String", "ENGINE_VERSION", "\"$engineVersion\"")
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging {
        jniLibs { useLegacyPackaging = true }
        resources.excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE", "META-INF/LICENSE.txt", "META-INF/NOTICE", "META-INF/NOTICE.txt", "META-INF/AL2.0", "META-INF/LGPL2.1")
    }
    sourceSets.getByName("main").jniLibs.directories.add(runtimeDirectory.resolve("jni").absolutePath)
    sourceSets.getByName("main").assets.directories.add(engineDirectory.get().asFile.absolutePath)
    sourceSets.getByName("main").assets.directories.add(licenseDirectory.get().asFile.absolutePath)
    buildTypes {
        debug { applicationIdSuffix = ".x86audit" }
        release { isMinifyEnabled = false }
    }
}
tasks.matching { it.name == "preBuild" || (it.name.startsWith("merge") && it.name.endsWith("Assets")) }.configureEach { dependsOn(prepareEngine, verifyNativeRuntime, prepareLicenseAssets) }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.11.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:core:1.7.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.11.01"))
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

// Per-variant exact runtime dependency license and notice assets.
apply(from = rootProject.file("gradle/runtime-notices.gradle"))
