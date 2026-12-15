plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "nl.eosfrontier.beacon"
    compileSdk {
        // Compose 1.13 asks for 37.1 or later.
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "nl.eosfrontier.beacon"
        // Matches the Band 11 Active's Android 8 minimum.
        minSdk = 26
        // Not 37: Android 17's background audio hardening mutes an app targeting 37 that plays sound
        // from the background unless its foreground service has while-in-use, which Android only
        // grants when the service starts while the app is on screen. After a phone restart, an app
        // update or Android restarting the service, Beacon's sounds were muted until the app was
        // opened. Targeting 36, Android 17 only asks for a foreground service, which the app always
        // runs. https://developer.android.com/about/versions/17/changes/bg-audio (NOTES.md, Sound).
        targetSdk = 36
        versionCode = 12
        versionName = "0.2.7"

        // Eos Frontier's live Beacon and Watchtower's IC date. Build settings, so a build can leave them out.
        buildConfigField("String", "DEFAULT_SERVER_URL", "\"https://beacon.eosfrontier.space\"")
        buildConfigField("String", "WATCHTOWER_TIME_URL", "\"https://api.eosfrontier.space/watchtower/time\"")
        // The "new version" banner asks GitHub's latest-release API of the app's own repo. An empty
        // string turns the check off: then nothing goes over the network.
        buildConfigField("String", "UPDATE_CHECK_URL", "\"https://api.github.com/repos/eosfrontier/eos-beacon-app/releases/latest\"")
    }

    // Release signing comes from the environment, so the key never sits in the repo: GitHub's release
    // workflow sets these from the repo secrets (NOTES.md, Releasing). Without them a release build
    // comes out unsigned (app-release-unsigned.apk), which still shows that it builds.
    val releaseKeystore = providers.environmentVariable("BEACON_KEYSTORE_FILE").orNull.orEmpty()
    signingConfigs {
        if (releaseKeystore.isNotEmpty()) {
            create("release") {
                val password = providers.environmentVariable("BEACON_KEYSTORE_PASSWORD").orNull
                storeFile = file(releaseKeystore)
                storePassword = password
                keyAlias = providers.environmentVariable("BEACON_KEY_ALIAS").orNull ?: "beacon"
                // A PKCS12 key store has one password for the store and the key.
                keyPassword = providers.environmentVariable("BEACON_KEY_PASSWORD").orNull ?: password
            }
        }
    }

    buildTypes {
        release {
            if (releaseKeystore.isNotEmpty()) {
                signingConfig = signingConfigs.getByName("release")
            }

            // R8 shrinks the code to a quarter; the minified build also passed Play Protect's cloud
            // scan when the debug build didn't (see NOTES.md, Play Protect).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // Checks a build against Play Protect's cloud scan: the debug build under another id
        // ("Beacon scan test", src/scantest/), so it installs next to the real app. Install it from the
        // phone's Files app (adb install skips the cloud scan) and read the verdict with adb logcat.
        // How, and why it matters: NOTES.md, Play Protect.
        create("scantest") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".scantest"
            versionNameSuffix = "-scantest"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    lint {
        // targetSdk stays at 36 on purpose (see defaultConfig).
        disable += "OldTargetApi"
    }

    testOptions {
        // Local unit tests only touch plain Kotlin; Android calls return defaults instead of throwing.
        unitTests.isReturnDefaultValues = true
        unitTests.all {
            // BeaconApiTest runs against a Beacon only when given one: -PbeaconTestUrl=http://localhost:5098
            it.systemProperty("beaconTestUrl", project.findProperty("beaconTestUrl") ?: "")
            it.systemProperty("beaconLegacyUrl", project.findProperty("beaconLegacyUrl") ?: "")
        }
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.okhttp)
    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}
