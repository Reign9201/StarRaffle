package com.starraffle.shared.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AppUpdaterTest {

    @Test
    fun versionKeyParsesSemanticVersions() {
        assertEquals(10000L, versionKey("1.0.0"))
        assertEquals(10001L, versionKey("v1.0.1"))
        assertEquals(10203L, versionKey("V1.2.3"))
        assertEquals(0L, versionKey("invalid"))
    }

    @Test
    fun parseReleaseSkipsPrereleaseAndStripsHiddenShaComment() {
        val fakeSha = "a".repeat(64)
        val json = """
            [
              {
                "tag_name": "v1.0.2-beta",
                "prerelease": true,
                "body": "beta",
                "assets": [
                  {"name": "starraffle-tv-1.0.2.apk", "browser_download_url": "https://example.com/beta.apk", "size": 100}
                ]
              },
              {
                "tag_name": "v1.0.1",
                "prerelease": false,
                "draft": false,
                "body": "新增 4 位数字家长密码锁\n\n<!-- starraffle-tv-1.0.1.apk sha256:$fakeSha -->",
                "assets": [
                  {"name": "starraffle-phone-1.0.1.apk", "browser_download_url": "https://example.com/phone.apk", "size": 1400000},
                  {"name": "starraffle-tv-1.0.1.apk", "browser_download_url": "https://example.com/tv.apk", "size": 1100000}
                ]
              }
            ]
        """.trimIndent()

        val tvRelease = parseRelease(json, platform = "tv", installedKey = versionKey("1.0.0"), deviceAbi = "arm64")
        assertNotNull(tvRelease)
        assertEquals("1.0.1", tvRelease!!.versionName)
        assertEquals("新增 4 位数字家长密码锁", tvRelease.notes)
        assertEquals(fakeSha, tvRelease.sha256)
        assertEquals("https://example.com/tv.apk", tvRelease.url)

        val alreadyLatest = parseRelease(json, platform = "tv", installedKey = versionKey("1.0.1"), deviceAbi = "arm64")
        assertNull(alreadyLatest)
    }

    @Test
    fun resumeAndContentRangeHelpersWork() {
        assertEquals(0L, resumeFrom(0L, 1000L))
        assertEquals(400L, resumeFrom(400L, 1000L))
        assertEquals(0L, resumeFrom(1200L, 1000L))
        assertEquals(400L, contentRangeStart("bytes 400-999/1000"))
        assertNull(contentRangeStart("invalid"))
    }
}
