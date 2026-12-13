package ir.uozlms.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
