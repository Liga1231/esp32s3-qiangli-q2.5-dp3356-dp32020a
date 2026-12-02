plugins {
    id("com.android.application")
}

android {
    namespace = "inc.liga.matrixstudio"
    compileSdk = 37

    defaultConfig {
        applicationId = "inc.liga.matrixstudio"
        minSdk = 34
        targetSdk = 37
        versionCode = 14
        versionName = "1.7.6"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
