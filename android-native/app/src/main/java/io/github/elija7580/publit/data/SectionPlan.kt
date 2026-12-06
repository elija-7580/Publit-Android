// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.data

import io.github.elija7580.publit.core.L10n
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** How one section of a journey planned section by section is travelled (SectionMode on iOS, #144). */
@Serializable
enum class SectionMode(val streetMode: String?) {
    @SerialName("transit") TRANSIT(null), @SerialName("walk") WALK("WALK"), @SerialName("bike") BIKE("BIKE"), @SerialName("car") CAR("CAR");

    val title: String get() = when (this) {
        TRANSIT -> L10n.t("Public transport")
        WALK -> L10n.t("On foot")
        BIKE -> L10n.t("By bike")
        CAR -> L10n.t("By car")
    }
}

/**
 * What one section asks of the router on top of the user's own route options (iOS SectionOptions, Plan in sections,
 * Dec 2026): one part of a journey without long-distance trains or coaches, with the bike on board, step-free, or
 * with fewer changes, while the other parts go as usual. Only restricts: what the route options already leave out
 * stays out. Stored in drafts; keys missing in an older draft keep their defaults.
 */
@Serializable
data class SectionOptions(
    val noLongDistanceTrains: Boolean = false,
    val noCoaches: Boolean = false,
    val bikeAlong: Boolean = false,
    val stepFree: Boolean = false,
    /** At most this many changes in this section; null: as in the route options. */
    val maxTransfers: Int? = null,
) {
    val isDefault: Boolean get() = this == SectionOptions()

    /** The route options for this section's search. */
    fun applied(base: RouteOptions): RouteOptions {
        var o = base
        if (noLongDistanceTrains) o = o.copy(regionalOnly = true)
        if (noCoaches) o = o.copy(noCoaches = true)
        if (bikeAlong) o = o.copy(bikeAlong = true)
        if (stepFree) o = o.copy(wheelchair = true)
        if (maxTransfers != null) o = o.copy(maxTransfers = maxTransfers)
        return o
    }

    companion object {
        /**
         * The route options for a section by public transport: the user's own, walking to the first stop (iOS
         * SectionPlanModel.sectionBase, Dec 2026). Park & Ride and shared bikes made every section a search of up to
         * half a minute, one after the other, and a car or a rented bike is not waiting at a place in between anyway.
         * A section by car or bike is its own way to travel.
         */
        fun sectionBase(options: RouteOptions): RouteOptions = options.copy(firstMile = FirstMile.WALK, sharing = false)
    }

    /** One line under the section while something is set, e.g. "Without long-distance trains · Direct only". */
    val summary: String?
        get() {
            val parts = mutableListOf<String>()
            if (noLongDistanceTrains) parts += L10n.t("Without long-distance trains")
            if (noCoaches) parts += L10n.t("Without long-distance buses")
            maxTransfers?.let { parts += if (it == 0) L10n.t("Direct only") else L10n.f("Changes: up to %lld", it) }
            if (stepFree) parts += L10n.t("Step-free")
            if (bikeAlong) parts += L10n.t("Bike on board")
            return if (parts.isEmpty()) null else parts.joinToString(" · ")
        }
}

/**
 * Plan in sections (SectionPlanModel on iOS): places in order, a way to travel between each two and a stay
 * at the places in between. Each section is searched from when the one in front arrives plus the stay;
 * together they are one route. Pure logic, the screen holds the state.
 */
object SectionPlan {
    const val DEFAULT_STAY = 5
    val STAYS = listOf(0, 5, 10, 15, 30, 60, 120, 180)
    /** Start, destination and up to four places in between. */
    const val MAX_STOPS = 6
    /** After a night: on at this hour the next day, unless a time is set. */
    const val MORNING_HOUR = 9
    /** From a ride to a ride at least this long (seconds), plus the walk between the two. */
    const val MINIMUM_CHANGE_TIME = 180
    /** Walking pace for the way between where one section arrives and the next leaves (m/s, detours included). */
    const val CHANGE_WALK_SPEED = 1.0
    /** How long before the ticket's ride the way there is searched from (seconds). */
    const val LEAD_FOR_TICKET = 3 * 3600L

    /** What can be taken: leaves at `time` or later, not cancelled, rides only for public transport,
     *  the same rides once, earliest arrival first. */
    fun usable(found: List<Itinerary>, notBefore: Instant, mode: SectionMode): List<Itinerary> {
        val seen = HashSet<String>()
        return found
            .filter { it.legs.isNotEmpty() && !it.startTime.isBefore(notBefore.minusSeconds(30)) && !it.isCancelled }
            .filter { mode != SectionMode.TRANSIT || !it.isDirect }
            .filter { seen.add(it.routeKey) }
            .sortedWith(compareBy<Itinerary>({ it.endTime }, { it.startTime }))
    }

    /** When a section may start: `start` for the first, else the arrival in front plus the stay (minutes); with a set
     *  time to leave ([leaveAt], iOS Stop.leaveAt) that time instead, or the arrival when that is later. */
    fun earliest(index: Int, start: Instant, arrivalBefore: Instant?, stay: Int, leaveAt: Instant? = null): Instant? {
        if (index == 0) return start
        val arrival = arrivalBefore ?: return null
        if (leaveAt != null) return if (leaveAt.isAfter(arrival)) leaveAt else arrival
        return arrival.plusSeconds(stay * 60L)
    }

    /** The whole journey at a glance (iOS SectionPlanModel.Summary): first departure, last arrival, the rides,
     *  the changes between them (also where one section's ride meets the next one's), the time at the stops, the
     *  calendar days it touches (1: all on one day) and the sections' fares added up ([price]). */
    data class Summary(val start: Instant, val end: Instant, val rides: Int, val changes: Int, val stayedSeconds: Long,
                       val days: Int = 1, val price: FareEstimate? = null) {
        val durationSeconds: Long get() = end.epochSecond - start.epochSecond
    }

    fun summary(chosen: List<Itinerary>, zone: ZoneId = ZoneId.systemDefault()): Summary? {
        val first = chosen.firstOrNull() ?: return null
        val last = chosen.last()
        val rides = chosen.sumOf { r -> r.legs.count { it.isTransit } }
        val stayed = chosen.zipWithNext().sumOf { (a, b) -> maxOf(0L, b.startTime.epochSecond - a.endTime.epochSecond) }
        return Summary(first.startTime, last.endTime, rides, maxOf(0, rides - 1), stayed,
            days = dayCount(first.startTime, last.endTime, zone), price = price(chosen))
    }

    /** The fare of the whole journey: the sections' fares added up. Sections on foot, by bike or by car cost nothing
     *  here; null when a section with a ride has no fare or the currencies differ. */
    fun price(chosen: List<Itinerary>): FareEstimate? = sum(chosen.filter { it.transitLegs.isNotEmpty() }.map { Fares.estimate(it) })

    fun sum(fares: List<FareEstimate?>): FareEstimate? {
        var total = BigDecimal.ZERO
        var currency: String? = null
        for (fare in fares) {
            if (fare == null || (currency != null && currency != fare.currency)) return null
            currency = fare.currency
            total += BigDecimal.valueOf(fare.amount)
        }
        return currency?.let { FareEstimate(total.toDouble(), it) }
    }

    /** [MORNING_HOUR] o'clock on the day after [date]. */
    fun nextMorning(date: Instant, zone: ZoneId): Instant =
        date.atZone(zone).toLocalDate().plusDays(1).atTime(MORNING_HOUR, 0).atZone(zone).toInstant()

    /** Calendar days from [start] to [end], both counted (the same day: 1). */
    fun dayCount(start: Instant, end: Instant, zone: ZoneId): Int =
        ChronoUnit.DAYS.between(start.atZone(zone).toLocalDate(), end.atZone(zone).toLocalDate()).toInt() + 1

    /** From a ride to a ride: [MINIMUM_CHANGE_TIME] plus walking from where one arrives to where the next leaves (a walk
     *  the sections do not include). Anything else (on foot, by bike, by car, or a section that starts with its own
     *  walk) needs nothing extra. Seconds. */
    fun minimumChange(a: Itinerary, b: Itinerary): Int {
        val last = a.legs.lastOrNull() ?: return 0
        val first = b.legs.firstOrNull() ?: return 0
        if (!last.isTransit || !first.isTransit) return 0
        val meters = last.to.coordinate.distanceTo(first.from.coordinate)
        val walk = if (meters > 50) Math.round(meters / CHANGE_WALK_SPEED).toInt() else 0
        return MINIMUM_CHANGE_TIME + walk
    }

    /** Where a route stops on the way (iOS SectionPlanModel.changePoints): where it changes and every stop of its
     *  rides, in order, the same station once. The ends are left out. */
    fun changePoints(route: Itinerary): List<Place> {
        val result = mutableListOf<Place>()
        val seen = HashSet<String>()
        val rides = route.legs.filter { it.isTransit }
        rides.forEachIndexed { i, leg ->
            val stops = leg.intermediateStops.orEmpty().toMutableList()
            if (i < rides.size - 1) stops += leg.to
            if (i > 0) stops.add(0, leg.from)
            for (p in stops) if (seen.add(StopGrouping.normalizedName(p.name))) result += p
        }
        return result
    }

    /** The sections one after the other as one route (RouteBuilder.chain on iOS); null when one does not fit. */
    fun chain(sections: List<Itinerary>): Itinerary? {
        val legs = mutableListOf<Leg>()
        for (s in sections) {
            if (!RouteBuilder.fits(s, legs)) return null
            legs += s.legs
        }
        return RouteBuilder.make(legs)
    }
}

/**
 * A journey planned in sections, kept to open again later (iOS SectionPlanDraft, Dec 2026): the places in order with
 * their stays, set times, nights and "Be there by", and per section the way to travel and its options. No routes:
 * they are searched again when it is opened.
 */
@Serializable
data class SectionPlanDraft(
    val id: String,
    val savedAt: ApiInstant,
    val stops: List<Stop>,
    val sections: List<Section>,
    /** When the journey starts; null: it leaves when opened. */
    val date: ApiInstant? = null,
) {
    /** A place: where the phone is ([here]) or a named point. */
    @Serializable
    data class Place(val here: Boolean = false, val name: String = "", val lat: Double = 0.0, val lon: Double = 0.0) {
        val title: String get() = if (here) L10n.t("Current location") else name
    }

    @Serializable
    data class Stop(val place: Place? = null, val stay: Int = SectionPlan.DEFAULT_STAY, val leaveAt: ApiInstant? = null,
                    val arriveBy: ApiInstant? = null, val overnight: Boolean = false)

    @Serializable
    data class Section(val mode: SectionMode = SectionMode.TRANSIT, val options: SectionOptions = SectionOptions())

    /** "Vienna → Linz → Salzburg". */
    val title: String get() = stops.joinToString(" → ") { it.place?.title ?: "…" }

    /** Nights on the way. */
    val nights: Int get() = stops.count { it.overnight }
}

/** The last few section plans (iOS SectionPlanDrafts), newest first, in `section-plans.json` in the app's files. */
class SectionPlanDrafts(dir: File) {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }
    private val file = File(dir, "section-plans.json")
    private val _drafts = MutableStateFlow(
        SavedLists.load(json, SectionPlanDraft.serializer(), file).sortedByDescending { it.savedAt }.take(LIMIT))
    val drafts: StateFlow<List<SectionPlanDraft>> get() = _drafts.asStateFlow()

    /** Keeps [draft] on top; the same plan (by its ID) once. */
    @Synchronized fun save(draft: SectionPlanDraft) = store((listOf(draft) + _drafts.value.filter { it.id != draft.id }).take(LIMIT))

    @Synchronized fun remove(id: String) = store(_drafts.value.filter { it.id != id })

    private fun store(list: List<SectionPlanDraft>) {
        _drafts.value = list
        runCatching {
            val tmp = File(file.parentFile, "section-plans.json.tmp")
            tmp.writeText(json.encodeToString(ListSerializer(SectionPlanDraft.serializer()), list)); tmp.renameTo(file)
        }
    }

    companion object {
        const val LIMIT = 5
    }
}
