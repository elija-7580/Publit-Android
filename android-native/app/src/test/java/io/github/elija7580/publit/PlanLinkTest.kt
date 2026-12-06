// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.core.LatLon
import io.github.elija7580.publit.data.PlanLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Links from Shortcuts and automation apps: publit://plan?to=…[&from=…] (iOS DeepLink.plan). */
class PlanLinkTest {
    @Test fun destinationOnlyStartsHere() {
        val l = PlanLink.parse("to=mega%20mall")!!
        assertNull(l.from)
        assertEquals("mega mall", l.to.text)
        assertNull(l.to.at)
    }

    @Test fun googleMapsNamesAndCoordinates() {
        val l = PlanLink.parse("api=1&origin=44.4268,%2026.1025&destination=SAS%20gym&travelmode=transit")!!
        assertEquals(LatLon(44.4268, 26.1025), l.from!!.at)
        assertEquals("SAS gym", l.to.text)
    }

    @Test fun placeNameIsADestination() {
        val l = PlanLink.parse("name=Wien%20Hbf", host = "place")!!
        assertNull(l.from)
        assertEquals("Wien Hbf", l.to.text)
    }

    @Test fun destinationRequired() {
        assertNull(PlanLink.parse("from=Wien"))
        assertNull(PlanLink.parse("to="))
        assertNull(PlanLink.parse(null))
        assertNull(PlanLink.end("95,10")?.at)
    }

    @Test fun startAtThePhoneIsHere() {
        assertTrue(PlanLink.isHere(LatLon(48.2, 16.37), LatLon(48.2005, 16.3708)))
        assertFalse(PlanLink.isHere(LatLon(48.2, 16.37), LatLon(48.21, 16.37)))
        assertFalse(PlanLink.isHere(LatLon(48.2, 16.37), null))
    }
}
