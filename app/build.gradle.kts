import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// Hilt 2.61 reads Kotlin metadata up to 2.4 in the application module.
kotlin {
    compilerOptions {
        languageVersion.set(KotlinVersion.KOTLIN_2_4)
    }
}

android {
    namespace = "com.example.pulsetrack"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        applicationId = "com.example.pulsetrack"
        minSdk = 34
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    // Keep test installation and its database separate from local workouts.
    if (providers.gradleProperty("isolatedTests").orNull == "true") {
        buildTypes.getByName("debug") { applicationIdSuffix = ".uitest" }
    }
    buildFeatures { compose = true }
    buildTypes.create("benchmark") {
        initWith(buildTypes.getByName("release"))
        applicationIdSuffix = ".perf"
        signingConfig = signingConfigs.getByName("debug")
        matchingFallbacks += "release"
        isDebuggable = false
        isProfileable = true
    }
    sourceSets
        .getByName("androidTest")
        .assets.directories
        .add("../core/workout/schemas")
    sourceSets
        .getByName("androidTest")
        .assets.directories
        .add("../core/health/schemas")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(libs.profile.installer)
    "benchmarkImplementation"(libs.compose.tracing)
    implementation(project(":core:watch"))
    implementation(project(":core:health"))
    implementation(project(":core:charts"))
    implementation(project(":core:sync"))
    implementation(libs.work.runtime)
    implementation(libs.coroutines.android)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.glance.widget)
    implementation(libs.adaptive.navigation)
    implementation(project(":core:designsystem"))
    implementation(project(":feature:home"))
    implementation(project(":core:workout"))
    implementation(project(":feature:workout"))
    implementation(libs.lifecycle.compose)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.activity.compose)
    implementation(libs.navigation.compose)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.test)
    androidTestImplementation(libs.test.runner)
    androidTestImplementation(libs.espresso.core)
}
