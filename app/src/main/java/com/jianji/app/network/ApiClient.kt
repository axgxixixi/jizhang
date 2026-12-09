package com.jianji.app.network

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor

/**
 * HTTP 客户端工厂。
 *
 * 进程内只建一次（由 [com.jianji.app.JianjiApplication] 持有）：每个 OkHttpClient
 * 自带连接池与线程池，重复建会放大内存与文件描述符。
 */
object ApiClient {

    val json: Json = Json {
        ignoreUnknownKeys = true // 后端加字段不炸客户端
        coerceInputValues = true
    }

    fun build(context: Context): OkHttpClient {
        val debuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val userAgent = userAgent(context)
        return OkHttpClient.Builder()
            .connectTimeout(ApiConfig.CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(ApiConfig.READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(ApiConfig.WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .addInterceptor { chain ->
                // X-Api-Key：客户端准入（后端 API_KEY 留空时不校验）。
                // User-Agent：设备标识——后端把它记进会话记录，管理后台
                // 「登录设备与会话」按它展示手机型号（如 Xiaomi 14）。
                chain.proceed(
                    chain.request().newBuilder()
                        .header("X-Api-Key", ApiConfig.API_KEY)
                        .header("User-Agent", userAgent)
                        .build()
                )
            }
            .apply {
                if (debuggable) {
                    // 只记方法/URL/状态码，绝不开 BODY：密码与验证码不能进 logcat
                    addInterceptor(
                        HttpLoggingInterceptor().setLevel(HttpLoggingInterceptor.Level.BASIC)
                    )
                }
            }
            .build()
    }

    /**
     * 标准安卓 UA：`jianji-android/<版本> (Android <系统版本>; <厂商> <型号>)`。
     *
     * 格式与后端 `app/admin/labels.py` 的 `device_label()` 解析规则对齐
     * （提取括号内分号后的首段作为型号）——改格式前先确认那边还能提取出型号。
     */
    private fun userAgent(context: Context): String {
        val appVersion = runCatching { versionName(context) }.getOrNull() ?: "?"
        return "jianji-android/$appVersion " +
            "(Android ${Build.VERSION.RELEASE}; ${Build.MANUFACTURER} ${Build.MODEL})"
    }

    private fun versionName(context: Context): String {
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }
        return info.versionName ?: "?"
    }
}