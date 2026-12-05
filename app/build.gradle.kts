import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    // Kotlin is compiled by AGP 9's built-in Kotlin support; no separate plugin needed.
}

// Release signing reads keystore.properties at the project root (never committed):
//   storeFile=C:/path/to/upload-keystore.jks
//   storePassword=...
//   keyAlias=upload
//   keyPassword=...
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

android {
    namespace = "com.himanshuvaza.statussaver"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.himanshuvaza.statussaver"
        minSdk = 24
        targetSdk = 36
        versionCode = 2
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Empty = read WhatsApp's real status folders. Only the "demo" build below sets it.
        buildConfigField("String", "DEMO_STATUS_DIR", "\"\"")
    }

    signingConfigs {
        if (keystoreProperties.containsKey("storeFile")) {
            create("release") {
                storeFile = file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // Unsigned release build if keystore.properties is missing (e.g. on another machine).
            signingConfig = signingConfigs.findByName("release")
            // Whole-app R8 (shrink + optimize + obfuscate). The template's partial `packageScope`
            // setting produced a release build that crashed on launch (IllegalAccessError).
            optimization {
                enable = true
            }
        }
        // Store screenshots only (play-store/PLAY_CONSOLE.md): installs next to the real app as
        // "Status Saver Demo", light theme, and reads statuses only from its own demo folder, never
        // from WhatsApp. Build with ./gradlew assembleDemo; never upload it.
        create("demo") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".demo"
            matchingFallbacks += listOf("debug")
            buildConfigField(
                "String", "DEMO_STATUS_DIR",
                "\"Android/media/com.himanshuvaza.statussaver.demo/Demo/.Statuses\"",
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.viewpager2)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}
