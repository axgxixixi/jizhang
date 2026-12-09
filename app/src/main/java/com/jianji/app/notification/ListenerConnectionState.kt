package com.jianji.app.notification

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 通知监听服务的连接状态（真实状态，来自服务生命周期回调）。
 *
 * 与「通知访问权限是否已授权」是两件事：
 * - 已授权但服务还没被系统拉起 => [connected] 仍为 false；
 * - 用户撤销授权 => 服务会被系统断开，[connected] 变为 false。
 *
 * 界面必须区分展示这两个状态，不能把它们合并成一个「监听中」。
 */
object ListenerConnectionState {

    private val _connected = MutableStateFlow(false)

    /** 当前监听服务是否与系统连接成功。 */
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    internal fun update(isConnected: Boolean) {
        _connected.value = isConnected
    }
}