// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit

import io.github.elija7580.publit.core.LatLon
import io.github.elija7580.publit.data.FavoritesStore
import io.github.elija7580.publit.data.GeocodeMatch
import io.github.elija7580.publit.data.PlaceRole
import io.github.elija7580.publit.data.SavedPlace
import io.github.elija7580.publit.data.SearchBias
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Publit#255 (iOS #112, `BerlinPlaceSearchTests`): looking up a street in Berlin started with stops in
 * other towns and missed the stops spelt "…str.". The fixtures are real Transitous answers
 * (`/api/v1/geocode`, biased to central Berlin like the app does), recorded on 29 Nov 2026. Same files as on iOS.
 */
class PlaceSearchBiasTest {
    private val berlin: LatLon = LatLon(52.52, 13.40)
    private val json: Json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }

    private fun geocode(name: String): List<GeocodeMatch> =
        json.decodeFromString(ListSerializer(GeocodeMatch.serializer()), javaClass.classLoader!!.getResource("$name.json")!!.readText())

    private fun nearBeforeFar(hits: List<GeocodeMatch>): Boolean {
        val far: List<Boolean> = hits.map { SearchBias.isFar(it, berlin) }
        val firstFar: Int = far.indexOf(true)
        return firstFar < 0 || !far.subList(firstFar, far.size).contains(false)
    }

    // Order with recorded answers

    @Test fun torstrListsBerlinBeforeOtherTowns() {
        val router: List<GeocodeMatch> = geocode("geocode_berlin_torstr")
        assertEquals(15, router.size)
        assertFalse("the router's own order mixes Berlin and other towns", nearBeforeFar(router))
        val hits: List<GeocodeMatch> = SearchBias.nearFirst(router, berlin)
        assertTrue("a hit in Berlin after one in another town", nearBeforeFar(hits))
        assertEquals("Torstraße", hits[0].name)
        assertTrue(hits[0].subtitle.contains("Berlin"))
        assertFalse(SearchBias.isFar(hits[0], berlin))
        // Nothing lost, nothing added, and each group keeps the router's order.
        assertEquals(router.size, hits.size)
        assertEquals(router.filter { !SearchBias.isFar(it, berlin) } + router.filter { SearchBias.isFar(it, berlin) }, hits)
        val ulm: Int = hits.indexOfFirst { it.name == "Ulm Torstraße" }
        assertTrue(ulm > 0)
        assertTrue(SearchBias.isFar(hits[ulm], berlin))
        assertTrue(hits.subList(0, ulm).none { SearchBias.isFar(it, berlin) })
    }

    /** Without an anchor nothing is "far": the order stays as the router gave it. */
    @Test fun withoutAnAnchorTheOrderIsUnchanged() {
        val router: List<GeocodeMatch> = geocode("geocode_berlin_torstr")
        assertEquals(router, SearchBias.nearFirst(router, null))
        assertEquals(router, SearchBias.nearFirst(router, LatLon(Double.NaN, 13.40)))
    }

    /** Berlin's stops are named "Friedrichstr."; the full spelling finds no stop there. */
    @Test fun friedrichstrasseFindsTheBerlinStation() {
        val full: List<GeocodeMatch> = geocode("geocode_berlin_friedrichstrasse")
        val shortStops: List<GeocodeMatch> = geocode("geocode_berlin_friedrichstr_stops")
        assertTrue("the full spelling finds no Berlin stop", full.none { it.isStop && !SearchBias.isFar(it, berlin) })
        assertTrue(shortStops.all { it.isStop })

        val hits: List<GeocodeMatch> = SearchBias.nearFirst(SearchBias.adding(shortStops, full), berlin)
        val station: Int = hits.indexOfFirst { it.isStop && it.name == "S+U Friedrichstr. Bhf (Berlin)" }
        assertTrue("the Berlin station is listed", station >= 0)
        val firstFar: Int = hits.indexOfFirst { SearchBias.isFar(it, berlin) }
        assertTrue("there are stops in other towns", firstFar >= 0)
        assertTrue("the Berlin station before every other town", station < firstFar)
        assertTrue(nearBeforeFar(hits))
        // The stop in Munich, all the full spelling used to find, comes after everything in and around Berlin.
        val munich: Int = hits.indexOfFirst { it.isStop && it.name == "Friedrichstraße" }
        assertTrue(munich > hits.indexOfLast { !SearchBias.isFar(it, berlin) })
        // What the first answer found stays in front, in its order.
        assertEquals(full, hits.subList(0, full.size))
        assertEquals(hits.size, hits.distinct().size)
        assertEquals(full.size + shortStops.size, hits.size)
    }

    @Test fun addingNeverRepeatsAPlace() {
        val full: List<GeocodeMatch> = geocode("geocode_berlin_friedrichstrasse")
        val shortStops: List<GeocodeMatch> = geocode("geocode_berlin_friedrichstr_stops")
        val once: List<GeocodeMatch> = SearchBias.adding(shortStops, full)
        assertEquals(once, SearchBias.adding(shortStops, once))
        assertEquals(once, SearchBias.adding(shortStops + shortStops, full))
        assertEquals(full, SearchBias.adding(emptyList(), full))
        assertEquals(shortStops, SearchBias.adding(shortStops, emptyList()))
        // Addresses come without an ID: two streets with the same name are still two places.
        val torstr: List<GeocodeMatch> = geocode("geocode_berlin_torstr")
        val noId: List<GeocodeMatch> = torstr.filter { it.id.isEmpty() }
        assertEquals(3, noId.size)
        assertEquals(noId, SearchBias.adding(noId, emptyList()))
        assertEquals(torstr, SearchBias.adding(noId, torstr))
    }

    // Spelling and anchor

    @Test fun abbreviatedSpelling() {
        assertEquals("Friedrichstr.", SearchBias.abbreviated("Friedrichstraße"))
        assertEquals("Oranienstr. 25", SearchBias.abbreviated("Oranienstrasse 25"))
        assertEquals("Karl-Marx-str.", SearchBias.abbreviated("Karl-Marx-Straße"))
        assertEquals("Friedrichstr., Berlin", SearchBias.abbreviated("FriedrichSTRASSE, Berlin"))
        assertNull(SearchBias.abbreviated("Torstr"))
        assertNull("only the word ending, not a longer word", SearchBias.abbreviated("Straßenbahnhof"))
        assertNull(SearchBias.abbreviated(""))
    }

    @Test fun anchorFallsBackToSavedPlaces() {
        val home: LatLon = LatLon(52.5, 13.4)
        assertEquals(berlin, SearchBias.anchor(berlin, listOf(home)))
        assertEquals(home, SearchBias.anchor(null, listOf(home)))
        assertEquals(home, SearchBias.anchor(null, listOf(LatLon(Double.NaN, 0.0), home)))
        assertEquals(home, SearchBias.anchor(LatLon(Double.NaN, 13.4), listOf(home)))
        assertNull(SearchBias.anchor(null, emptyList()))
        assertNull(SearchBias.anchor(null, listOf(LatLon(Double.NaN, 0.0))))
    }

    /** Home, Work, then saved places (no saved stops), whatever their order in the saved list. */
    @Test fun savedPlacesAnchorInTheOrderHomeWorkPlaces() {
        val items: List<SavedPlace> = listOf(
            SavedPlace("p", "Café", null, 52.49, 13.42),
            SavedPlace("s", "Ulm Hbf", null, 48.40, 9.98, stopId = "s"),
            SavedPlace("w", "Office", null, 52.53, 13.38, role = PlaceRole.WORK),
            SavedPlace("h", "Flat", null, 52.50, 13.40, role = PlaceRole.HOME),
        )
        assertEquals(listOf(LatLon(52.50, 13.40), LatLon(52.53, 13.38), LatLon(52.49, 13.42)), FavoritesStore.State(items).anchors)
        assertEquals(emptyList<LatLon>(), FavoritesStore.State().anchors)
    }

    @Test fun farMeansAnotherTown() {
        val router: List<GeocodeMatch> = geocode("geocode_berlin_torstr")
        val ulm: GeocodeMatch = router.first { it.name == "Ulm Torstraße" }
        val mitte: GeocodeMatch = router.first { it.name == "Torstraße" }
        assertTrue(SearchBias.isFar(ulm, berlin))
        assertFalse(SearchBias.isFar(mitte, berlin))
        assertFalse(SearchBias.isFar(ulm, null))
        assertFalse(SearchBias.isFar(ulm, LatLon(Double.NaN, 13.40)))
        assertEquals(40_000.0, SearchBias.FAR_DISTANCE, 0.0)
    }
}
