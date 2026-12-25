import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

// Windows preview: the shared playlist code (core:model, core:data) running in a Compose Desktop window.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.compose.multiplatform)
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
// The Android app's design, compiled here from the same files: colours, icons, controls and Material theme. What they
// need from the platform (fonts, the light or dark choice) is in this module's core/designsystem/CinemaPlatform.kt.
sourceSets.main { kotlin.srcDirs("../core/designsystem/src/shared/kotlin", "../ui/mobile/src/shared/kotlin") }
tasks.processResources { from("../core/designsystem/src/main/res/font") { into("font") } }

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:data"))
    // The phone remote: the same TLS protocol as the Android TV app, with this PC in the TV's place.
    implementation(project(":core:remote"))
    // Draws the pairing QR code (the Android app gets the same library through zxing-android-embedded).
    implementation(libs.zxing.core)
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(libs.okhttp)
    implementation(libs.coroutines.core)
    implementation(libs.coroutines.swing)
    // Channel logos and posters, with the same loader as the Android app.
    implementation(libs.coil.compose)
    implementation(libs.coil.network)
    // JNA (Apache 2.0) calls libVLC (LGPL 2.1) directly; vlcj is GPL 3, so it is not used. The installer
    // bundles VLC 3 (see bundleVlc below).
    implementation(libs.jna)
    testImplementation(libs.junit)
    testImplementation(libs.mockwebserver)
    testImplementation(compose.desktop.uiTestJUnit4)
}

// VLC 3 for Windows, bundled with the installer (owner decision, 3 December 2026). The official VideoLAN build is
// pinned by version and SHA-256, and only the parts playback needs are kept: no VLC interface, visualisations,
// encoders, streaming output, discs or capture devices.
val vlcVersion = "3.0.24"
val vlcZipUrl = "https://download.videolan.org/pub/videolan/vlc/$vlcVersion/win64/vlc-$vlcVersion-win64.zip"
val vlcZipSha256 = "fcf30850371ad10c9373cc4f0f4501e7dee49e3e9ae9f20c72fb2661a1ca6323"
val vlcZip = File(gradle.gradleUserHomeDir, "caches/amar-iptv/vlc-$vlcVersion-win64.zip")
val vlcLeftOut = listOf(
    "gui/**", "visualization/**", "lua/**", "control/**", "services_discovery/**", "video_splitter/**",
    "access_output/**", "stream_out/**", "mux/**",
    "codec/libx264_plugin.dll", "codec/libx26410b_plugin.dll", "codec/libx265_plugin.dll", "codec/libtwolame_plugin.dll",
    "access/libvnc_plugin.dll", "access/libdcp_plugin.dll", "access/liblibbluray_plugin.dll", "access/libbluray-*.jar",
    "access/libcdda_plugin.dll", "access/libdshow_plugin.dll", "access/libdtv_plugin.dll", "access/libdvdnav_plugin.dll",
    "access/libdvdread_plugin.dll", "access/libvcd_plugin.dll", "access/libvdr_plugin.dll",
    "misc/libaudioscrobbler_plugin.dll", "misc/libfingerprinter_plugin.dll", "misc/libaddons*_plugin.dll",
    "video_output/libcaca_plugin.dll", "video_output/libflaschen_plugin.dll",
)
/** Where the trimmed VLC goes; Compose adds `<root>/windows` to the app's resources folder. */
val vlcResources = layout.buildDirectory.dir("vlc-resources")
val vlcBundleDir = vlcResources.map { it.dir("windows/vlc") }
val isWindows = System.getProperty("os.name").orEmpty().startsWith("Windows")

fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(1 shl 16)
        while (true) { val read = input.read(buffer); if (read < 0) break; digest.update(buffer, 0, read) }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

val downloadVlc = tasks.register("downloadVlc") {
    description = "Downloads the pinned VLC $vlcVersion Windows build into the Gradle cache and checks its SHA-256."
    inputs.property("sha256", vlcZipSha256)
    outputs.file(vlcZip)
    outputs.upToDateWhen { vlcZip.isFile && sha256(vlcZip) == vlcZipSha256 }
    doLast {
        if (vlcZip.isFile && sha256(vlcZip) == vlcZipSha256) return@doLast
        vlcZip.parentFile.mkdirs()
        val part = File(vlcZip.path + ".part")
        val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build()
        var failure: Exception? = null
        for (attempt in 1..4) {
            try {
                val response = client.send(HttpRequest.newBuilder(URI(vlcZipUrl)).build(), HttpResponse.BodyHandlers.ofFile(part.toPath()))
                if (response.statusCode() != 200) throw IOException("HTTP ${response.statusCode()} from $vlcZipUrl")
                val actual = sha256(part)
                if (actual != vlcZipSha256) { part.delete(); throw GradleException("The VLC download has SHA-256 $actual, not $vlcZipSha256.") }
                Files.move(part.toPath(), vlcZip.toPath(), StandardCopyOption.REPLACE_EXISTING)
                return@doLast
            } catch (error: IOException) {
                failure = error
                logger.warn("VLC download attempt $attempt failed: ${error.message}")
                Thread.sleep(attempt * 5_000L)
            }
        }
        throw GradleException("Could not download VLC $vlcVersion.", failure)
    }
}

val bundleVlc = tasks.register<Sync>("bundleVlc") {
    description = "Puts the trimmed VLC $vlcVersion and its licence notices where the installer picks them up."
    dependsOn(downloadVlc)
    from(zipTree(vlcZip)) {
        val root = "vlc-$vlcVersion"
        include("$root/libvlc.dll", "$root/libvlccore.dll", "$root/COPYING.txt", "$root/AUTHORS.txt", "$root/plugins/**")
        exclude(vlcLeftOut.map { "$root/plugins/$it" })
        eachFile { relativePath = RelativePath(true, *relativePath.segments.drop(1).toTypedArray()) }
    }
    from("vlc") { include("NOTICE.txt", "COPYING.LIB.txt") }
    includeEmptyDirs = false
    into(vlcBundleDir)
}

/** Licence texts for the other parts of the app (the Open-source notices dialog lists them). */
val bundleLicences = tasks.register<Sync>("bundleLicences") {
    from("licences")
    from("../core/designsystem/licenses")
    into(vlcResources.map { it.dir("common/licences") })
}

// The Android instrumentation fixtures (owned synthetic media) double as desktop playback fixtures.
sourceSets.test { resources.srcDir("../app/src/androidTest/assets") }
tasks.test {
    // Where the UI test saves its screenshot, when set (for review only; nothing is compared).
    System.getProperty("desktop.screenshots")?.let { systemProperty("desktop.screenshots", it) }
    // Opt-in real-window playback check (PlayerWindowTest); needs a visible desktop and VLC.
    System.getProperty("desktop.window")?.let { systemProperty("desktop.window", it) }
    // Announces a test record on the real home network (RemoteAnnouncerTest).
    System.getProperty("desktop.mdns")?.let { systemProperty("desktop.mdns", it) }
    // On Windows the tests play through the same trimmed VLC that the installer bundles.
    if (isWindows) {
        dependsOn(bundleVlc)
        systemProperty("amar.vlc.dir", vlcBundleDir.get().asFile.absolutePath)
    }
}
// The Windows app carries the Android app's version (versionName), so one release tag names both. The installer needs
// plain numbers (MAJOR.MINOR.BUILD); a higher one installs over the one before.
val appVersion: String = Regex("""versionName = "([0-9]+\.[0-9]+\.[0-9]+)"""")
    .find(rootProject.file("app/build.gradle.kts").readText())?.groupValues?.get(1)
    ?: error("No versionName in app/build.gradle.kts")
compose.desktop {
    application {
        mainClass = "com.fireamun.iptv.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            // From suggestRuntimeModules, plus two that jdeps cannot see: jdk.crypto.ec, which HTTPS playlists need (it is a
            // security provider), and jdk.localedata, for dates and language names in Arabic.
            modules("java.instrument", "java.sql", "jdk.unsupported", "jdk.crypto.ec", "jdk.localedata")
            packageName = "Amar Iptv"
            packageVersion = appVersion
            vendor = "Amar Iptv"
            windows { menu = true; shortcut = true; perUserInstall = true; iconFile.set(file("icon/amar-iptv.ico")) }
            appResourcesRootDir.set(vlcResources)
        }
    }
}
// The Microsoft Store package (MSIX): the same app folder as the installer, with a package manifest and logos. The
// Store signs it. Its identity comes from Partner Center (Product identity) through -Pamar.msix.name,
// -Pamar.msix.publisher and -Pamar.msix.publisherName; without them the package gets a test identity, which the Store
// would refuse. MSIX versions have four parts, and the Store needs the last to be 0.
val msixName = providers.gradleProperty("amar.msix.name").orElse("AmarIptv.Test")
val msixPublisher = providers.gradleProperty("amar.msix.publisher").orElse("CN=Amar Iptv Test")
val msixPublisherName = providers.gradleProperty("amar.msix.publisherName").orElse("Amar Iptv")
val msixLayout = layout.buildDirectory.dir("msix/layout")
val msixFile = layout.buildDirectory.file("compose/binaries/main/msix/amar-iptv-$appVersion.msix")

/** A tool from the newest Windows 10/11 SDK, or the file the variable of its name (MAKEAPPX, MAKEPRI) gives. */
fun sdkTool(name: String): File {
    System.getenv(name.uppercase())?.let { return File(it) }
    val kits = File(System.getenv("ProgramFiles(x86)") ?: "C:/Program Files (x86)", "Windows Kits/10/bin")
    return kits.listFiles().orEmpty().filter { it.name.startsWith("10.") }.sortedByDescending { it.name }
        .map { File(it, "x64/$name.exe") }.firstOrNull { it.isFile }
        ?: throw GradleException("$name.exe not found: install the Windows SDK or set ${name.uppercase()}.")
}

fun runSdkTool(name: String, vararg arguments: String) {
    val process = ProcessBuilder(sdkTool(name).path, *arguments).redirectErrorStream(true).start()
    val log = process.inputStream.bufferedReader().readText()
    if (process.waitFor() != 0) throw GradleException("$name failed:\n$log")
}

val packageMsix = tasks.register("packageMsix") {
    group = "compose desktop"
    description = "Builds the Microsoft Store package (MSIX) from the app folder."
    dependsOn("createDistributable")
    val image = layout.buildDirectory.dir("compose/binaries/main/app/Amar Iptv")
    inputs.dir(image)
    inputs.dir("msix")
    inputs.property("identity", msixName.zip(msixPublisher) { name, publisher -> "$name|$publisher" }.zip(msixPublisherName) { a, b -> "$a|$b" })
    outputs.file(msixFile)
    doLast {
        val target = msixLayout.get().asFile
        target.deleteRecursively()
        copy { from(image); into(target) }
        copy { from("msix/Assets"); into(File(target, "Assets")) }
        val escape = { text: String -> text.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;") }
        File(target, "AppxManifest.xml").writeText(file("msix/AppxManifest.xml").readText()
            .replace("@NAME@", escape(msixName.get())).replace("@PUBLISHER@", escape(msixPublisher.get()))
            .replace("@PUBLISHER_DISPLAY_NAME@", escape(msixPublisherName.get())).replace("@VERSION@", "$appVersion.0"))
        // Windows finds the unplated taskbar icons only through this index; without it, it draws the plain logo on a
        // square of the accent colour. Only the logos are indexed, not the app's own files.
        val indexed = layout.buildDirectory.dir("msix/indexed").get().asFile
        indexed.deleteRecursively()
        copy { from("msix/Assets"); into(File(indexed, "Assets")) }
        runSdkTool("makepri", "new", "/o", "/pr", indexed.path, "/cf", file("msix/priconfig.xml").path, "/mn", File(target, "AppxManifest.xml").path, "/of", File(target, "resources.pri").path)
        val output = msixFile.get().asFile
        output.parentFile.mkdirs()
        output.delete()
        runSdkTool("makeappx", "pack", "/o", "/d", target.path, "/p", output.path)
        logger.lifecycle("Microsoft Store package: ${output.path}")
    }
}

tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(bundleLicences); if (isWindows) dependsOn(bundleVlc) }

// jdk.localedata holds every language Java knows, about 10 MB; the app needs the two it speaks.
tasks.withType<org.jetbrains.compose.desktop.application.tasks.AbstractJLinkTask>().configureEach {
    freeArgs.addAll("--include-locales=ar,en")
}
