package com.jianji.app.network

import java.io.IOException

/**
 * 错误码，与后端 `app/errors.py` 一一对应——**改动必须两边同步**。
 */
object ErrorCodes {
    const val OK = 0

    const val INVALID_PARAMS = 1001
    const val INVALID_EMAIL = 1002
    const val WEAK_PASSWORD = 1003
    const val INVALID_AMOUNT = 1004
    const val INVALID_TIME_RANGE = 1005
    const val TOO_MANY_ITEMS = 1006
    const val MALFORMED_BODY = 1009
    const val INVALID_API_KEY = 1010

    const val INVALID_CREDENTIALS = 2001
    const val TOO_MANY_REQUESTS = 2002
    const val CODE_SEND_TOO_OFTEN = 2003
    const val INVALID_CODE = 2004
    const val SESSION_EXPIRED = 2005
    const val EMAIL_TAKEN = 2006
    const val ACCOUNT_DISABLED = 2007
    const val TRANSACTION_NOT_FOUND = 2008
    const val CAPTCHA_INVALID = 2009
    const val CAPTCHA_EXPIRED = 2010
    const val CAPTCHA_REQUIRED = 2011

    const val DB_UNAVAILABLE = 3001
    const val CACHE_UNAVAILABLE = 3002

    const val INTERNAL_ERROR = 5000

    /**
     * 以下为**客户端本地**错误码：不与后端 `errors.py` 对应，
     * 只用于本地拒绝（如云同步开关关闭时拦截网络出口）。
     */
    const val LOCAL_SYNC_DISABLED = -1
}

/**
 * 一次调用可能出现的所有失败。
 *
 * 继承 [Exception] 是为了能直接 `throw`——调用点不必再包一层。
 * 分成四类而不是一个笼统的异常，是因为 UI 对它们的处理不一样：
 * [Business] 把 message 原样展示；[Network] 提示检查网络；
 * [Malformed] 说明前后端协议对不上了，属于开发期问题。
 */
sealed class ApiError(
    /** 给用户看的一句话。 */
    val display: String,
) : Exception(display) {

    /** 后端明确返回的业务错误，带错误码。 */
    class Business(val code: Int, display: String) : ApiError(display)

    /** 连不上、超时、DNS 失败等。 */
    class Network(display: String) : ApiError(display)

    /** 连上了但响应不是预期的信封（网关页、代理劫持、协议漂移）。 */
    class Malformed(display: String) : ApiError(display)

    /** 其它未归类异常。 */
    class Unexpected(display: String) : ApiError(display)

    companion object {
        // display 是**给用户看的**：一律纯人话。不要把 Java 异常类名、
        // 错误码之类的开发者信息拼进去——在用户眼里那就是乱码。
        // 需要诊断细节时在调用点记日志，不要进 UI。
        fun network(): ApiError =
            Network("网络连接失败，请检查网络后重试")

        fun malformed(): ApiError = Malformed("服务返回了无法识别的内容")

        fun unexpected(): ApiError = Unexpected("出了点问题，请稍后重试")
    }
}

/**
 * 本次失败是否代表会话已经不可用（需要暂停同步并提示重新登录）。
 *
 * 只对 [ApiError.Business] 成立：网络/解析类失败绝不能触发登出——
 * 那会让用户在地铁里丢一次网就被踢出账号。
 */
val ApiError.requiresReauth: Boolean
    get() = this is ApiError.Business &&
        code in listOf(ErrorCodes.SESSION_EXPIRED, ErrorCodes.ACCOUNT_DISABLED)

/**
 * 把任意异常收敛成 [ApiError]。
 *
 * ViewModel 的 catch 里用它统一处理：API 层抛出的已经是 [ApiError]，
 * 其余 IO/解析异常在这里归类，省得每个调用点各写一遍 when。
 */
fun Throwable.toApiError(): ApiError = when (this) {
    is ApiError -> this
    is IOException -> ApiError.network()
    else -> ApiError.unexpected()
}