package com.jianji.app.notification

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 通知显示权限点击行为测试。
 *
 * [NotificationPermission.actionFor] 是「点击通知权限行」唯一的决策逻辑
 * （其余部分都是系统 API 调用），把「什么时候弹权限框、什么时候跳设置页」在 JVM 上锁死，
 * 防止日后调整时改坏：13 以下不可能弹框，已授权后也必须让用户能去设置里调整。
 */
class NotificationPermissionTest {

    @Test
    fun `Android 13 以下没有可请求的通知权限，一律跳设置页`() {
        assertEquals(
            NotificationPermissionAction.OPEN_NOTIFICATION_SETTINGS,
            NotificationPermission.actionFor(runtimeRequired = false, granted = false),
        )
        assertEquals(
            NotificationPermissionAction.OPEN_NOTIFICATION_SETTINGS,
            NotificationPermission.actionFor(runtimeRequired = false, granted = true),
        )
    }

    @Test
    fun `Android 13 及以上未授权时发起运行时权限请求`() {
        assertEquals(
            NotificationPermissionAction.REQUEST_PERMISSION,
            NotificationPermission.actionFor(runtimeRequired = true, granted = false),
        )
    }

    @Test
    fun `已授权时点击跳设置页供用户自行调整`() {
        assertEquals(
            NotificationPermissionAction.OPEN_NOTIFICATION_SETTINGS,
            NotificationPermission.actionFor(runtimeRequired = true, granted = true),
        )
    }
}