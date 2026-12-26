plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose)
}

android {
    namespace = "com.example.pulsetrack.designsystem"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        minSdk = 34
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    constraints {
        implementation(libs.lifecycle.runtime) {
            because("Use Lifecycle lint checks compatible with AGP 9.5")
        }
    }
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
}
