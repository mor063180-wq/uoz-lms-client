package ir.uozlms.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtractionPolicyTest {

    @Test fun dashboardLikePaths() {
        assertTrue(ExtractionPolicy.isDashboardLike("https://lms.uoz.ac.ir/"))
        assertTrue(ExtractionPolicy.isDashboardLike("https://lms.uoz.ac.ir/Dashboard"))
        assertTrue(ExtractionPolicy.isDashboardLike("https://lms.uoz.ac.ir/Student/Classes"))
        assertFalse(ExtractionPolicy.isDashboardLike("https://lms.uoz.ac.ir/Identity/Account/Login"))
        assertFalse(ExtractionPolicy.isDashboardLike("https://lms.uoz.ac.ir/Exam/Start/5"))
    }

    @Test fun classesSectionUrlCountsAsDashboardLike() {
        assertTrue(
            ExtractionPolicy.isDashboardLike(
                "https://lms.uoz.ac.ir/Panel/MyList",
                "https://lms.uoz.ac.ir/Panel/MyList?x=1"
            )
        )
    }

    @Test fun sensitiveAndAssetLinksDropped() {
        assertNull(ExtractionPolicy.safeStoredUrl("https://lms.uoz.ac.ir/join?session=abc"))
        assertNull(ExtractionPolicy.safeStoredUrl("https://lms.uoz.ac.ir/room/token/abc"))
        assertNull(ExtractionPolicy.safeStoredUrl("https://lms.uoz.ac.ir/assets/app.css"))
        assertNull(ExtractionPolicy.safeStoredUrl("https://lms.uoz.ac.ir/img/logo.png"))
    }

    @Test fun storedUrlKeepsBenignQueryDropsFragment() {
        assertEquals(
            "https://lms.uoz.ac.ir/Course/Details?id=5",
            ExtractionPolicy.safeStoredUrl("https://lms.uoz.ac.ir/Course/Details?id=5#top")
        )
        assertNull(
            ExtractionPolicy.safeStoredUrl("https://lms.uoz.ac.ir/Course/Details?sid=abc")
        )
    }

    @Test fun dedupeKeyIgnoresQuery() {
        assertEquals(
            ExtractionPolicy.dedupeKey("https://lms.uoz.ac.ir/Classes?a=1"),
            ExtractionPolicy.dedupeKey("https://lms.uoz.ac.ir/Classes?b=2")
        )
    }

    @Test fun smallerListDoesNotWipeLargerOffDashboard() {
        assertFalse(ExtractionPolicy.mayReplaceCourses(2, 7, dashboardLike = false))
        assertTrue(ExtractionPolicy.mayReplaceCourses(2, 7, dashboardLike = true))
        assertTrue(ExtractionPolicy.mayReplaceCourses(7, 7, dashboardLike = false))
        assertTrue(ExtractionPolicy.mayReplaceCourses(3, 0, dashboardLike = false))
        assertFalse(ExtractionPolicy.mayReplaceCourses(0, 7, dashboardLike = true))
    }

    @Test fun studentNameCleaning() {
        assertEquals("نام نمونه", ExtractionPolicy.cleanStudentName(" نام نمونه عزیز "))
        assertNull(ExtractionPolicy.cleanStudentName("کلاس های من"))
        assertNull(ExtractionPolicy.cleanStudentName("ترم 1403"))
        assertNull(ExtractionPolicy.cleanStudentName(""))
    }
}

class DownloadPolicyTest {

    @Test fun filenameSanitised() {
        assertEquals("file.pdf", DownloadPolicy.sanitiseFilename("../../file.pdf"))
        assertEquals("file.pdf", DownloadPolicy.sanitiseFilename("..\\file.pdf"))
        assertEquals("download.bin", DownloadPolicy.sanitiseFilename("..."))
        assertEquals("download.bin", DownloadPolicy.sanitiseFilename(null))
        assertFalse(DownloadPolicy.sanitiseFilename("a/b:c.pdf").contains("/"))
        assertFalse(DownloadPolicy.sanitiseFilename("a/b:c.pdf").contains(":"))
    }

    @Test fun longFilenameCappedKeepingExtension() {
        val name = DownloadPolicy.sanitiseFilename("a".repeat(200) + ".pdf")
        assertTrue(name.length <= 120)
        assertTrue(name.endsWith(".pdf"))
    }
}
