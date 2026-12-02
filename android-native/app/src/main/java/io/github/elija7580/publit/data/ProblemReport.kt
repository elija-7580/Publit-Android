// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich

package io.github.elija7580.publit.data

import java.net.URLEncoder

/**
 * "Report a problem" (Settings → Community, as on iOS): an email to support or a GitHub issue, each with
 * version and device filled in. Email needs no account (tester feedback 2 Dec 2026: "where can I report minor bugs?").
 */
object ProblemReport {
    const val SUPPORT_EMAIL = "support@publit.eu"
    const val REPOSITORY = "https://github.com/elija-7580/Publit-Android"

    /** "Publit 1.2.0 · Google Pixel 8 · Android 15": under every report. */
    fun footer(version: String, device: String, android: String): String = "Publit $version · $device · Android $android"

    fun subject(version: String): String = "Publit $version: problem"

    fun mailBody(footer: String): String = "What happened?\n\n\nWhat did you expect?\n\n\n---\n$footer\n"

    /** mailto: with subject and body; spaces as %20 (mail apps show a "+" literally). */
    fun mailUri(version: String, footer: String): String =
        "mailto:$SUPPORT_EMAIL?subject=${encode(subject(version))}&body=${encode(mailBody(footer))}"

    /** A new GitHub issue with the same facts filled in. */
    fun issueUrl(footer: String): String {
        val body = "**What happened?**\n\n\n**What did you expect?**\n\n\n---\n$footer\n" +
            "If you can, attach the file from Settings → Diagnostics → Share diagnostics."
        return "$REPOSITORY/issues/new?body=${encode(body)}"
    }

    private fun encode(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
