package com.ecosense.app.feature.update

internal enum class UpdateDownloadDecision {
    OFFLINE, CONFIRM_METERED, PROCEED
}

internal fun decideUpdateDownload(
    hasInternet: Boolean,
    unmetered: Boolean,
    allowMetered: Boolean
): UpdateDownloadDecision = when {
    !hasInternet -> UpdateDownloadDecision.OFFLINE
    unmetered || allowMetered -> UpdateDownloadDecision.PROCEED
    else -> UpdateDownloadDecision.CONFIRM_METERED
}
