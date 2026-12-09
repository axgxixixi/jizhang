package com.jianji.app.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 与后端 `app/schemas.py` 一一对应。
 *
 * 后端请求模型是 `extra="forbid"`：这里的字段名拼错或传了多余的字段，
 * 会被直接拒绝（错误码 1001），所以两边必须逐字段对齐。
 * JSON 一律 snake_case，用 [SerialName] 映射。
 */

/** 统一响应信封——成功失败都是这个形状。 */
@Serializable
data class Envelope<T>(
    val code: Int,
    val message: String = "",
    val data: T? = null,
    @SerialName("request_id") val requestId: String = "",
)

@Serializable
data class UserDto(
    val id: Long,
    val email: String,
    /** 毫秒时间戳 */
    @SerialName("created_at") val createdAt: Long,
)

@Serializable
data class SessionDto(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String,
    /** access token 有效期（秒） */
    @SerialName("expires_in") val expiresIn: Long,
    val user: UserDto,
)

// ---------------- 请求体 ----------------

@Serializable
data class RegisterCodeRequest(
    val email: String,
    /** 点选验证码凭证（服务端 CAPTCHA_REQUIRED=true 时必填，一次一用）。 */
    @SerialName("captcha_token") val captchaToken: String? = null,
)

@Serializable
data class RegisterRequest(
    val email: String,
    val password: String,
    val code: String,
)

@Serializable
data class LoginRequest(
    val email: String,
    val password: String,
    /** 点选验证码凭证（服务端 CAPTCHA_REQUIRED=true 时必填，一次一用）。 */
    @SerialName("captcha_token") val captchaToken: String? = null,
)

@Serializable
data class ResetCodeRequest(
    val email: String,
    /** 点选验证码凭证（服务端 CAPTCHA_REQUIRED=true 时必填，一次一用）。 */
    @SerialName("captcha_token") val captchaToken: String? = null,
)

// ---------------- 点选验证码 ----------------

/** GET /captcha 的响应；`image` 是 `data:image/png;base64,…`。 */
@Serializable
data class CaptchaDto(
    @SerialName("captcha_id") val captchaId: String,
    val image: String,
    /** 提示文本，如「请依次点击：船 露 心 大」，目标字按点击顺序 */
    val tips: String,
    /** 目标字个数（当前恒为 4，客户端按它收集点击） */
    val count: Int,
    /** 图片像素尺寸：点击坐标要换算到这个坐标系再上报 */
    val width: Int,
    val height: Int,
    /** 题目有效期（秒） */
    val expire: Int,
)

/** 一次点击（图片左上角为原点的像素坐标）。 */
@Serializable
data class CaptchaPoint(val x: Double, val y: Double)

@Serializable
data class CaptchaVerifyRequest(
    @SerialName("captcha_id") val captchaId: String,
    val points: List<CaptchaPoint>,
)

/** 验证通过后的一次性凭证，登录 / 发码请求带上它。 */
@Serializable
data class CaptchaTokenDto(
    @SerialName("captcha_token") val captchaToken: String,
    /** 凭证有效期（秒） */
    val expire: Int,
)

@Serializable
data class ResetPasswordRequest(
    val email: String,
    val code: String,
    /** 后端字段名是 `new_password`（避免与旧密码混淆） */
    @SerialName("new_password") val newPassword: String,
)

@Serializable
data class RefreshRequest(@SerialName("refresh_token") val refreshToken: String)