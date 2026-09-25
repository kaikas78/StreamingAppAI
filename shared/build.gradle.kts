plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.library)
}

kotlin {
    // expect/actual classes (PlatformSurface) are a stable, well-known KMP
    // pattern still marked Beta by the compiler — suppress the warning
    // rather than avoid the pattern. See KT-61573.
    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    androidTarget {
        @OptIn(org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
        }
    }

    // No iOS targets yet — this module only builds for Android today. Adding
    // iOS support later (see specs/features/ios-support.md) means adding
    // iosArm64() / iosSimulatorArm64() / iosX64() here plus an `iosMain`
    // source set with actuals for domain/platform/*, once Xcode is set up.

    sourceSets {
        commonMain.dependencies {
            implementation(libs.coroutines.core)
        }
        val androidUnitTest by getting {
            dependencies {
                implementation(libs.junit.jupiter.api)
                runtimeOnly(libs.junit.jupiter.engine)
                // Required alongside the engine above for Gradle 9 to run a
                // useJUnitPlatform() test task at all -- see this catalog
                // entry's comment in gradle/libs.versions.toml for why.
                runtimeOnly(libs.junit.platform.launcher)
                implementation(libs.junit.jupiter.params)
                implementation(libs.mockk)
                implementation(libs.turbine)
                implementation(libs.coroutines.test)
            }
        }
    }
}

android {
    namespace = "com.example.salibandystreamingapp.shared"
    compileSdk = 35

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    testOptions {
        unitTests.all {
            it.useJUnitPlatform()
        }
    }
}
