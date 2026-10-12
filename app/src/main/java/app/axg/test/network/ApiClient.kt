package app.axg.test.network

import android.content.Context
import android.content.pm.ApplicationInfo
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor

object ApiClient {

    val json: Json = Json {
        ignoreUnknownKeys = true // 后端加字段不炸客户端
        coerceInputValues = true
    }

    /**
     * 进程内只建一次（由 TestApplication 持有）：每个 OkHttpClient 自带连接池
     * 与线程池，重复建会放大内存与文件描述符。
     */
    fun build(context: Context): OkHttpClient {
        val debuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        return OkHttpClient.Builder()
            .connectTimeout(ApiConfig.CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(ApiConfig.READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(ApiConfig.WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .addInterceptor { chain ->
                // 客户端准入：所有请求统一带上 X-Api-Key（后端 API_KEY 留空时不校验）
                chain.proceed(
                    chain.request().newBuilder()
                        .header("X-Api-Key", ApiConfig.API_KEY)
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
}