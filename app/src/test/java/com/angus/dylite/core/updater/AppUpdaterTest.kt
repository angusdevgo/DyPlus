package com.angus.dylite.core.updater

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {

    @Test
    fun versionComparisonHandlesPrefixAndSegments() {
        assertTrue(AppUpdater.isNewerVersion("v1.0.1", "1.0.0"))
        assertTrue(AppUpdater.isNewerVersion("V1.2.0", "1.1.9"))
        assertTrue(AppUpdater.isNewerVersion("2.0", "1.9.9"))
        assertFalse(AppUpdater.isNewerVersion("v1.0.0", "1.0.0"))
        assertFalse(AppUpdater.isNewerVersion("v0.9.9", "1.0.0"))
    }

    @Test
    fun changelogParserExtractsCleanBullets() {
        val raw = """
            ## 更新内容
            - 新增应用内自动更新与多条国内加速节点
            * 优化个人主页折叠吸顶与下拉刷新体验
            1. 完善关于界面 GitHub 仓库入口
            > 附注行不展示
        """.trimIndent()

        val items = AppUpdater.parseChangelogItems(raw)
        assertEquals(
            listOf(
                "新增应用内自动更新与多条国内加速节点",
                "优化个人主页折叠吸顶与下拉刷新体验",
                "完善关于界面 GitHub 仓库入口",
            ),
            items,
        )
    }
}
