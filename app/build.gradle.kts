import java.net.URI
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val engineVersion = "2026.12.12"
val engineSha256 = "64dc23fcd1838b1c085d20b4e60c63add7d8847f93348f58f28dc91ddf9a07cf"
val engineDirectory = layout.buildDirectory.dir("generated/engine")
// The upstream binary runtime is pinned to the exact audited AAR bytes, not just Maven coordinates.
val auditedRuntime by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}
val nativeAarHashes = mapOf(
    "library-0.18.1.aar" to "579b5fb480892b1abc2b218c2089699d52759cc8d7ba256bf876453f0365faef",
    "ffmpeg-0.18.1.aar" to "0a87ffa6cf912b0fe76c1a99b9107f543ee2f247935fae2c71f0822eb7bc5f49",
)
val verifyNativeRuntime = tasks.register("verifyNativeRuntime") {
    inputs.files(auditedRuntime)
    inputs.property("expectedHashes", nativeAarHashes)
    doLast {
        val artifacts = auditedRuntime.files
        check(artifacts.map { it.name }.toSet() == nativeAarHashes.keys)
        artifacts.forEach { artifact ->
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
            check(actual == nativeAarHashes[artifact.name]) { "Audited Android native runtime SHA-256 mismatch: ${artifact.name}" }
        }
    }
}
// Opt-in native compatibility derivative. Unmodified default build still uses exact Maven AAR.
val ffmpeg16kAar = System.getenv("KLIPS_WEBP_16K_AAR")?.let { file(it) }
val verifyWebp16k = tasks.register<Exec>("verifyWebp16k") {
    dependsOn(verifyNativeRuntime)
    onlyIf { ffmpeg16kAar != null }
    ffmpeg16kAar?.let { inputs.file(it) }
    doFirst {
        val original = auditedRuntime.files.single { it.name == "ffmpeg-0.18.1.aar" }
        commandLine("python3", rootProject.file("scripts/repack-ffmpeg-16k.py").absolutePath,
            "--original", original.absolutePath, "--derived", requireNotNull(ffmpeg16kAar).absolutePath, "--verify-only")
    }
}
val licenseDirectory = layout.buildDirectory.dir("generated/license-assets")
val prepareLicenseAssets = tasks.register<Sync>("prepareLicenseAssets") {
    into(licenseDirectory)
    from(rootProject.file("LICENSE")) { into("licenses") }
    from(rootProject.file("THIRD_PARTY.md")) { into("licenses") }
    from(rootProject.file("licenses")) { into("licenses") }
    if (ffmpeg16kAar != null) from(rootProject.file("native/webp16k")) { into("licenses/webp16k") }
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
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
        buildConfigField("String", "ENGINE_SHA256", "\"$engineSha256\"")
        buildConfigField("String", "ENGINE_VERSION", "\"$engineVersion\"")
        buildConfigField("boolean", "FFMPEG_WEBP_16K", (ffmpeg16kAar != null).toString())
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
    sourceSets.getByName("main").assets.directories.add(engineDirectory.get().asFile.absolutePath)
    sourceSets.getByName("main").assets.directories.add(licenseDirectory.get().asFile.absolutePath)
    buildTypes {
        debug { applicationIdSuffix = ".debug" }
        release { isMinifyEnabled = false }
    }
}
tasks.matching { it.name == "preBuild" || (it.name.startsWith("merge") && it.name.endsWith("Assets")) }.configureEach { dependsOn(prepareEngine, verifyNativeRuntime, verifyWebp16k, prepareLicenseAssets) }

dependencies {
    add(auditedRuntime.name, "io.github.junkfood02.youtubedl-android:library:0.18.1@aar")
    add(auditedRuntime.name, "io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1@aar")
    implementation(platform("androidx.compose:compose-bom:2026.11.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
    if (ffmpeg16kAar != null) {
        implementation(files(ffmpeg16kAar))
        // Original Maven ffmpeg POM deps are also present in library 0.18.1; keep explicitly.
        implementation("io.github.junkfood02.youtubedl-android:common:0.18.1")
        implementation("commons-io:commons-io:2.5")
        implementation("androidx.appcompat:appcompat:1.4.2")
    } else implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:core:1.7.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.11.01"))
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
