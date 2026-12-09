// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    // 云同步的 DTO 用 kotlinx.serialization 序列化
    alias(libs.plugins.kotlin.serialization) apply false
    // Room 的 Gradle 插件：导出 schema 到 app/schemas，供写迁移时逐字对照
    alias(libs.plugins.room) apply false
    // KSP 必须与上面两个插件在同一个插件类加载器作用域里声明：
    // Room 插件靠 `withType(KspAATask::class)` 把 schema 目录参数接进 KSP 任务，
    // 少了这一行就是两个类加载器里的同名类，匹配不上，schema 永远不会导出。
    alias(libs.plugins.ksp) apply false
}