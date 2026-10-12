package app.axg.test.network

import okhttp3.OkHttpClient

/**
 * 认证 API：纯 HTTP + 信封解析 + 错误映射。
 *
 * 无状态、不持有 token（由调用方以参数传入），因此不依赖 SessionManager，
 * 不存在循环引用。抽成 interface 是为了让 SessionManager 的单飞刷新
 * 能用假实现做 JVM 单测。
 */
interface AuthApi {
    /**
     * 三个"闸门"接口都要带点选验证码凭证（[captchaToken]，一次一用）——
     * 不带时后端返回 2011。刷新 / 登出 / 注册提交 / 重置提交不需要。
     */
    suspend fun sendRegisterCode(email: String, captchaToken: String?)

    suspend fun register(email: String, password: String, code: String): SessionDto
    suspend fun login(email: String, password: String, captchaToken: String?): SessionDto

    /** 发送重置密码验证码（邮箱未注册时后端静默成功，防枚举）。 */
    suspend fun sendResetCode(email: String, captchaToken: String?)

    /** 重置密码；成功后后端直接返回新会话（改密即登录）。 */
    suspend fun resetPassword(email: String, code: String, newPassword: String): SessionDto

    /**
     * 刷新会话。**只应由 SessionManager 调用**——后端轮换无宽限期，
     * 绕过它对同一 token 并发刷新会把整个会话家族刷废（2005，被登出）。
     */
    suspend fun refresh(refreshToken: String): SessionDto

    suspend fun logout(refreshToken: String)
    suspend fun me(accessToken: String): UserDto

    /** 点选验证码出题（无需登录）。答案只在服务端，客户端拿到的是图片与提示。 */
    suspend fun fetchCaptcha(): CaptchaDto

    /** 提交点击坐标；通过后返回一次性凭证。点错即作废，要重新出题。 */
    suspend fun verifyCaptcha(captchaId: String, points: List<CaptchaPoint>): CaptchaTokenDto
}

class HttpAuthApi(client: OkHttpClient) : AuthApi {

    private val caller = ApiCaller(client)

    override suspend fun sendRegisterCode(email: String, captchaToken: String?) {
        caller.postNoData(
            ApiConfig.url("/auth/register/code"),
            RegisterCodeRequest.serializer(),
            RegisterCodeRequest(email, captchaToken),
        )
    }

    override suspend fun register(email: String, password: String, code: String): SessionDto =
        caller.post(
            ApiConfig.url("/auth/register"),
            RegisterRequest.serializer(),
            RegisterRequest(email, password, code),
            SessionDto.serializer(),
        )

    override suspend fun login(email: String, password: String, captchaToken: String?): SessionDto =
        caller.post(
            ApiConfig.url("/auth/login"),
            LoginRequest.serializer(),
            LoginRequest(email, password, captchaToken),
            SessionDto.serializer(),
        )

    override suspend fun sendResetCode(email: String, captchaToken: String?) {
        caller.postNoData(
            ApiConfig.url("/auth/reset/code"),
            ResetCodeRequest.serializer(),
            ResetCodeRequest(email, captchaToken),
        )
    }

    override suspend fun resetPassword(
        email: String,
        code: String,
        newPassword: String,
    ): SessionDto =
        caller.post(
            ApiConfig.url("/auth/reset"),
            ResetPasswordRequest.serializer(),
            ResetPasswordRequest(email, code, newPassword),
            SessionDto.serializer(),
        )

    override suspend fun refresh(refreshToken: String): SessionDto =
        caller.post(
            ApiConfig.url("/auth/refresh"),
            RefreshRequest.serializer(),
            RefreshRequest(refreshToken),
            SessionDto.serializer(),
        )

    override suspend fun logout(refreshToken: String) {
        caller.postNoData(
            ApiConfig.url("/auth/logout"),
            RefreshRequest.serializer(),
            RefreshRequest(refreshToken),
        )
    }

    override suspend fun me(accessToken: String): UserDto =
        caller.get(ApiConfig.url("/me"), UserDto.serializer(), token = accessToken)

    override suspend fun fetchCaptcha(): CaptchaDto =
        caller.get(ApiConfig.url("/captcha"), CaptchaDto.serializer())

    override suspend fun verifyCaptcha(captchaId: String, points: List<CaptchaPoint>): CaptchaTokenDto =
        caller.post(
            ApiConfig.url("/captcha/verify"),
            CaptchaVerifyRequest.serializer(),
            CaptchaVerifyRequest(captchaId, points),
            CaptchaTokenDto.serializer(),
        )
}