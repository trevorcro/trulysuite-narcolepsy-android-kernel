// Narcolepsy Helper's watch (the user asked, 2026-11-16): the foreground
// service that times how long the phone has been unlocked, the check drawn
// over other apps, and the device-admin lock (TrulyNarcolepsyPlugin.kt).
// Laid out as truly_screen_record's, itself as share_plus 13 is: AGP 9
// builds Kotlin itself unless the app opts out with
// android.builtInKotlin=false, as the Flutter template does.
group = "com.trulysuite.truly_narcolepsy"
version = "1.0"

buildscript {
    val kotlinVersion = "2.2.0"

    repositories {
        google()
        mavenCentral()
    }

    dependencies {
        classpath("com.android.tools.build:gradle:8.12.1")
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:$kotlinVersion")
    }
}

allprojects {
    repositories {
        google()
        mavenCentral()
    }
}

plugins {
    id("com.android.library")
}

val agpMajor = com.android.Version.ANDROID_GRADLE_PLUGIN_VERSION.substringBefore('.').toInt()

val builtInKotlinEnabled =
    agpMajor >= 9 &&
        (providers.gradleProperty("android.builtInKotlin").orNull?.toBoolean() ?: true)

if (!builtInKotlinEnabled) {
    apply(plugin = "org.jetbrains.kotlin.android")
}

project.extensions.configure(org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension::class.java) {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

android {
    namespace = "com.trulysuite.truly_narcolepsy"
    compileSdk = 37

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    defaultConfig {
        minSdk = 24
    }

    lint {
        disable.add("InvalidPackage")
    }

    dependencies {
        // The loud alarm when a check is missed (truly_ringtones' LoudRing).
        implementation(project(":truly_ringtones"))
        // Drawing over other apps, shared (OverlayWindows, TapWatch,
        // WakeGesture; 2026-11-17).
        implementation(project(":truly_overlay"))
        // NotificationCompat, ServiceCompat, ContextCompat.
        implementation("androidx.core:core:1.13.1")
        implementation("androidx.annotation:annotation:1.9.1")
    }
}
