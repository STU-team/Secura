plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.stuteam.secura.flow"
    compileSdk = 34
    buildToolsVersion = "35.0.0"

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation(project(":core-recognize"))

    testImplementation("junit:junit:4.13.2")
    // 仅测试期解析 guide_phrases.json 与引导 JSON 资源；主代码 Android 层用内置 org.json
    testImplementation("com.google.code.gson:gson:2.10.1")
}
