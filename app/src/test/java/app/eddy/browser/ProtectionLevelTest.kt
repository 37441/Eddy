package app.eddy.browser

import app.eddy.browser.data.models.CookieMode
import app.eddy.browser.data.models.ProtectionLevel
import app.eddy.browser.data.models.Settings
import org.junit.Assert.assertEquals
import org.junit.Test

class ProtectionLevelTest {
    @Test fun levelFollowsTheSwitches() {
        assertEquals(ProtectionLevel.BALANCED, ProtectionLevel.of(Settings()))
        assertEquals(ProtectionLevel.STRICT, ProtectionLevel.of(ProtectionLevel.STRICT.applyTo(Settings())))
        val custom = Settings(cookieMode = CookieMode.ALLOW_ALL)
        assertEquals(ProtectionLevel.CUSTOM, ProtectionLevel.of(custom))
        assertEquals(ProtectionLevel.BALANCED, ProtectionLevel.of(ProtectionLevel.BALANCED.applyTo(custom)))
    }
}
