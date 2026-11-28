// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.tickets.WalletPassImport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Numbers in a Wallet pass (iOS `WalletPassImportTests.testLongNumbersKeepEveryDigit`, Publit#216): a ticket
 * number written as a number keeps every digit, and a colour with an absurd number does not fail the pass.
 */
class WalletPassNumbersTest {
    private fun pass(literal: String, colour: String = "rgb(0, 102, 214)") =
        WalletPassImport.readJson("""{"organizationName":"X","backgroundColor":"$colour",
            "barcode":{"format":"PKBarcodeFormatQR","message":"A"},
            "generic":{"secondaryFields":[{"key":"ticket","label":"Ticket","value":$literal}]}}""".toByteArray())

    @Test fun aLongTicketNumberKeepsEveryDigit() {
        assertEquals("1234567890123456789", pass("1234567890123456789").pass.reference)
        assertEquals("9007199254740993", pass("9007199254740993").pass.reference)                 // 2^53 + 1
        assertEquals("12345678901234567890", pass("12345678901234567890").pass.reference)         // above Long
        assertEquals("123456789012345678901234567890", pass("123456789012345678901234567890").pass.reference)
    }

    @Test fun otherValuesReadAsBefore() {
        assertEquals("42", pass("42").pass.reference)
        assertEquals("42", pass("42.0").pass.reference)
        assertEquals("12.5", pass("12.5").pass.reference)
        assertEquals("00123", pass("\"00123\"").pass.reference)
        assertEquals("-7", WalletPassImport.numberText("-7"))
        assertEquals("1000", WalletPassImport.numberText("1e3"))
        assertEquals("1e999", WalletPassImport.numberText("1e999"))
        // A field without a value is no value, not the word "null".
        assertNotEquals("null", pass("null").pass.reference)
    }

    @Test fun aColourWithAnAbsurdNumberDoesNotFailThePass() {
        assertEquals("0066D6", WalletPassImport.hex("rgb(0, 102, 214)"))
        assertNull(WalletPassImport.hex("rgb(300, 0, 0)"))
        assertNull(WalletPassImport.hex("rgb(99999999999999999999, 0, 0)"))
        val r = pass("42", colour = "rgb(99999999999999999999, 0, 0)")
        assertNull(r.color)
        assertNotNull(r.pass.reference)
    }
}
