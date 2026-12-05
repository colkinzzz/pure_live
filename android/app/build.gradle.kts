import java.util.Properties

plugins {
    id("com.android.application")
    // START: FlutterFire Configuration
    id("com.google.gms.google-services") apply false
    // END: FlutterFire Configuration
    // AGP 9 provides Built-in Kotlin; the standalone Kotlin Gradle Plugin is no longer applied.
    id("dev.flutter.flutter-gradle-plugin")
}

val isCarBuild =
    providers.gradleProperty("car").orNull?.let { it != "0" && it != "false" }
        ?: project.hasProperty("car")

if (!isCarBuild) {
    apply(plugin = "com.google.gms.google-services")
}

// 加载签名配置
val keystorePropertiesFile = rootProject.file("key.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use(::load)
    }
}
val releaseStoreFile = keystoreProperties.getProperty("storeFile")?.let(::file)
val hasReleaseSigning = listOf("keyAlias", "keyPassword", "storePassword").all {
    !keystoreProperties.getProperty(it).isNullOrBlank()
} && releaseStoreFile?.isFile == true
val requireReleaseSigning =
    providers.gradleProperty("pureLive.requireReleaseSigning").orNull.toBoolean() ||
        providers.gradleProperty("pureLiveRequireReleaseSigning").orNull.toBoolean()
if (requireReleaseSigning && !hasReleaseSigning) {
    throw GradleException("Release signing is required but android/key.properties is incomplete.")
}

extensions.configure<com.android.build.api.dsl.ApplicationExtension> {
    namespace = "com.mystyle.purelive"
    buildFeatures {
        buildConfig = true
    }
    compileSdk = 37
    ndkVersion = flutter.ndkVersion
    lint {
        disable.add("NullSafeMutableLiveData")
        checkReleaseBuilds = true
        abortOnError = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging {
        dex {
            useLegacyPackaging = !isCarBuild
        }
        jniLibs {
            useLegacyPackaging = !isCarBuild
        }
    }
    defaultConfig {
        applicationId = "com.mystyle.purelive"
        // ffmpeg_kit_extended_flutter 0.6.2 ships native binaries with an
        // Android API 26 floor. Advertising an older app floor lets installs
        // succeed on devices where the recording engine cannot be loaded.
        // Zeekr SA8295 car builds raise the floor to Android 9 (API 28).
        minSdk = if (isCarBuild) 28 else 26
        multiDexEnabled = true
        targetSdk = 37
        versionCode = flutter.versionCode
        versionName = flutter.versionName
        manifestPlaceholders["appLabel"] = if (isCarBuild) "纯粹直播 Car" else "纯粹直播"
    }

    if (isCarBuild) {
        sourceSets {
            getByName("release") {
                manifest.srcFile("src/car/AndroidManifest.xml")
            }
            getByName("debug") {
                manifest.srcFile("src/car/AndroidManifest.xml")
            }
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
                storeFile = releaseStoreFile
                storePassword = keystoreProperties.getProperty("storePassword")
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
       release {
            if (isCarBuild) {
                applicationIdSuffix = ".car"
            }
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                logger.warn("Release key not configured; using the local debug key for a test-only formal-package build.")
                signingConfigs.getByName("debug")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                  getDefaultProguardFile("proguard-android-optimize.txt"),
                  file("proguard-rules.pro")
              )
        }
       debug {
            if (isCarBuild) {
                applicationIdSuffix = ".car"
            }
            isMinifyEnabled = false
            isShrinkResources = false
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

flutter {
    source = "../.."
}

// Flutter's build tasks currently use Project at execution time, while the
// aggregate assemble task captures live AGP Built-in Kotlin variant state.
// Keep Configuration Cache enabled for compatible Android tasks, but make
// every Flutter-owned task plus its aggregate entry explicit so Gradle discards
// them instead of failing or reusing incomplete state.
tasks.matching {
    it.name.contains("flutter", ignoreCase = true) || it.name.startsWith("assemble")
}.configureEach {
    notCompatibleWithConfigurationCache(
        "Flutter Gradle tasks are not yet compatible with AGP Built-in Kotlin state",
    )
}
