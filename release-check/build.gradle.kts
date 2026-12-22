plugins { alias(libs.plugins.android.test) }

// Drives the app as Google Play users get it: shrunk by R8, from outside, in a process of its own.
// The other device tests run against the unshrunk debug app and cannot see what R8 breaks.
android {
    namespace = "com.fireamun.iptv.releasecheck"
    compileSdk = 36
    defaultConfig {
        minSdk = 28
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    targetProjectPath = ":app"
    experimentalProperties["android.experimental.self-instrumenting"] = true
    buildTypes {
        create("minified") {
            isDebuggable = true
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }
    sourceSets.getByName("main").assets.directories.add("../app/src/androidTest/assets")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
androidComponents { beforeVariants(selector().all()) { it.enable = it.buildType == "minified" } }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":core:remote"))
    implementation(libs.test.runner)
    implementation(libs.test.junit)
    implementation(libs.uiautomator)
    implementation(libs.mockwebserver)
    implementation(libs.coroutines.core)
}
