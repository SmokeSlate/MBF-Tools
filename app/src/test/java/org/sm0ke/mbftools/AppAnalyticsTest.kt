package org.sm0ke.mbftools

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppAnalyticsTest {
    @Test fun onlyConfiguredEnabledBuildsSendKnownScreens() {
        assertTrue(AppAnalytics.shouldSend("site", "launch", AppAnalytics.DEFAULT_ENABLED))
        assertFalse(AppAnalytics.shouldSend("site", "launch", false))
        assertFalse(AppAnalytics.shouldSend("", "home", true))
        for (screen in listOf(null, "home?user=player", "chat", "/home", "support/log123")) {
            assertFalse(AppAnalytics.shouldSend("site", screen, true))
        }
    }
}
