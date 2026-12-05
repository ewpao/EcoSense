package com.ecosense.app.feature.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateCatalogTest {
    private val tag = "v0.5.4"
    private val apkName = "EcoSense-$tag.apk"
    private val root = "https://github.com/ewpao/EcoSense/releases/download/$tag/"
    private val meta = UpdateAsset("update.json", 150, root + "update.json")
    private val apk = UpdateAsset(apkName, 500_000, root + apkName)
    private val release = UpdateRelease(tag, false, false, "修复与改进", listOf(meta, apk))
    private val sha = "a".repeat(64)
    private fun manifest(code: Long = 28, name: String = apkName, digest: String = sha, schema: Int = 1) =
        """{"schemaVersion":$schema,"versionCode":$code,"apk":"$name","sha256":"$digest"}"""

    @Test fun newerStablePackageIsOffered() {
        val offer = resolveUpdate(release, manifest(), 27)!!
        assertEquals(28L, offer.versionCode)
        assertEquals(apk, offer.asset)
        assertEquals("0.5.4", offer.version)
    }

    @Test fun manifestApiUrlRequiresPositiveAssetId() {
        val asset = requireNotNull(manifestAsset(release))
        assertNull(releaseAssetApiUrl(asset))
        assertNull(releaseAssetApiUrl(asset.copy(id = 0)))
        assertEquals("https://api.github.com/repos/$UPDATE_REPO/releases/assets/123",
            releaseAssetApiUrl(asset.copy(id = 123)))
    }

    @Test fun onlyNewerStableVersionsNeedManifestRequest() {
        assertTrue(isCurrentOrOlderRelease(release, "0.5.4"))
        assertTrue(isCurrentOrOlderRelease(release.copy(tag_name = "v0.5.3"), "0.5.4"))
        assertFalse(isCurrentOrOlderRelease(release, "0.5.3"))
        assertFalse(isCurrentOrOlderRelease(release.copy(tag_name = "v0.5.10"), "0.5.4"))
        assertFalse(isCurrentOrOlderRelease(release.copy(prerelease = true), "0.5.4"))
        assertFalse(isCurrentOrOlderRelease(release.copy(draft = true), "0.5.4"))
        assertFalse(isCurrentOrOlderRelease(release, "0.5.4-debug"))
    }

    @Test fun publicLatestFallbackRequiresExactOfficialStableTag() {
        val base = "https://github.com/ewpao/EcoSense/releases/tag/"
        assertEquals(tag, tagFromLatestReleasePage(base + tag))
        assertNull(tagFromLatestReleasePage(base + "v0.5.4-rc.1"))
        assertNull(tagFromLatestReleasePage(base + tag + "?redirect=1"))
        assertNull(tagFromLatestReleasePage(base.replace("github.com", "example.org") + tag))
        assertNull(tagFromLatestReleasePage(base.replace("ewpao/", "other/") + tag))
    }

    @Test fun publicFallbackStillRequiresMatchingSizeNameHashAndUpgrade() {
        val public = publicRelease(tag, 150, 500_000)
        assertEquals(root + "update.json", manifestAsset(public)?.browser_download_url)
        assertEquals(apk, resolveUpdate(public, manifest(), 27)?.asset)
        assertNull(resolveUpdate(publicRelease(tag, 150, 0), manifest(), 27))
        assertNull(resolveUpdate(public, manifest(digest = "bad"), 27))
        assertNull(resolveUpdate(public, manifest(name = "preview.apk"), 27))
        assertNull(resolveUpdate(public, manifest(), 28))
    }

    @Test fun neverOffersDowngradeOrReinstall() {
        assertNull(resolveUpdate(release, manifest(code = 27), 27))
        assertNull(resolveUpdate(release, manifest(code = 26), 27))
    }

    @Test fun rejectsUnpublishedOrNonmatchingAssets() {
        assertNull(manifestAsset(release.copy(draft = true)))
        assertNull(manifestAsset(release.copy(prerelease = true)))
        assertNull(manifestAsset(release.copy(assets = listOf(meta.copy(browser_download_url = "https://example.org/update.json"), apk))))
        assertNull(resolveUpdate(release, manifest(digest = "bad"), 27))
        assertNull(resolveUpdate(release, manifest(name = "preview.apk"), 27))
        assertNull(resolveUpdate(release, manifest(schema = 2), 27))
        assertNull(resolveUpdate(release.copy(assets = listOf(meta, apk.copy(browser_download_url = root + "other.apk"))), manifest(), 27))
        assertNull(resolveUpdate(release.copy(assets = listOf(meta, apk, apk)), manifest(), 27))
    }
}
