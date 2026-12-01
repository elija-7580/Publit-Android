// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.data.PlanQuickFilter
import io.github.elija7580.publit.data.RouteOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** One-tap filters above the routes and "Bike on board" (iOS PlanUpgradeTests). */
class PlanQuickFilterTest {
    @Test fun everyFilterTogglesItsOptionAndBackToTheDefault() {
        val plain = RouteOptions()
        for (f in PlanQuickFilter.entries) {
            assertFalse(f.name, f.isOn(plain))
            val on = f.toggled(plain)
            assertTrue(f.name, f.isOn(on))
            assertFalse(f.name, on.isDefault)
            assertTrue(f.name, f.toggled(on).isDefault)
        }
    }

    @Test fun offGoesBackToTheDefaultNotACustomValue() {
        var o = RouteOptions(maxTransfers = 1)
        assertFalse(PlanQuickFilter.DIRECT.isOn(o))
        o = PlanQuickFilter.DIRECT.toggled(o)
        assertEquals(0, o.maxTransfers)
        assertNull(PlanQuickFilter.DIRECT.toggled(o).maxTransfers)
        val walk = RouteOptions(maxWalkMinutes = 5)
        assertTrue(PlanQuickFilter.LESS_WALKING.isOn(walk))
        assertEquals(RouteOptions.DEFAULT_WALK, PlanQuickFilter.LESS_WALKING.toggled(walk).maxWalkMinutes)
    }

    @Test fun switchedOnFiltersComeFirst() {
        val o = RouteOptions(bikeAlong = true)
        assertEquals(PlanQuickFilter.BIKE_ALONG, PlanQuickFilter.ordered(o).first())
        assertEquals(PlanQuickFilter.entries.toList(), PlanQuickFilter.ordered(RouteOptions()))
    }
}
