package com.ecosense.app.feature.update

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal const val UPDATE_REPO = "ewpao/EcoSense"
internal const val UPDATE_PACKAGE = "com.ecosense.app"
private const val ASSETS_BASE = "https://github.com/$UPDATE_REPO/releases/download/"

@Serializable
internal data class UpdateRelease(
    val tag_name: String,
    val draft: Boolean,
    val prerelease: Boolean,
    val body: String? = null,
    val assets: List<UpdateAsset>
)

@Serializable
internal data class UpdateAsset(
    val name: String, val size: Long, val browser_download_url: String, val id: Long? = null
)

internal fun releaseAssetApiUrl(asset: UpdateAsset): String? =
    asset.id?.takeIf { it > 0 }?.let { "https://api.github.com/repos/$UPDATE_REPO/releases/assets/$it" }

@Serializable
internal data class UpdateManifest(val schemaVersion: Int, val versionCode: Long, val apk: String, val sha256: String)

internal data class OfferedUpdate(val version: String, val versionCode: Long, val asset: UpdateAsset,
                                  val sha256: String, val notes: String)

private val json = Json { ignoreUnknownKeys = true }
private val stableTag = Regex("v[0-9]+\\.[0-9]+\\.[0-9]+")
private val hexSha = Regex("[0-9a-f]{64}")

internal fun parseUpdateRelease(raw: String): UpdateRelease = json.decodeFromString(raw)

internal fun isCurrentOrOlderRelease(release: UpdateRelease, currentVersion: String): Boolean {
    if (release.draft || release.prerelease || !stableTag.matches(release.tag_name) ||
        !stableTag.matches("v$currentVersion")) return false
    val latest = release.tag_name.removePrefix("v").split('.').map { it.toLongOrNull() ?: return false }
    val installed = currentVersion.split('.').map { it.toLongOrNull() ?: return false }
    for (index in latest.indices) {
        if (latest[index] != installed[index]) return latest[index] < installed[index]
    }
    return true
}

internal fun manifestAsset(release: UpdateRelease): UpdateAsset? {
    if (release.draft || release.prerelease || !stableTag.matches(release.tag_name)) return null
    return release.assets.singleOrNull { it.name == "update.json" && it.size in 1..8192 &&
        it.browser_download_url == "$ASSETS_BASE${release.tag_name}/update.json" }
}

internal fun resolveUpdate(release: UpdateRelease, raw: String, currentVersionCode: Long): OfferedUpdate? {
    if (manifestAsset(release) == null) return null
    val manifest = json.decodeFromString<UpdateManifest>(raw)
    if (manifest.schemaVersion != 1 || manifest.versionCode <= currentVersionCode ||
        manifest.versionCode > 2_100_000_000 || !hexSha.matches(manifest.sha256)) return null
    val name = "EcoSense-${release.tag_name}.apk"
    if (manifest.apk != name) return null
    val apk = release.assets.singleOrNull { it.name == name && it.size in 1..1_073_741_824L &&
        it.browser_download_url == "$ASSETS_BASE${release.tag_name}/$name" } ?: return null
    return OfferedUpdate(release.tag_name.removePrefix("v"), manifest.versionCode, apk,
        manifest.sha256, release.body.orEmpty().take(1200))
}
