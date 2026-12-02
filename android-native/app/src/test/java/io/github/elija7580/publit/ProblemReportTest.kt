// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit

import io.github.elija7580.publit.data.ProblemReport
import java.net.URLDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProblemReportTest {
    private val footer = ProblemReport.footer("1.2.0", "Google Pixel 8", "15")

    @Test fun mailGoesToSupportWithVersionAndDevice() {
        val uri = ProblemReport.mailUri("1.2.0", footer)
        assertTrue(uri.startsWith("mailto:support@publit.eu?subject="))
        assertFalse("spaces must not become +", uri.contains("+"))
        val body = URLDecoder.decode(uri.substringAfter("&body="), "UTF-8")
        assertTrue(body.contains("Publit 1.2.0 · Google Pixel 8 · Android 15"))
        assertEquals("Publit 1.2.0: problem", URLDecoder.decode(uri.substringAfter("subject=").substringBefore("&"), "UTF-8"))
    }

    @Test fun issueOpensANewIssueInTheAndroidRepository() {
        val url = ProblemReport.issueUrl(footer)
        assertTrue(url.startsWith("https://github.com/elija-7580/Publit-Android/issues/new?body="))
        assertTrue(URLDecoder.decode(url.substringAfter("body="), "UTF-8").contains("Android 15"))
    }
}
