// Built inside the COUI17 checkout (see .github/workflows/build.yml): plugin and library
// versions come from its gradle/libs.versions.toml.
plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeCompiler)
}

android {
    namespace = "keeper.aem"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "keeper.aem"
        minSdk = 31
        targetSdk = 35
        versionCode = 40
        versionName = "0.5.1-beta.5"
    }
    buildTypes {
        release {
            // Left unsigned here: the build runs third-party code (COUI17), so the private key is
            // only used in a separate CI job that runs nothing but apksigner.
            isMinifyEnabled = false
        }
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    buildFeatures {
        compose = true
    }
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":coui-patterns"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation("androidx.dynamicanimation:dynamicanimation:1.0.0")
    implementation("com.google.zxing:core:3.5.3")
    testImplementation(libs.junit4)
}
