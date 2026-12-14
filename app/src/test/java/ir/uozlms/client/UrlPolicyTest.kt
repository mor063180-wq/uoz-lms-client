package ir.uozlms.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlPolicyTest {

    @Test fun httpsStaysInApp() {
        val d = UrlPolicy.decide("https://lms.uoz.ac.ir/login")
        assertEquals(UrlPolicy.Decision.LoadInApp("https://lms.uoz.ac.ir/login"), d)
    }

    @Test fun httpUpgraded() {
        val d = UrlPolicy.decide("http://lms.uoz.ac.ir/login")
        assertEquals(UrlPolicy.Decision.LoadInApp("https://lms.uoz.ac.ir/login"), d)
    }

    @Test fun foreignHostOpensExternally() {
        val d = UrlPolicy.decide("https://evil.example/login")
        assertTrue(d is UrlPolicy.Decision.OpenExternal)
    }

    @Test fun intentFallbackTrusted() {
        val d = UrlPolicy.decide(
            "intent://vc.uoz.ac.ir/room?session=abc#Intent;scheme=adobeconnect;" +
            "S.browser_fallback_url=https%3A%2F%2Fvc.uoz.ac.ir%2Froom%3Fsession%3Dabc;end")
        assertTrue(d is UrlPolicy.Decision.LoadInApp)
        assertTrue((d as UrlPolicy.Decision.LoadInApp).url.contains("html-view=true"))
    }

    @Test fun intentWithoutFallbackDerived() {
        val d = UrlPolicy.decide(
            "intent://vc.uoz.ac.ir/room?session=abc#Intent;scheme=adobeconnect;package=com.adobe.connectpro;end")
        assertTrue(d is UrlPolicy.Decision.LoadInApp)
    }

    @Test fun customSchemeDerived() {
        val d = UrlPolicy.decide("adobeconnect://vc.uoz.ac.ir/room?session=abc")
        assertTrue(d is UrlPolicy.Decision.LoadInApp)
    }

    @Test fun playStoreFallbackNotFollowed() {
        val d = UrlPolicy.decide(
            "intent://vc.uoz.ac.ir/room#Intent;scheme=adobeconnect;" +
            "S.browser_fallback_url=https%3A%2F%2Fplay.google.com%2Fstore;end")
        assertTrue(d is UrlPolicy.Decision.LoadInApp)
        assertFalse((d as UrlPolicy.Decision.LoadInApp).url.contains("play.google"))
    }

    @Test fun foreignHandoffBlocked() {
        val d = UrlPolicy.decide("adobeconnect://evil.example/room")
        assertEquals(UrlPolicy.Decision.Block, d)
    }

    @Test fun aboutBlankPassesThrough() {
        assertEquals(UrlPolicy.Decision.PassThrough, UrlPolicy.decide("about:blank"))
    }

    @Test fun dangerousSchemesBlocked() {
        assertEquals(UrlPolicy.Decision.Block, UrlPolicy.decide("javascript:alert(1)"))
        assertEquals(UrlPolicy.Decision.Block, UrlPolicy.decide("file:///etc/passwd"))
    }

    @Test fun microphoneOnlyExactHosts() {
        assertTrue(UrlPolicy.mayUseMicrophone("lms.uoz.ac.ir"))
        assertTrue(UrlPolicy.mayUseMicrophone("vc.uoz.ac.ir"))
        assertFalse(UrlPolicy.mayUseMicrophone("uoz.ac.ir"))
        assertFalse(UrlPolicy.mayUseMicrophone("other.uoz.ac.ir"))
        assertFalse(UrlPolicy.mayUseMicrophone("anything.adobeconnect.com"))
        assertFalse(UrlPolicy.mayUseMicrophone("adobeconnect.com"))
        assertFalse(UrlPolicy.mayUseMicrophone("uoz.ac.ir.evil.example"))
        assertFalse(UrlPolicy.mayUseMicrophone(null))
    }

    @Test fun navigationAllowlistUnchanged() {
        assertTrue(UrlPolicy.isTrustedHost("other.uoz.ac.ir"))
        assertTrue(UrlPolicy.isTrustedHost("anything.adobeconnect.com"))
    }
}
