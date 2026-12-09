package com.jianji.app.ui.me

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 「我的」页状态文案测试。
 *
 * 这几句话是用户判断"我的账单到底传没传上去"的唯一依据，写错比不写更糟，
 * 所以逐条锁住。
 */
class SyncStatusTextTest {

    @Test
    fun `未登录时显示未登录`() {
        assertEquals(
            "未登录",
            syncDetailText(loggedIn = false, enabled = false, pending = 0),
        )
        // 未登录时无论开关/进度如何，都以「未登录」为准（打开开关会先引导登录）
        assertEquals(
            "未登录",
            syncDetailText(loggedIn = false, enabled = true, pending = 3),
        )
    }

    @Test
    fun `已登录时按开关与待上传条数显示进度`() {
        assertEquals(
            "已暂停",
            syncDetailText(loggedIn = true, enabled = false, pending = 0),
        )
        assertEquals(
            "待上传 5 条",
            syncDetailText(loggedIn = true, enabled = true, pending = 5),
        )
        assertEquals(
            "自动同步中",
            syncDetailText(loggedIn = true, enabled = true, pending = 0),
        )
    }

    @Test
    fun `相对时间按档位取整`() {
        val now = 1_800_000_000_000L
        assertEquals("刚刚", formatAgo(now - 30_000L, now))
        assertEquals("5 分钟前", formatAgo(now - 5 * 60_000L, now))
        assertEquals("3 小时前", formatAgo(now - 3 * 60 * 60_000L, now))
        assertEquals("2 天前", formatAgo(now - 2 * 24 * 60 * 60_000L, now))
    }
}