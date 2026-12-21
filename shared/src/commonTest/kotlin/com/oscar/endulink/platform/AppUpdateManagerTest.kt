package com.oscar.endulink.platform

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppUpdateManagerTest {

    private val sampleReleases = Json.parseToJsonElement(
        """
        [
          { "tag_name": "v0.3.2-test", "prerelease": true, "draft": false },
          { "tag_name": "v0.3.1", "prerelease": false, "draft": false },
          { "tag_name": "v0.3.1-test2", "prerelease": true, "draft": false },
          { "tag_name": "v0.3.1-test", "prerelease": true, "draft": false },
          { "tag_name": "v0.3.0", "prerelease": false, "draft": false },
          { "tag_name": "v0.4.0", "prerelease": false, "draft": true }
        ]
        """.trimIndent()
    ).jsonArray

    @Test
    fun testStableChannelIgnoresPrereleasesAndDrafts() {
        val selected = AppUpdateManager.selectReleaseForChannel(sampleReleases, isTestChannel = false)
        assertNotNull(selected)
        assertEquals("v0.3.1", selected["tag_name"]?.jsonPrimitive?.content)
        assertTrue(AppUpdateManager.isVersionNewer("0.3.1", "0.3.0"))
        assertFalse(AppUpdateManager.isVersionNewer("0.3.1", "0.3.1"))
    }

    @Test
    fun testPrereleaseChannelIgnoresStableReleases() {
        val selected = AppUpdateManager.selectReleaseForChannel(sampleReleases, isTestChannel = true)
        assertNotNull(selected)
        assertEquals("v0.3.2-test", selected["tag_name"]?.jsonPrimitive?.content)
        assertTrue(AppUpdateManager.isVersionNewer("0.3.2-test", "0.3.0-test"))
        assertTrue(AppUpdateManager.isVersionNewer("0.3.1-test2", "0.3.1-test"))
        assertFalse(AppUpdateManager.isVersionNewer("0.3.0-test", "0.3.0-test"))
    }

    @Test
    fun testEmptyChannelReturnsNull() {
        val onlyStable = Json.parseToJsonElement(
            """[{ "tag_name": "v0.3.0", "prerelease": false, "draft": false }]"""
        ).jsonArray
        assertNull(AppUpdateManager.selectReleaseForChannel(onlyStable, isTestChannel = true))
    }

    @Test
    fun testAppStoreLookupParsesNewerVersion() {
        val payload = """
            {
              "resultCount": 1,
              "results": [
                {
                  "trackId": 6741234567,
                  "version": "0.6.0",
                  "releaseNotes": "Mejoras en navegación GPX y TFT",
                  "trackViewUrl": "https://apps.apple.com/es/app/endulink/id6741234567"
                }
              ]
            }
        """.trimIndent()

        val parsed = AppUpdateManager.parseAppStoreLookupResponse(payload, currentVersion = "0.5.0")
        assertNotNull(parsed)
        assertTrue(parsed.isUpdateAvailable)
        assertTrue(parsed.isPublishedInStore)
        assertEquals("0.6.0", parsed.availableVersionName)
        assertEquals("Mejoras en navegación GPX y TFT", parsed.releaseNotes)
        assertEquals("https://apps.apple.com/app/id6741234567", parsed.storeUrl)
    }

    @Test
    fun testAppStoreLookupUpToDateAndEmpty() {
        val sameVersionPayload = """
            {
              "resultCount": 1,
              "results": [
                {
                  "trackId": 6741234567,
                  "version": "0.5.0",
                  "releaseNotes": "Versión inicial"
                }
              ]
            }
        """.trimIndent()

        val upToDate = AppUpdateManager.parseAppStoreLookupResponse(sameVersionPayload, currentVersion = "0.5.0")
        assertNotNull(upToDate)
        assertFalse(upToDate.isUpdateAvailable)
        assertTrue(upToDate.isPublishedInStore)

        val emptyPayload = """{ "resultCount": 0, "results": [] }"""
        assertNull(AppUpdateManager.parseAppStoreLookupResponse(emptyPayload, currentVersion = "0.5.0"))
    }

    @Test
    fun testFormatVersionCode() {
        assertEquals("0.5.0", AppUpdateManager.formatVersionCode(500))
        assertEquals("0.5.1", AppUpdateManager.formatVersionCode(501))
        assertEquals("1.2.3", AppUpdateManager.formatVersionCode(10203))
        assertNull(AppUpdateManager.formatVersionCode(0))

        assertEquals("0.5.3", AppUpdateManager.formatPlayStoreVersionCode(505))
        assertEquals("0.5.4", AppUpdateManager.formatPlayStoreVersionCode(506))
        assertEquals("0.6.0", AppUpdateManager.formatPlayStoreVersionCode(600))
        assertEquals("0.6.1", AppUpdateManager.formatPlayStoreVersionCode(601))
        assertEquals("0.5.0", AppUpdateManager.formatPlayStoreVersionCode(500))
        assertNull(AppUpdateManager.formatPlayStoreVersionCode(0))
    }
}
