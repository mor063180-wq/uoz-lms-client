package ir.uozlms.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLogTest {

    @Test fun queryAndFragmentDropped() {
        assertEquals(
            "https://vc.uoz.ac.ir/room?…",
            AppLog.redactUrl("https://vc.uoz.ac.ir/room?session=SECRET#x")
        )
    }

    @Test fun plainUrlUnchanged() {
        assertEquals(
            "https://lms.uoz.ac.ir/login",
            AppLog.redactUrl("https://lms.uoz.ac.ir/login")
        )
    }

    @Test fun scrubHidesSessionValues() {
        val out = AppLog.scrub("join https://vc.uoz.ac.ir/r?session=SECRET failed token=abc123")
        assertFalse(out.contains("SECRET"))
        assertFalse(out.contains("abc123"))
    }

    @Test fun sessionIdKeyValueMasked() {
        val out = AppLog.scrub("failed sessionId=abc123def456 retry")
        assertFalse(out.contains("abc123def456"))
        assertTrue(out.contains("sessionId=***"))
    }

    @Test fun jsonSessionMasked() {
        val out = AppLog.scrub("""payload {"session":"s3cr3t-value","ok":true}""")
        assertFalse(out.contains("s3cr3t-value"))
    }

    @Test fun jsessionIdMasked() {
        val out = AppLog.scrub("JSESSIONID=ABCDEF123456; Path=/")
        assertFalse(out.contains("ABCDEF123456"))
    }

    @Test fun bearerMasked() {
        val out = AppLog.scrub("Authorization: Bearer abc.def.ghi123456789")
        assertFalse(out.contains("abc.def.ghi123456789"))
        // Bearer masked first, then the Authorization key-value masks
        // the word Bearer itself; either way no credential survives.
        assertTrue(out.contains("***"))
    }

    @Test fun urlUserInfoStripped() {
        val out = AppLog.redactUrl("https://user:pass123@lms.uoz.ac.ir/login")
        assertFalse(out.contains("user"))
        assertFalse(out.contains("pass123"))
        assertTrue(out.startsWith("https://lms.uoz.ac.ir/login"))
    }

    @Test fun resetTokenPathSegmentMasked() {
        val out = AppLog.redactUrl(
            "https://lms.uoz.ac.ir/reset/9f8e7d6c5b4a3210fedcba9876543210"
        )
        assertFalse(out.contains("9f8e7d6c5b4a3210fedcba9876543210"))
        assertTrue(out.contains("/reset/***"))
    }

    @Test fun shortResetTokenPathSegmentMasked() {
        val out = AppLog.redactUrl("https://lms.uoz.ac.ir/reset/shorttoken1")
        assertFalse(out.contains("shorttoken1"))
    }

    @Test fun semicolonPathParamStripped() {
        val out = AppLog.redactUrl("https://lms.uoz.ac.ir/home;jsessionid=ABC123XYZ")
        assertFalse(out.contains("ABC123XYZ"))
        assertFalse(out.contains("jsessionid"))
        assertTrue(out.startsWith("https://lms.uoz.ac.ir/home"))
    }

    @Test fun cookieHeaderMasked() {
        val out = AppLog.scrub("Cookie: theme=dark; auth=xyz987; other=1")
        assertFalse(out.contains("xyz987"))
        assertFalse(out.contains("theme=dark"))
    }

    @Test fun longTokenRunMasked() {
        val out = AppLog.scrub("value aaaaaaaaaaaaaaaaaaaaaaaaaaaa end")
        assertFalse(out.contains("aaaaaaaaaaaaaaaaaaaaaaaaaaaa"))
    }

    @Test fun newlinesFlattenedAndCapped() {
        val out = AppLog.scrub("line1\nline2\r\n" + "x".repeat(1000))
        assertFalse(out.contains("\n"))
        assertFalse(out.contains("\r"))
        assertTrue(out.length <= 400)
    }

    @Test fun normalTextSurvives() {
        val out = AppLog.scrub("page finished https://lms.uoz.ac.ir/ classes=7")
        assertTrue(out.contains("https://lms.uoz.ac.ir/"))
        assertTrue(out.contains("classes=7"))
    }
}
