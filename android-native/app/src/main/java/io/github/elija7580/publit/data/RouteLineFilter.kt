// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.data

/**
 * "Only routes with this line" (wish #48, Publit#323, iOS RouteLineFilter): the rider picks the line they want to
 * ride ("4", "U3", "S45") and Plan lists only routes that ride it. MOTIS has no line filter, so the routes it finds
 * are filtered here, and when a page has too few of them, later pages are asked for too ([EXTRA_PAGES]).
 */
object RouteLineFilter {
    /** Routes with the line to aim for before showing the list. */
    const val WANTED = 3
    /** Later pages asked for at most, on top of the first, to find routes with the line. */
    const val EXTRA_PAGES = 3
    /** Longest line name taken from the text field. */
    const val MAX_LENGTH = 24

    /** Words in front of a line number that riders and feeds add or leave out: "Bus 4" is line 4. Only taken off
     *  when a number follows ("STRAND" stays). */
    private val genericPrefixes = listOf("NACHTBUS", "METROBUS", "BUS", "TRAM", "STR", "STB", "LINIE", "LINE", "LINEA", "LÍNEA", "LIGNE", "LINJE")

    /** The text from the field: trimmed and shortened, null when nothing is left. */
    fun cleaned(input: String): String? {
        val s = input.trim()
        if (s.isEmpty() || normalized(s) == null) return null
        return s.take(MAX_LENGTH)
    }

    /** A line name to compare: upper case, letters and digits only ("U 3", "u3" and "U-3" are "U3"), without a
     *  generic word before a number ("Bus 4" is "4"). Null when nothing is left. */
    fun normalized(raw: String?): String? {
        if (raw == null) return null
        val id = raw.uppercase().filter { it.isLetterOrDigit() }
        if (id.isEmpty()) return null
        for (prefix in genericPrefixes) {
            if (id.startsWith(prefix)) {
                val rest = id.substring(prefix.length)
                if (rest.isNotEmpty() && rest[0].isDigit()) return rest
            }
        }
        return id
    }

    /** Every name a ride goes by: short name, display name, train number, the Paris "3bis" name of "3B" and the
     *  Austrian line ("REX 3") behind a train number (iOS TransitLabels.lineName / line(fromRouteId:)). */
    fun names(short: String?, display: String?, tripShort: String?, mode: String, routeId: String?): List<String> =
        listOfNotNull(short, display, tripShort, metroBis(short, mode), metroBis(display, mode), austrianLine(routeId))

    /** Whether a ride with these names is the line the rider asked for. */
    fun matches(names: List<String>, line: String): Boolean {
        val wanted = normalized(line) ?: return true
        return names.any { normalized(it) == wanted }
    }

    fun matches(leg: Leg, line: String): Boolean =
        leg.isTransit && matches(names(leg.routeShortName, leg.displayName, leg.tripShortName, leg.mode, leg.routeId), line)

    /** A route rides the line somewhere on the way. Walking the whole way never does. */
    fun rides(route: Itinerary, line: String): Boolean = route.legs.any { matches(it, line) }

    /** The routes that ride the line, in their order; all of them without a line. */
    fun filter(list: List<Itinerary>, line: String?): List<Itinerary> {
        if (line == null || normalized(line) == null) return list
        return list.filter { rides(it, line) }
    }

    /** Ask for another later page: fewer routes with the line than wanted, a page left and requests to spare. */
    fun needsMore(found: Int, pagesAsked: Int, hasCursor: Boolean): Boolean =
        hasCursor && found < WANTED && pagesAsked < EXTRA_PAGES

    /** Paris publishes its short metro lines as "3B" and "7B"; riders know them as "3bis" and "7bis". */
    private fun metroBis(raw: String?, mode: String): String? {
        if (raw == null || (mode != "SUBWAY" && mode != "METRO")) return null
        if (raw.length < 2 || !raw.endsWith("B") || !raw.dropLast(1).all { it.isDigit() }) return null
        return raw.dropLast(1) + "bis"
    }

    /** The Austrian rail feed puts the train number in the short name; the line is in the route ID:
     *  `at-Railway-…_3-R44-N-…` is "R 44", `…_2-RX3-W-…` is "REX 3". */
    private fun austrianLine(routeId: String?): String? {
        if (routeId == null || !routeId.startsWith("at-Railway-")) return null
        val underscore = routeId.indexOf('_').takeIf { it >= 0 } ?: return null
        val parts = routeId.substring(underscore + 1).split("-", limit = 3)
        if (parts.size != 3 || parts[0].isEmpty() || !parts[0].all { it.isDigit() }) return null
        val token = parts[1]
        for ((code, label) in listOf("RX" to "REX", "R" to "R")) {
            if (!token.startsWith(code)) continue
            val number = token.substring(code.length)
            if (number.isEmpty() || number.length > 3 || !number.all { it.isDigit() }) return null
            return "$label $number"
        }
        return null
    }
}
