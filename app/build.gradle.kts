plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
}

val semverRegex = Regex("""^v?(\d+)\.(\d+)(?:\.(\d+))?(?:-[A-Za-z0-9._-]+)?$""")
val rawVersionTag = (project.findProperty("anyshotVersionName") as? String)
  ?: System.getenv("GITHUB_REF_NAME")?.takeIf { semverRegex.matches(it) }
  ?: "3.0.0"
val resolvedVersionName = rawVersionTag.removePrefix("v").ifBlank { "3.0.0" }
val resolvedVersionCode = (project.findProperty("anyshotVersionCode") as? String)?.toIntOrNull()
  ?: run {
    val parts = resolvedVersionName.substringBefore("-").split(".").mapNotNull { it.toIntOrNull() }
    val major = parts.getOrElse(0) { 3 }.coerceAtLeast(3)
    val minor = parts.getOrElse(1) { 0 }
    val patch = parts.getOrElse(2) { 0 }
    // Strictly monotonic >= 30000 (above legacy Kotlin v2.1.x = 20100)
    (major * 10000 + minor * 100 + patch).coerceAtLeast(30000)
  }

android {
  namespace = "com.anyshot.app"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.anyshot.app"
    minSdk = 24
    targetSdk = 36
    versionCode = resolvedVersionCode
    versionName = resolvedVersionName

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    ndk {
      abiFilters += listOf("arm64-v8a", "armeabi-v7a")
    }
  }

  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/anyshot-release.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = System.getenv("KEY_ALIAS") ?: "upload"
      keyPassword = System.getenv("KEY_PASSWORD") ?: System.getenv("STORE_PASSWORD")
      enableV1Signing = false
      enableV2Signing = true
      enableV3Signing = true
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isDebuggable = false
      isCrunchPngs = false
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Distinct suffix so debug APKs never collide with your installed release APK
      applicationIdSuffix = ".debug"
      versionNameSuffix = "-debug"
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  flavorDimensions += "edition"
  productFlavors {
    create("standard") {
      dimension = "edition"
      isDefault = true
      buildConfigField("boolean", "HAS_POWER_TOOLS", "false")
      buildConfigField("String", "EDITION_LABEL", "\"Standard\"")
    }
    create("power") {
      dimension = "edition"
      buildConfigField("boolean", "HAS_POWER_TOOLS", "true")
      buildConfigField("String", "EDITION_LABEL", "\"Power\"")
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions {
    unitTests {
      isIncludeAndroidResources = true
      all { test ->
        val cachedSdkDir = file("/home/appuser/.m2/repository/org/robolectric/android-all-instrumented/16-robolectric-13921718-i7")
        if (cachedSdkDir.isDirectory) {
          test.systemProperty("robolectric.offline", "true")
          test.systemProperty("robolectric.dependency.dir", cachedSdkDir.absolutePath)
        }
      }
    }
  }
}

// Fail fast if a release APK is built without a real persistent signing keystore (Gradle 9 config-cache safe)
val releaseKeystoreFile = file(System.getenv("KEYSTORE_PATH") ?: "${rootDir}/anyshot-release.jks")
val releaseStorePassword = System.getenv("STORE_PASSWORD") ?: ""
tasks.configureEach {
  if ((name.startsWith("assemble") || name.startsWith("bundle")) && name.endsWith("Release")) {
    val ksFile = releaseKeystoreFile
    val storePass = releaseStorePassword
    doFirst {
      if (storePass.isBlank() || !ksFile.exists()) {
        throw GradleException(
          "Missing persistent release keystore (${ksFile.absolutePath}) or STORE_PASSWORD. " +
          "Run ./scripts/generate-release-keystore.sh once and set KEYSTORE_PATH & STORE_PASSWORD so future APK updates never mismatch."
        )
      }
    }
  }
}

dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.androidx.exifinterface)
  implementation(libs.androidx.biometric)
  implementation(libs.androidx.dynamicanimation)
  implementation(libs.coil.compose)
  "powerCompileOnly"(project(":xposed-stub"))
  "powerImplementation"(libs.shizuku.api)
  "powerImplementation"(libs.shizuku.provider)
  implementation(libs.play.services.mlkit.text.recognition)
  implementation(libs.play.services.mlkit.barcode.scanning)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)

  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)

  debugImplementation(libs.androidx.compose.ui.tooling)
  "ksp"(libs.androidx.room.compiler)
}
