plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

android {
    namespace = "app.tasbih"
    compileSdk {
        version = release(36) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "app.tasbih"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    // Ключ и пароли лежат вне репозитория, в ~/.gradle/gradle.properties.
    val storeFilePath = providers.gradleProperty("TASBIH_STORE_FILE").orNull
    signingConfigs {
        if (storeFilePath != null) create("release") {
            storeFile = file(storeFilePath)
            storePassword = providers.gradleProperty("TASBIH_STORE_PASSWORD").get()
            keyAlias = providers.gradleProperty("TASBIH_KEY_ALIAS").get()
            keyPassword = providers.gradleProperty("TASBIH_KEY_PASSWORD").get()
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            // Сервер на компьютере, проброшенный на телефон: adb reverse tcp:8010 tcp:8010.
            buildConfigField("String", "DEFAULT_SERVER", "\"http://127.0.0.1:8010\"")
        }
        release {
            isMinifyEnabled = false
            buildConfigField("String", "DEFAULT_SERVER", "\"https://tasbih.batipy.dev\"")
            signingConfig = signingConfigs.findByName("release")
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

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
    // Новее, чем приходит транзитивно из Compose: в 1.1.0 нативная библиотека выровнена под 16 КБ.
    implementation(libs.androidx.graphics.path)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)

    implementation(libs.androidx.glance.appwidget)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    // org.json в локальных тестах — заглушка Android; настоящая реализация для тестов CloudJson.
    testImplementation("org.json:json:20250517")
}
