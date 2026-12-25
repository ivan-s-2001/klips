import java.net.URI
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val engineVersion = "2026.12.12"
val engineSha256 = "64dc23fcd1838b1c085d20b4e60c63add7d8847f93348f58f28dc91ddf9a07cf"
val engineDirectory = layout.buildDirectory.dir("generated/engine")
// INTERNAL ARM64-only source-built candidate: old Maven binary runtime is absent.
val runtimeDirectory = file(System.getenv("KLIPS_SELFBUILT_RUNTIME_DIR")
    ?: layout.buildDirectory.dir("generated/selfbuilt-runtime").get().asFile)
val nativeHashes = mapOf(
    "libffmpeg.so" to "cbcc358ab11f6237bfaa44a39f70d0b0ad9e73c9cc6fc2227776cf692da55949",
    "libffmpeg.zip.so" to "bb454f3a9b25e9c49003324d74002bb117703f0522495721b2e760fb7aec0582",
    "libffprobe.so" to "42ebb3774441c725cbc517af9da079bad7a141fbc1cb2b8049bb3b88fdaa8a24",
    "libpython.so" to "58ba29cfc5a6d88281c07b2b480fb1d8cce1b78f280b002347f792cfd9cf5901",
    "libpython.zip.so" to "c3bfa80846da7baffab21f0a5904e98b25864fd7ff71f110352494dbfa8e6d34",
    "libqjs.so" to "a0fe160a8cd76eec34132f945664856e96687d701e3b1ff28dff44ea1fad13bc",
)
val verifyNativeRuntime = tasks.register("verifyNativeRuntime") {
    val directory = runtimeDirectory.resolve("jni/arm64-v8a")
    inputs.dir(directory)
    inputs.property("expectedHashes", nativeHashes)
    doLast {
        check(directory.isDirectory) { "Run the verified ARM64 source staging first." }
        val files = directory.listFiles()?.filter { it.isFile } ?: error("Missing ARM64 staging")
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
        check(runtimeDirectory.resolve("jni").listFiles()?.filter { it.isDirectory }?.map { it.name }?.toSet() == setOf("arm64-v8a"))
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
        ndk { abiFilters += listOf("arm64-v8a") }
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
        debug { applicationIdSuffix = ".arm64audit" }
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
