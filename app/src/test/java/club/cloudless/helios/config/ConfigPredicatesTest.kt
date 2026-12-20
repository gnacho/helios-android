package club.cloudless.helios.config

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The two predicates answer different questions and used to be one, which is why
 * "open without saving" could not open anything: it demanded a token to perform
 * a plain navigation.
 */
class ConfigPredicatesTest {

    @Test
    fun `opening needs an address and nothing else`() {
        assertTrue(ConfigStore.canOpen("https://panelsolar.duckdns.org"))
        assertTrue(ConfigStore.canOpen("http://192.168.1.50:8080"))
    }

    @Test
    fun `opening does not need a token`() {
        // The regression this test exists for: the button bounced back to
        // Settings because the stored token was empty.
        assertTrue(ConfigStore.canOpen("https://panelsolar.duckdns.org"))
        assertFalse(ConfigStore.isConfigured("https://panelsolar.duckdns.org", ""))
    }

    @Test
    fun `without a scheme there is nothing to open`() {
        assertFalse(ConfigStore.canOpen(""))
        assertFalse(ConfigStore.canOpen("   "))
        assertFalse(ConfigStore.canOpen("panelsolar.duckdns.org"))
    }

    @Test
    fun `surrounding spaces do not decide the answer`() {
        // Settings hands over what was typed, and a trailing space from the
        // keyboard should not be the reason the app refuses to open.
        assertTrue(ConfigStore.canOpen("  https://panelsolar.duckdns.org  "))
    }

    @Test
    fun `the widget needs both because it calls the API`() {
        assertTrue(ConfigStore.isConfigured("https://panelsolar.duckdns.org", "tok"))
        assertFalse(ConfigStore.isConfigured("panelsolar.duckdns.org", "tok"))
        assertFalse(ConfigStore.isConfigured("https://panelsolar.duckdns.org", ""))
    }
}
