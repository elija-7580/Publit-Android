// SPDX-License-Identifier: AGPL-3.0-only
// SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
package io.github.elija7580.publit.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.elija7580.publit.core.LatLon
import io.github.elija7580.publit.data.Itinerary
import io.github.elija7580.publit.data.Place
import io.github.elija7580.publit.data.PlanVia
import io.github.elija7580.publit.data.SectionMode
import io.github.elija7580.publit.data.SectionOptions
import io.github.elija7580.publit.data.SectionPlan
import io.github.elija7580.publit.data.SectionPlanDraft
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.ceil

/**
 * A journey laid out section by section (#144, port of iOS SectionPlanModel): places in order, a way to travel
 * between each two, and a stay at the places in between. Sections are searched one after the other, each not before
 * the one in front of it arrives plus the stay; together they are one route ([SectionPlan.chain]).
 *
 * Dec 2026, a full section planner: "Be there by" at any place (the section towards it is searched to arrive in time,
 * a late plan says by how much and offers to leave earlier), overnight stays over several days, search options per
 * section, keeping a chosen connection while earlier parts change, the time to change at each place, earlier and
 * later departures per section, a place inserted at any position, the journey reversed, and drafts kept between
 * launches ([SectionPlanDraft]).
 *
 * The state is Compose snapshot state, so the screen follows every change; the search is passed in (tests use a
 * timetable, the app [PlanViewModel.sectionSearch]).
 */
class SectionPlanModel(
    places: List<Endpoint?>,
    anchor: Anchor? = null,
    date: Instant = Instant.now(),
    private val search: SectionSearch,
) {
    /** One search for one section. */
    data class Query(
        val from: LatLon,
        val to: LatLon,
        /** Leave at this time or later; with [arriveBy], arrive at this time or earlier. */
        val time: Instant,
        val arriveBy: Boolean = false,
        val mode: SectionMode,
        val options: SectionOptions = SectionOptions(),
    )

    enum class SectionState { IDLE, LOADING, FAILED, /** Nothing found that leaves after the section in front arrives. */ EMPTY, FOUND }

    /** More departures for one section ("Earlier" / "Later" in its list). */
    enum class Direction { EARLIER, LATER }

    data class Section(
        val id: Long = nextId(),
        val mode: SectionMode = SectionMode.TRANSIT,
        /** Search options for this section only. */
        val searchOptions: SectionOptions = SectionOptions(),
        val state: SectionState = SectionState.IDLE,
        /** The ways to travel this section, earliest arrival first. */
        val options: List<Itinerary> = emptyList(),
        val chosen: Int = 0,
        /** "Keep this connection": the chosen way stays when anything before it changes (it is not searched again);
         *  [isMissed] says when it can no longer be reached. */
        val pinned: Boolean = false,
        /** Earlier or later departures being loaded. */
        val loadingMore: Direction? = null,
        /** With "Be there by" at its end and no way in time: when it would have to leave (the latest way that arrives
         *  in time), for [fix]. */
        val neededDeparture: Instant? = null,
    ) {
        val route: Itinerary? get() = options.getOrNull(chosen)
    }

    data class Stop(
        val id: Long = nextId(),
        val place: Endpoint? = null,
        /** Minutes spent here before going on (a place in between; unused at the start and the end). */
        val stay: Int = SectionPlan.DEFAULT_STAY,
        /** Leave from here not before this time ("Leave at 14:30"), instead of the stay after arriving. If the section
         *  in front arrives later, it goes on as soon as it is there. A full date: after a night it is another day. */
        val leaveAt: Instant? = null,
        /** "Be there by": arrive here at this time at the latest. The section towards this place is the latest way
         *  that is still in time. */
        val arriveBy: Instant? = null,
        /** A night here: it goes on the next morning, at [leaveAt] if set, else at [SectionPlan.MORNING_HOUR] the day
         *  after arriving. */
        val overnight: Boolean = false,
    )

    /** A ride the user already has a ticket for (#24): section [index] leaves at [time], and the section in front of
     *  it is the latest way that still arrives in time. */
    data class Anchor(val index: Int, val time: Instant)

    /** Changing from one section to the next at a place in between. */
    data class Change(val arrival: Instant, val departure: Instant, /** Seconds it takes at least. */ val minimum: Int) {
        /** Seconds between arriving and leaving. */
        val buffer: Int get() = (departure.epochSecond - arrival.epochSecond).toInt()
        val isTight: Boolean get() = buffer < minimum
    }

    /** What resolves a "Be there by" the plan misses. */
    sealed interface Fix {
        /** Start the journey at this time. */
        data class StartEarlier(val time: Instant) : Fix
        /** Leave the place in between at [stop] at this time (it has a set departure or a night there). */
        data class LeaveEarlier(val stop: Int, val time: Instant) : Fix
    }

    /** What a section shows while it has no way: it waits for a place still to be chosen at either end, or for the
     *  section in front (which found nothing or failed). */
    enum class Waiting { PLACE, SECTION_BEFORE }

    var stops: List<Stop> by mutableStateOf(emptyList())
        private set
    /** `sections[i]` leads from `stops[i]` to `stops[i + 1]`. */
    var sections: List<Section> by mutableStateOf(emptyList())
        private set
    var date: Instant by mutableStateOf(date)
    /** The start time follows the clock until it is set by hand. */
    var leavesNow: Boolean by mutableStateOf(true)
    /** Counts up whenever something changed that needs a new search. */
    var revision: Int by mutableIntStateOf(0)
        private set
    /** The ride fixed by a ticket, if the plan was started from one. */
    var anchor: Anchor? by mutableStateOf(null)
        private set
    /** Which draft this plan is kept as ([io.github.elija7580.publit.data.SectionPlanDrafts]). */
    var draftId: String = UUID.randomUUID().toString()
        private set
    /** Days are counted in this zone (headers, overnight stays). */
    var zone: ZoneId = ZoneId.systemDefault()

    private var token = Any()
    /** Searches started ahead for sections that do not wait for the one in front ([prefetchIndependent]), taken by
     *  [run] when the same query comes up. */
    private val prefetched = mutableMapOf<Query, Deferred<List<Itinerary>?>>()

    init {
        val list = if (places.size >= 2) places.take(SectionPlan.MAX_STOPS) else listOf(Endpoint.Here, null)
        // Changing onto the ticket's train: no stay planned there, the arrival is planned around it.
        stops = list.mapIndexed { i, p -> Stop(place = p, stay = if (anchor != null && i == anchor.index) 0 else SectionPlan.DEFAULT_STAY) }
        var secs = List(list.size - 1) { Section() }
        if (anchor != null && anchor.index in secs.indices) {
            this.anchor = anchor
            // The ticket's train is a ride, whatever was chosen before.
            secs = secs.toMutableList().also { it[anchor.index] = it[anchor.index].copy(mode = SectionMode.TRANSIT) }
        }
        sections = secs
    }

    /** A plan from [from] to [to] (iOS `init(from:to:date:search:)`). */
    constructor(from: Endpoint?, to: Endpoint?, date: Instant = Instant.now(), search: SectionSearch) : this(listOf(from, to), null, date, search)

    // Layout

    val canAddStop: Boolean get() = stops.size < SectionPlan.MAX_STOPS

    /** Only a start so far: nothing laid out yet (the place to offer the drafts). */
    val isBlank: Boolean get() = stops.size == 2 && stops[1].place == null

    private inline fun editStop(i: Int, f: (Stop) -> Stop) { stops = stops.toMutableList().also { it[i] = f(it[i]) } }
    private inline fun editSection(i: Int, f: (Section) -> Section) { sections = sections.toMutableList().also { it[i] = f(it[i]) } }

    /** A new place in between, before the destination; the last section is split in two. */
    fun addStop() = insertStop(stops.size - 1)

    /** A new place at position [index] (1 … the destination's position): the section that ran across it is split in
     *  two, both keep its way to travel and its options. */
    fun insertStop(index: Int) {
        if (!canAddStop || index <= 0 || index >= stops.size) return
        val split = sections[index - 1]
        stops = stops.toMutableList().also { it.add(index, Stop()) }
        sections = sections.toMutableList().also {
            it[index - 1] = it[index - 1].copy(pinned = false)
            it.add(index, Section(mode = split.mode, searchOptions = split.searchOptions))
        }
        anchor?.let { a ->
            // Splitting the ticket's ride breaks it; a ride after the new place moves one on.
            if (a.index == index - 1) anchor = null else if (a.index >= index) anchor = Anchor(a.index + 1, a.time)
        }
        invalidate(index - 1)
    }

    /** Takes a place in between out; its two sections become one. */
    fun removeStop(index: Int) {
        if (index <= 0 || index >= stops.size - 1) return
        stops = stops.toMutableList().also { it.removeAt(index) }
        sections = sections.toMutableList().also { it.removeAt(index); it[index - 1] = it[index - 1].copy(pinned = false) }
        anchor = null
        invalidate(index - 1)
    }

    /** Moves places to another position, the start and the destination too ([destination]: the position in the list
     *  before the move to put them in front of, as SwiftUI's onMove). Each place keeps its stay; each section keeps its
     *  way to travel by position; every section from the first one touched is searched again. */
    fun moveStops(offsets: Set<Int>, destination: Int) {
        val moving = offsets.filter { it in stops.indices }.sorted()
        if (moving.isEmpty() || destination !in 0..stops.size) return
        val picked = moving.map { stops[it] }
        val rest = stops.filterIndexed { i, _ -> i !in moving }.toMutableList()
        val insertAt = destination - moving.count { it < destination }
        rest.addAll(insertAt.coerceIn(0, rest.size), picked)
        if (rest.map { it.id } == stops.map { it.id }) return
        val first = rest.indices.firstOrNull { rest[it].id != stops[it].id } ?: 0
        stops = rest
        anchor = null
        sections = sections.mapIndexed { i, s -> if (i >= first - 1) s.copy(pinned = false) else s }
        invalidate(maxOf(0, first - 1))
    }

    /** One place one position up (-1) or down (+1): "Move up" / "Move down" in its menu. */
    fun moveStop(index: Int, by: Int) {
        val to = index + by
        if (index !in stops.indices || to !in stops.indices) return
        moveStops(setOf(index), if (by > 0) to + 1 else to)
    }

    /** The way back: the places the other way round, each keeping its stay and night; the sections keep their ways to
     *  travel, reversed. Set times belong to the way there and go. */
    fun reverse() {
        if (stops.size < 2) return
        stops = stops.reversed().map { it.copy(leaveAt = null, arriveBy = null) }
        sections = sections.reversed().map { Section(mode = it.mode, searchOptions = it.searchOptions) }
        anchor = null
        invalidate(0)
    }

    fun setPlace(place: Endpoint?, index: Int) {
        if (index !in stops.indices) return
        editStop(index) { it.copy(place = place) }
        sections = sections.mapIndexed { i, s -> if (i == index - 1 || i == index) s.copy(pinned = false) else s }
        invalidate(maxOf(0, index - 1))
    }

    /** A stay in minutes at a place in between (instead of a night there). */
    fun setStay(minutes: Int, index: Int) {
        if (index <= 0 || index >= stops.size - 1) return
        editStop(index) { it.copy(stay = maxOf(0, minutes), overnight = false) }
        invalidate(index)
    }

    /** A fixed time to leave a place in between (null: the stay after arriving counts again, or the next morning after
     *  a night there). */
    fun setLeaveAt(time: Instant?, index: Int) {
        if (index <= 0 || index >= stops.size - 1 || stops[index].leaveAt == time) return
        editStop(index) { it.copy(leaveAt = time) }
        invalidate(index)
    }

    /** A night at a place in between: on the next morning unless a time is set; off: the stay counts again. */
    fun setOvernight(on: Boolean, index: Int) {
        if (index <= 0 || index >= stops.size - 1 || (stops[index].overnight == on && stops[index].leaveAt == null)) return
        editStop(index) { it.copy(overnight = on, leaveAt = null) }
        invalidate(index)
    }

    /** "Be there by" a time at a place after the start (null: no deadline). The section towards it is searched again. */
    fun setArriveBy(time: Instant?, index: Int) {
        if (index <= 0 || index !in stops.indices || stops[index].arriveBy == time) return
        editStop(index) { it.copy(arriveBy = time) }
        editSection(index - 1) { it.copy(pinned = false) }
        invalidate(index - 1)
    }

    /** A "Be there by" time to start from: the current arrival there rounded up to the quarter hour, else an hour after
     *  the section towards it may start. */
    fun suggestedArriveBy(index: Int): Instant {
        val base = (if (index > 0) sections.getOrNull(index - 1)?.route?.endTime else null)
            ?: (if (index > 0) earliest(index - 1) else null)?.plusSeconds(3600) ?: date.plusSeconds(3600)
        return roundUp(base, 900)
    }

    fun setMode(mode: SectionMode, index: Int) {
        if (index !in sections.indices || sections[index].mode == mode) return
        editSection(index) { it.copy(mode = mode, pinned = false) }
        invalidate(index)
    }

    /** This section's own search options; it is searched again (and stops being kept). */
    fun setOptions(options: SectionOptions, index: Int) {
        if (index !in sections.indices || sections[index].searchOptions == options) return
        editSection(index) { it.copy(searchOptions = options, pinned = false) }
        invalidate(index)
    }

    /** Another way for one section; the sections after it are searched again from its arrival. A kept section stays
     *  kept with the new choice. */
    fun choose(option: Int, index: Int) {
        if (index !in sections.indices || option !in sections[index].options.indices) return
        editSection(index) { it.copy(chosen = option) }
        invalidate(index + 1)
    }

    /** "Keep this connection" on or off. Nothing is searched again: a kept section is simply left as it is the next
     *  time something before it changes. */
    fun setPinned(on: Boolean, index: Int) {
        if (index !in sections.indices || (on && sections[index].route == null)) return
        editSection(index) { it.copy(pinned = on) }
    }

    /** A kept connection that can no longer be reached: searched again from when the section may start. */
    fun planAgain(index: Int) {
        if (index !in sections.indices) return
        editSection(index) { it.copy(pinned = false) }
        invalidate(index)
    }

    /** A change point of the route found for a section (#10): the section is split there, so the part after it can go
     *  another way (another mode, another departure, a stay). */
    fun split(index: Int, place: Place) {
        if (index !in sections.indices || !canAddStop) return
        stops = stops.toMutableList().also { it.add(index + 1, Stop(place = Endpoint.At(place.name, place.coordinate), stay = 0)) }
        val s = sections[index]
        sections = sections.toMutableList().also {
            it[index] = s.copy(pinned = false)
            it.add(index + 1, Section(mode = s.mode, searchOptions = s.searchOptions))
        }
        anchor?.let { a -> if (a.index > index) anchor = Anchor(a.index + 1, a.time) }
        invalidate(index)
    }

    /** Where the chosen way of a section stops on the way ([SectionPlan.changePoints]). */
    fun changePoints(index: Int): List<Place> = sections.getOrNull(index)?.route?.let { SectionPlan.changePoints(it) }.orEmpty()

    fun setDate(new: Instant, now: Instant = Instant.now()) {
        date = new
        leavesNow = abs(new.epochSecond - now.epochSecond) < 90
        invalidate(0)
    }

    /** Sections from [index] on lose their ways and are searched again, up to the first kept one: it and everything
     *  after it depend only on its own arrival, which stays. */
    private fun invalidate(index: Int) {
        token = Any()
        revision++
        clearPrefetched()
        val list = sections.toMutableList()
        var i = maxOf(0, index)
        while (i < list.size && !list[i].pinned) {
            list[i] = list[i].copy(options = emptyList(), chosen = 0, state = SectionState.IDLE, loadingMore = null, neededDeparture = null)
            i++
        }
        sections = list
    }

    // Result

    /** Every place is set. */
    val isComplete: Boolean get() = stops.all { it.place != null }
    val isLoading: Boolean get() = sections.any { it.state == SectionState.LOADING }

    /** The whole journey as one route, once every section has a way. */
    val route: Itinerary?
        get() {
            val chosen = sections.mapNotNull { it.route }
            return if (chosen.size == sections.size) SectionPlan.chain(chosen) else null
        }

    /** When section [index] may start at the earliest: the start time for the first, else the arrival of the section
     *  in front plus the stay at the place between them (or its set departure, or the next morning after a night). */
    fun earliest(index: Int): Instant? {
        anchor?.let { if (it.index == index) return it.time.minusSeconds(60) }
        if (index <= 0) return date
        val arrival = sections.getOrNull(index - 1)?.route?.endTime ?: return null
        val stop = stops[index]
        stop.leaveAt?.let { return if (it.isAfter(arrival)) it else arrival }
        if (stop.overnight) return SectionPlan.nextMorning(arrival, zone)
        return arrival.plusSeconds(stop.stay * 60L)
    }

    /** The day section [index] starts on, when the itinerary needs a day header above it: the first section of a
     *  journey over several days, and every section that starts on a later day than the one before. */
    fun newDay(index: Int): Instant? {
        val start = sections.getOrNull(index)?.route?.startTime ?: return null
        if (index == 0) return if ((summary?.days ?: 1) > 1) start else null
        val before = sections[index - 1].route?.startTime ?: return null
        return if (SectionPlan.dayCount(before, start, zone) > 1) start else null
    }

    /** The journey's facts, once every section has a way. */
    val summary: SectionPlan.Summary?
        get() {
            val chosen = sections.mapNotNull { it.route }
            return if (chosen.size == sections.size) SectionPlan.summary(chosen, zone) else null
        }

    // Conflicts and changes

    /** Seconds the journey reaches place [index] after its "Be there by" time; null when in time or not known yet. */
    fun lateness(index: Int): Int? {
        if (index <= 0 || index !in stops.indices) return null
        val deadline = stops[index].arriveBy ?: return null
        val arrival = sections[index - 1].route?.endTime ?: return null
        return if (arrival.isAfter(deadline)) (arrival.epochSecond - deadline.epochSecond).toInt() else null
    }

    /** Places reached too late. */
    val lateStops: List<Int> get() = stops.indices.filter { lateness(it) != null }

    /** What gets the journey to place [index] in time: the latest set departure before it (a set time or a night at a
     *  place in between) that holds the journey back, moved earlier; else the whole journey earlier. By how much: as
     *  much earlier as the section towards the place would have to leave for the latest way in time
     *  ([Section.neededDeparture]), else by the lateness; in whole minutes. Null when not late, when the ticket's ride
     *  is in between, or when the start would be in the past. */
    fun fix(index: Int, now: Instant = Instant.now()): Fix? {
        val late = lateness(index) ?: return null
        var seconds = late.toDouble()
        val needed = sections[index - 1].neededDeparture
        val from = earliest(index - 1)
        if (needed != null && from != null && from.isAfter(needed)) seconds = (from.epochSecond - needed.epochSecond).toDouble()
        val shift = maxOf(60L, ceil(seconds / 60).toLong() * 60)
        for (j in index - 1 downTo 1) {
            if (anchor?.index == j) return null
            if (stops[j].leaveAt == null && !stops[j].overnight) continue
            val arrival = sections[j - 1].route?.endTime ?: continue
            val leave = earliest(j) ?: continue
            if (!leave.isAfter(arrival)) continue
            return Fix.LeaveEarlier(j, leave.minusSeconds(shift))
        }
        if (anchor?.let { it.index < index } == true) return null
        val start = date.minusSeconds(shift)
        return if (start.isBefore(now.minusSeconds(60))) null else Fix.StartEarlier(start)
    }

    fun apply(fix: Fix, now: Instant = Instant.now()) {
        when (fix) {
            is Fix.StartEarlier -> setDate(fix.time, now)
            is Fix.LeaveEarlier -> setLeaveAt(fix.time, fix.stop)
        }
    }

    /** Arriving at place [stop] in between and leaving it again, once both sections have a way. */
    fun change(stop: Int): Change? {
        if (stop <= 0 || stop >= stops.size - 1) return null
        val a = sections[stop - 1].route ?: return null
        val b = sections[stop].route ?: return null
        return Change(a.endTime, b.startTime, SectionPlan.minimumChange(a, b))
    }

    /** A kept connection that can no longer be reached: the start is after it leaves, or the section in front arrives
     *  later than its departure minus the time to change. */
    fun isMissed(index: Int): Boolean {
        val section = sections.getOrNull(index) ?: return false
        val route = section.route
        if (!section.pinned || route == null) return false
        if (index == 0) return route.startTime.isBefore(date.minusSeconds(60))
        val before = sections[index - 1].route ?: return false
        return route.startTime.epochSecond - before.endTime.epochSecond < SectionPlan.minimumChange(before, route)
    }

    val missedSections: List<Int> get() = sections.indices.filter { isMissed(it) }

    fun waiting(index: Int): Waiting? {
        if (sections.getOrNull(index)?.state != SectionState.IDLE) return null
        if (stops[index].place == null || stops[index + 1].place == null) return Waiting.PLACE
        if (index > 0 && sections[index - 1].state != SectionState.FOUND) return Waiting.SECTION_BEFORE
        return null
    }

    // Searching

    private sealed interface Outcome {
        data object Stale : Outcome
        data object Failed : Outcome
        class Found(val list: List<Itinerary>) : Outcome
    }

    private suspend fun searchOrNull(query: Query): List<Itinerary>? =
        try { search(query) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }

    private suspend fun run(query: Query, mine: Any): Outcome {
        var result: List<Itinerary>? = null
        val ahead = prefetched.remove(query)
        if (ahead != null) {
            result = try { ahead.await() } catch (e: CancellationException) { currentCoroutineContext().ensureActive(); null }
            // Failed ahead (or cancelled with an old plan): asked once more, in turn.
            if (result == null && token === mine) result = searchOrNull(query)
        } else {
            result = searchOrNull(query)
        }
        if (token !== mine) return Outcome.Stale
        return result?.let { Outcome.Found(it) } ?: Outcome.Failed
    }

    private fun point(e: Endpoint, current: LatLon?): LatLon? = when (e) { Endpoint.Here -> current; is Endpoint.At -> e.point }

    private fun query(index: Int, current: LatLon?, time: Instant, arriveBy: Boolean = false): Query? {
        val a = point(stops[index].place ?: return null, current) ?: return null
        val b = point(stops[index + 1].place ?: return null, current) ?: return null
        return Query(a, b, time, arriveBy, sections[index].mode, sections[index].searchOptions)
    }

    /** Searches every section that has no way yet, in order. [current] stands in for "Current location". */
    suspend fun plan(current: LatLon?, now: Instant = Instant.now()) {
        if (leavesNow) date = now
        val mine = Any()
        token = mine
        try {
            coroutineScope {
                prefetchIndependent(current, this)
                // Guesses not taken (the plan stopped early) are not waited for.
                try { planSections(current, mine) } finally { clearPrefetched() }
            }
        } catch (e: CancellationException) {
            // The screen went away or something changed mid-search: not a failure, the next search starts over here.
            if (token === mine) sections = sections.map { if (it.state == SectionState.LOADING) it.copy(state = SectionState.IDLE) else it }
            throw e
        }
    }

    /**
     * Dec 2026, "Plan in sections is slow" (iOS prefetchIndependent): sections are searched one after the other, because
     * each starts when the one in front arrives. A section towards a "Be there by" place does not wait for that (it is
     * searched backwards from the deadline), and one leaving a place at a set time usually does not either (unless the
     * section in front arrives after it). Those searches start at once, side by side, in [scope]; the loop in [plan]
     * takes their answers when it gets there, and a guess that turned out wrong is simply not used.
     */
    private fun prefetchIndependent(current: LatLon?, scope: CoroutineScope) {
        clearPrefetched()
        if (anchor != null) return
        for (i in sections.indices) {
            if (i == 0 || sections[i].state == SectionState.FOUND) continue
            val deadline = stops[i + 1].arriveBy
            val leave = stops[i].leaveAt
            val guess = when {
                deadline != null -> query(i, current, deadline, arriveBy = true)
                leave != null -> query(i, current, leave)
                else -> null
            } ?: continue
            if (guess in prefetched) continue
            prefetched[guess] = scope.async { searchOrNull(guess) }
        }
    }

    private fun clearPrefetched() {
        prefetched.values.forEach { it.cancel() }
        prefetched.clear()
    }

    private suspend fun planSections(current: LatLon?, mine: Any) {
        for (i in sections.indices) {
            if (sections[i].state == SectionState.FOUND) continue
            val time = earliest(i) ?: return
            val base = query(i, current, time) ?: return
            editSection(i) { it.copy(state = SectionState.LOADING) }
            val mode = sections[i].mode
            // The way to the ticket's ride: searched from a while before it, the latest that arrives in time.
            val ticketDeadline = anchor?.takeIf { it.index == i + 1 }?.time?.minusSeconds(stops[i + 1].stay * 60L)
            val deadline = stops[i + 1].arriveBy
            var usable: List<Itinerary>
            var chosen = 0
            var needed: Instant? = null
            if (ticketDeadline != null) {
                val lead = ticketDeadline.minusSeconds(SectionPlan.LEAD_FOR_TICKET)
                val searchTime = if (time.isAfter(lead)) time else lead
                val found = outcome(run(base.copy(time = searchTime), mine), i) ?: return
                usable = SectionPlan.usable(found, searchTime, mode).filter { !it.endTime.isAfter(ticketDeadline) }
                // The latest that is still in time: no long wait at the station.
                chosen = maxOf(0, usable.size - 1)
            } else if (deadline != null) {
                // Be there by: the ways that arrive in time and leave once this section may start; the latest of them.
                val found = outcome(run(base.copy(time = deadline, arriveBy = true), mine), i) ?: return
                usable = SectionPlan.usable(found, time, mode).filter { !it.endTime.isAfter(deadline) }
                chosen = maxOf(0, usable.size - 1)
                if (usable.isEmpty()) {
                    needed = found.filter { it.legs.isNotEmpty() && !it.endTime.isAfter(deadline) && !it.isCancelled }.maxOfOrNull { it.startTime }
                    // Not possible in time: the earliest way from when it may start, shown as late ([lateness]).
                    val later = outcome(run(base, mine), i) ?: return
                    usable = SectionPlan.usable(later, time, mode)
                    chosen = 0
                }
            } else {
                val found = outcome(run(base, mine), i) ?: return
                usable = SectionPlan.usable(found, time, mode)
            }
            val result = usable
            editSection(i) { it.copy(options = result, chosen = chosen, neededDeparture = needed,
                state = if (result.isEmpty()) SectionState.EMPTY else SectionState.FOUND) }
            if (result.isEmpty()) return
        }
    }

    /** The routes of a search, or null when the plan stops here (the section's state then says why). */
    private fun outcome(outcome: Outcome, index: Int): List<Itinerary>? = when (outcome) {
        Outcome.Stale -> null
        Outcome.Failed -> { editSection(index) { it.copy(state = SectionState.FAILED) }; null }
        is Outcome.Found -> outcome.list
    }

    /** Earlier or later departures for a section, added to its list (the chosen one stays chosen). Later: from just
     *  after the last departure listed. Earlier: arriving just before the first arrival listed, still not before the
     *  section may start ([earliest]; the first section: not before [now] while the journey leaves now). Returns how
     *  many ways were added. */
    suspend fun loadMore(direction: Direction, index: Int, current: LatLon?, now: Instant = Instant.now()): Int {
        val section = sections.getOrNull(index) ?: return 0
        if (section.state != SectionState.FOUND || section.loadingMore != null) return 0
        val firstArrival = section.options.minOfOrNull { it.endTime } ?: return 0
        val lastDeparture = section.options.maxOfOrNull { it.startTime } ?: return 0
        val time = if (direction == Direction.LATER) lastDeparture.plusSeconds(60) else firstArrival.minusSeconds(60)
        val q = query(index, current, time, arriveBy = direction == Direction.EARLIER) ?: return 0
        val mine = token
        val id = section.id
        editSection(index) { it.copy(loadingMore = direction) }
        var result: List<Itinerary>? = null
        try {
            result = try { search(q) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        } finally {
            val i = sections.indexOfFirst { it.id == id }
            if (i >= 0) editSection(i) { it.copy(loadingMore = null) }
        }
        val i = sections.indexOfFirst { it.id == id }
        val found = result
        if (i < 0 || token !== mine || found == null) return 0
        val bound: Instant = if (i == 0) (if (leavesNow) now.minusSeconds(60) else Instant.EPOCH) else (earliest(i) ?: Instant.EPOCH)
        val key = sections[i].route?.routeKey
        val before = sections[i].options.size
        val merged = SectionPlan.usable(sections[i].options + found, bound, sections[i].mode)
        editSection(i) { s -> s.copy(options = merged, chosen = merged.indexOfFirst { it.routeKey == key }.coerceAtLeast(0)) }
        return maxOf(0, merged.size - before)
    }

    // Drafts

    /** Worth keeping as a draft: at least two places, and more than Plan itself does (a place in between, a "Be there
     *  by", another way to travel or section options). */
    val isWorthKeeping: Boolean
        get() = stops.count { it.place != null } >= 2 &&
            (stops.size > 2 || stops.any { it.arriveBy != null } || sections.any { it.mode != SectionMode.TRANSIT || !it.searchOptions.isDefault })

    /** The plan's layout (no ways found: they are searched again when it is opened). */
    fun draft(now: Instant = Instant.now()) = SectionPlanDraft(
        id = draftId, savedAt = now,
        stops = stops.map { SectionPlanDraft.Stop(it.place?.let(::draftPlace), it.stay, it.leaveAt, it.arriveBy, it.overnight) },
        sections = sections.map { SectionPlanDraft.Section(it.mode, it.searchOptions) },
        date = if (leavesNow) null else date)

    companion object {
        private val ids = AtomicLong()
        fun nextId(): Long = ids.incrementAndGet()

        private fun roundUp(t: Instant, step: Long): Instant = Instant.ofEpochSecond(Math.floorDiv(t.epochSecond + step - 1, step) * step)

        private fun draftPlace(e: Endpoint) = when (e) {
            Endpoint.Here -> SectionPlanDraft.Place(here = true)
            is Endpoint.At -> SectionPlanDraft.Place(name = e.name, lat = e.point.lat, lon = e.point.lon)
        }

        private fun endpoint(p: SectionPlanDraft.Place): Endpoint = if (p.here) Endpoint.Here else Endpoint.At(p.name, LatLon(p.lat, p.lon))

        /** A plan around a ticket (#24): from [start] to where the ticket starts, the ticket's ride, then on to
         *  [destination] (null: chosen next). [departure] is when the ride on the ticket leaves, if known. */
        fun aroundTicket(start: Endpoint?, origin: Endpoint, destinationOfTicket: Endpoint, destination: Endpoint?, departure: Instant?,
                         now: Instant = Instant.now(), search: SectionSearch): SectionPlanModel {
            val anchor = departure?.takeIf { it.isAfter(now) }?.let { Anchor(1, it) }
            val date = anchor?.let { a -> a.time.minusSeconds(SectionPlan.LEAD_FOR_TICKET).let { if (it.isAfter(now)) it else now } } ?: now
            val model = SectionPlanModel(listOf(start, origin, destinationOfTicket, destination), anchor, date, search)
            if (anchor != null) model.leavesNow = false
            return model
        }

        /** The Plan form's journey with its stops in between, each part its own section: the stays carry over, and the
         *  parts can then go different ways ("Plan each part separately"). An "Arrive by" search becomes "Be there by"
         *  at the destination. Stops in between without a known point are left out. */
        fun fromPlan(from: Endpoint?, vias: List<PlanVia>, to: Endpoint?, date: Instant = Instant.now(), arriveBy: Instant? = null,
                     now: Instant = Instant.now(), search: SectionSearch): SectionPlanModel {
            val located = vias.filter { it.point != null }
            val model = SectionPlanModel(listOf(from) + located.map { v -> Endpoint.At(v.name, v.point!!) } + listOf(to), null, date, search)
            located.forEachIndexed { i, v -> if (i + 1 < model.stops.size - 1) model.editStop(i + 1) { it.copy(stay = v.stayMinutes) } }
            if (arriveBy != null) model.editStop(model.stops.size - 1) { it.copy(arriveBy = arriveBy) }
            model.leavesNow = abs(date.epochSecond - now.epochSecond) < 90
            return model
        }

        /** A draft opened again: times already past are dropped (it leaves now, without those set times). */
        fun restore(draft: SectionPlanDraft, now: Instant = Instant.now(), search: SectionSearch): SectionPlanModel {
            val model = SectionPlanModel(draft.stops.map { s -> s.place?.let(::endpoint) }, null, now, search)
            model.draftId = draft.id
            draft.stops.forEachIndexed { i, saved ->
                if (i !in model.stops.indices) return@forEachIndexed
                model.editStop(i) { it.copy(stay = maxOf(0, saved.stay), overnight = saved.overnight && i > 0 && i < model.stops.size - 1,
                    leaveAt = saved.leaveAt?.takeIf { t -> t.isAfter(now) }, arriveBy = saved.arriveBy?.takeIf { t -> t.isAfter(now) }) }
            }
            draft.sections.forEachIndexed { i, saved ->
                if (i in model.sections.indices) model.editSection(i) { it.copy(mode = saved.mode, searchOptions = saved.options) }
            }
            val date = draft.date
            if (date != null && date.isAfter(now)) {
                model.date = date
                model.leavesNow = false
            }
            return model
        }
    }
}

/** The routes for one query of "Plan in sections" (the router's answer, unfiltered). */
typealias SectionSearch = suspend (SectionPlanModel.Query) -> List<Itinerary>
