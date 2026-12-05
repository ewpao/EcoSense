package com.ecosense.app.feature.update

import org.junit.Assert.assertEquals
import org.junit.Test

class UpdateDownloadPolicyTest {
    @Test fun unmeteredDownloadsWithoutExtraConfirmation() {
        assertEquals(UpdateDownloadDecision.PROCEED, decideUpdateDownload(true, true, false))
    }

    @Test fun meteredDownloadsRequireCurrentAttemptConsent() {
        assertEquals(UpdateDownloadDecision.CONFIRM_METERED, decideUpdateDownload(true, false, false))
        assertEquals(UpdateDownloadDecision.PROCEED, decideUpdateDownload(true, false, true))
    }

    @Test fun connectionSwitchRequiresConfirmationUnlessConsentAlreadyGranted() {
        assertEquals(UpdateDownloadDecision.PROCEED, decideUpdateDownload(true, true, false))
        assertEquals(UpdateDownloadDecision.CONFIRM_METERED, decideUpdateDownload(true, false, false))
        assertEquals(UpdateDownloadDecision.PROCEED, decideUpdateDownload(true, false, true))
    }

    @Test fun consentDoesNotOverrideMissingInternetConnection() {
        assertEquals(UpdateDownloadDecision.OFFLINE, decideUpdateDownload(false, false, true))
        assertEquals(UpdateDownloadDecision.OFFLINE, decideUpdateDownload(false, true, false))
    }
}
