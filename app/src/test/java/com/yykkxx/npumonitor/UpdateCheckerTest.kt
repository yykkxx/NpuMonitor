package com.yykkxx.npumonitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    @Test
    fun versionCompare() {
        assertTrue(UpdateChecker.compareVersions("1.4.0", "1.3.2") > 0)
        assertTrue(UpdateChecker.compareVersions("v1.10.0", "1.9.9") > 0)
        assertEquals(0, UpdateChecker.compareVersions("1.2", "1.2.0"))
        assertTrue(UpdateChecker.compareVersions("1.2.0", "1.2.1") < 0)
    }

    @Test
    fun mirrorUrlsContainOriginalAndMirrors() {
        val base = "https://github.com/yykkxx/NpuMonitor/releases/download/v1.4.0/app-release.apk"
        val urls = UpdateChecker.mirrorUrls(base)
        assertEquals(base, urls.first())
        assertTrue(urls.any { it == "https://gh-proxy.com/$base" })
        assertTrue(urls.any { it == "https://ghfast.top/$base" })
        assertTrue(urls.any { it == "https://ghproxy.net/$base" })
        // 非 github.com 地址不追加镜像
        assertEquals(1, UpdateChecker.mirrorUrls("https://example.com/a.apk").size)
    }
}
