plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    // Room 注解处理器（KSP）
    alias(libs.plugins.ksp)
    // Room 的 Gradle 插件：导出 schema 快照到 app/schemas（迁移的逐字参照）
    alias(libs.plugins.room)
    // 云同步 DTO 的序列化
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.jianji.app"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.jianji.app"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
    testOptions {
        // JVM 单测里 android.util.Log 等系统类默认抛 "not mocked"。
        // 返回默认值，让会话管理、解析器这类纯逻辑可以脱离设备测试。
        unitTests.isReturnDefaultValues = true
    }
}

// Room 导出 schema 到 app/schemas/（版本升级时写迁移的逐字参照）
room3 {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    // Lifecycle / ViewModel / StateFlow 收集
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    // Room 本地数据库（androidx.room3 命名空间，Android 端默认使用系统 SQLite 驱动）
    implementation(libs.androidx.room3.runtime)
    ksp(libs.androidx.room3.compiler)
    // DataStore：仅保存预算等简单偏好
    implementation(libs.androidx.datastore.preferences)
    // 协程
    implementation(libs.kotlinx.coroutines.android)
    // 云同步（可选功能）：HTTP 客户端与 JSON 序列化，只在用户开启同步后用得到
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}