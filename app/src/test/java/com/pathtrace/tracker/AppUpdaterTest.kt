package com.pathtrace.tracker

import com.pathtrace.tracker.updater.AppUpdater
import com.pathtrace.tracker.updater.ReleaseAsset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {

    @Test
    fun parsesVersionCodeMarkerFromReleaseBody() {
        val body = "<!-- versionCode:107 -->\n- Improved GPS filter"
        assertEquals(107, AppUpdater.parseVersionCode(body))
        assertEquals("- Improved GPS filter", AppUpdater.cleanReleaseNotes(body))
        assertNull(AppUpdater.parseVersionCode("No marker here"))
    }

    @Test
    fun comparesVersionCodesAndSemVerProperly() {
        assertTrue(AppUpdater.isNewer(100, "1.0.0", 101, "1.0.1"))
        assertFalse(AppUpdater.isNewer(101, "1.0.1", 101, "1.0.1"))
        assertFalse(AppUpdater.isNewer(102, "1.0.2", 101, "1.0.1"))
        assertTrue(AppUpdater.isNewer(100, "1.0.2", null, "1.0.10"))
        assertFalse(AppUpdater.isNewer(100, "1.2.0", null, "v1.2.0"))
    }

    @Test
    fun picksMatchingAbiAssetAndFallsBackToUniversal() {
        val arm64 = ReleaseAsset("PathTrace-arm64-v8a.apk", 18_000_000, "https://example/arm64", "https://api/arm64")
        val arm32 = ReleaseAsset("PathTrace-armeabi-v7a.apk", 15_000_000, "https://example/arm32", "https://api/arm32")
        val universal = ReleaseAsset("PathTrace-universal.apk", 50_000_000, "https://example/uni", "https://api/uni")

        assertEquals(arm64, AppUpdater.pickBestAsset(listOf(universal, arm32, arm64), arrayOf("arm64-v8a", "armeabi-v7a")))
        assertEquals(arm32, AppUpdater.pickBestAsset(listOf(universal, arm32, arm64), arrayOf("armeabi-v7a")))
        assertEquals(universal, AppUpdater.pickBestAsset(listOf(universal, arm32, arm64), arrayOf("x86_64")))
    }

    @Test
    fun parsesTagFromRedirectLocationHeader() {
        assertEquals(
            "v1.0.2",
            AppUpdater.parseTagFromLocationHeader("https://github.com/Rohit-Adhikary/LOCATION_TRACKER/releases/tag/v1.0.2")
        )
        assertNull(AppUpdater.parseTagFromLocationHeader("https://github.com/Rohit-Adhikary/LOCATION_TRACKER/releases"))
    }

    @Test
    fun buildsFallbackAssetUrls() {
        val assets = AppUpdater.buildFallbackAssets("Rohit-Adhikary", "LOCATION_TRACKER", "v1.0.2")
        assertEquals(3, assets.size)
        assertEquals(
            "https://github.com/Rohit-Adhikary/LOCATION_TRACKER/releases/download/v1.0.2/PathTrace-arm64-v8a.apk",
            AppUpdater.pickBestAsset(assets, arrayOf("arm64-v8a"))?.browserDownloadUrl
        )
    }
}
