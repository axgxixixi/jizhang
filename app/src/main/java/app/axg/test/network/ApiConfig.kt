package app.axg.test.network

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * API 基础配置（唯一来源）。
 *
 * [BASE_URL] 的主机必须与 res/xml/network_security_config.xml 的 domain 清单一致
 * ——换地址时两处同步改，否则明文 HTTP 会被系统拦截（表现为「网络连接失败」，
 * 和后端没起来的现象完全一样，很容易误判）。
 */
object ApiConfig {
    /**
     * 后端跑在开发机上，通过 Tailscale 访问。
     *
     * - 真机：本机 Tailscale 地址（手机需同在该网络内）。
     * - 模拟器：改用 http://10.0.2.2:8001（宿主机固定别名，已在白名单里）。
     *
     * 末尾不要带 `/`（[url] 拼接时会重复斜杠）。
     */
    /* const val BASE_URL = "http://100.79.87.108:8001"*/
    const val BASE_URL = "http://my.douliwanjia.top:2052"

    /**
     * 客户端准入密钥：所有请求经 [ApiClient] 统一带上 `X-Api-Key` 头，
     * 必须与后端 `.env` 的 `API_KEY` 一致——换 key 时两端同步改。
     *
     * 这不是用户认证（密钥随 App 分发、可被逆向提取），它挡的是扫描器
     * 与未授权客户端；真正的认证仍是账号体系。
     */
    const val API_KEY = "02034c0e177326d156ec240ea3f39ec7c7e189841aad15ab602c26044332a0ca"

    const val API_PREFIX = "/api/v1"

    const val CONNECT_TIMEOUT_SECONDS = 10L
    const val READ_TIMEOUT_SECONDS = 15L
    const val WRITE_TIMEOUT_SECONDS = 15L

    /** access token 剩余寿命低于该值时主动续期，避免"刚好过期"的 401 往返。 */
    const val REFRESH_LEEWAY_MS = 60_000L

    fun url(path: String): HttpUrl = (BASE_URL + API_PREFIX + path).toHttpUrl()

    /**
     * 带查询参数的重载。值为 null 的参数直接省略——后端把这些字段定义为
     * 可选，传 `start_ms=`（空串）反而会触发参数校验失败。
     */
    fun url(path: String, params: Map<String, Any?>): HttpUrl =
        (BASE_URL + API_PREFIX + path).toHttpUrl().newBuilder().apply {
            params.forEach { (name, value) -> if (value != null) addQueryParameter(name, value.toString()) }
        }.build()
}