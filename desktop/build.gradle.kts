import org.jetbrains.compose.desktop.application.dsl.TargetFormat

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
dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:data"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(libs.okhttp)
    implementation(libs.coroutines.core)
    implementation(libs.coroutines.swing)
    testImplementation(libs.junit)
    testImplementation(libs.mockwebserver)
    testImplementation(compose.desktop.uiTestJUnit4)
}
tasks.test {
    // Where the UI test saves its screenshot, when set (for review only; nothing is compared).
    System.getProperty("desktop.screenshots")?.let { systemProperty("desktop.screenshots", it) }
}
compose.desktop {
    application {
        mainClass = "com.fireamun.iptv.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            // From suggestRuntimeModules, plus jdk.crypto.ec, which HTTPS playlists need but jdeps cannot see (it is a security provider).
            modules("java.instrument", "java.sql", "jdk.unsupported", "jdk.crypto.ec")
            packageName = "Amar Iptv"
            packageVersion = "0.13.0"
            vendor = "Amar Iptv"
            windows { menu = true; shortcut = true; perUserInstall = true }
        }
    }
}
