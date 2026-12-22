plugins {
    id("com.android.application")
}

// A stand-in blocked app for the emulator test. It is never signed or published.
android {
    namespace = "app.strictlock.victim"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.strictlock.victim"
        minSdk = 35
        targetSdk = 37
        versionCode = 1
        versionName = "1"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint { abortOnError = false }
}
