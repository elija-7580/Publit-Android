package io.github.elija7580.publit.ui

import io.github.elija7580.publit.data.ParkAndRide
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.elija7580.publit.CrashLog
import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.core.LatLon
import io.github.elija7580.publit.data.GeocodeMatch
import io.github.elija7580.publit.data.Itinerary
import io.github.elija7580.publit.data.TransitousClient
import io.github.elija7580.publit.location.LocationAccess
import io.github.elija7580.publit.location.LocationRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant

/** Start or destination: where the phone is, or a place from the search. */
sealed interface Endpoint {
    data object Here : Endpoint
    data class At(val name: String, val point: LatLon) : Endpoint
}

val Endpoint.title: String get() = when (this) { Endpoint.Here -> L10n.t("Current location"); is Endpoint.At -> name }

data class PlanState(
    val from: Endpoint = Endpoint.Here,
    val to: Endpoint? = null,
    /** null = leave now. */
    val time: Instant? = null,
    val arriveBy: Boolean = false,
    /** "Last": the last connection of a day (LastConnection), asked as arrive by 4 a.m.; [time] is then
     *  noon of the picked day, or null for tonight (PlanTime.lastDay). */
    val lastConnection: Boolean = false,
    val routes: List<Itinerary> = emptyList(),
    val walkOnly: Itinerary? = null,
    /** Said above the routes: they start with a drive because no stop was within walking reach,
     *  or they were only found with a long walk to the stop (`noteIsWalk`). */
    val note: String? = null,
    val noteIsWalk: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val searched: Boolean = false,
    val opened: Itinerary? = null,
    val nextCursor: String? = null,
    val previousCursor: String? = null,
    val options: io.github.elija7580.publit.data.RouteOptions = io.github.elija7580.publit.data.RouteOptions(),
    /** Walking, cycling and driving the whole way, for comparison. */
    val street: List<io.github.elija7580.publit.data.StreetComparison> = emptyList(),
    val badges: Map<String, List<io.github.elija7580.publit.data.SmartRouting.Badge>> = emptyMap(),
    /** Earlier departures that only wait longer at a change (LongerWait), by route key: how long and where. */
    val waits: Map<String, io.github.elija7580.publit.data.LongerWait.Mark> = emptyMap(),
    /** The calendar event this search goes to (its title and "Leave by" above the routes). */
    val appointment: io.github.elija7580.publit.data.CalendarAppointment? = null,
    /** Stations the routes must pass through, in order, each with the time to stay there (wish #35, iOS
     *  PlanModel.vias); at most PlanVia.MAX, what the server takes. */
    val vias: List<io.github.elija7580.publit.data.PlanVia> = emptyList(),
    /** "Anywhere nearby" (iOS PlanModel.fromRadiusKm / toRadiusKm, Publit#223): any stop within this many km will do. */
    val fromRadiusKm: Int? = null,
    val toRadiusKm: Int? = null,
    /** The areas the routes on screen were found for (their meeting stops are shown under each route). */
    val fromArea: io.github.elija7580.publit.data.AreaPlan.Area? = null,
    val toArea: io.github.elija7580.publit.data.AreaPlan.Area? = null,
    /** "Only routes with this line" (wish #48, Publit#323, iOS PlanModel.line): the line the rider wants to ride
     *  ("4", "U3", "S45"), null = any line. Kept for this search like the stops in between, not between launches. */
    val line: String? = null,
    /** No route with [line] was found, though there are routes without it: the list offers to clear it. */
    val lineNotFound: Boolean = false,
) {
    val isAreaSearch: Boolean get() = fromRadiusKm != null || toRadiusKm != null
    /** Where to be picked up (or dropped off) for this route, in an area search. */
    fun meeting(it: Itinerary): io.github.elija7580.publit.data.AreaPlan.Meeting? =
        toArea?.let { a -> io.github.elija7580.publit.data.AreaPlan.meeting(it, io.github.elija7580.publit.data.AreaPlan.Side.DESTINATION, a) }
            ?: fromArea?.let { a -> io.github.elija7580.publit.data.AreaPlan.meeting(it, io.github.elija7580.publit.data.AreaPlan.Side.START, a) }
    /** Depart at, Arrive by or Last (the When switch on iOS). */
    val mode: io.github.elija7580.publit.data.TimeMode get() = when {
        lastConnection -> io.github.elija7580.publit.data.TimeMode.LAST
        arriveBy -> io.github.elija7580.publit.data.TimeMode.ARRIVE
        else -> io.github.elija7580.publit.data.TimeMode.DEPART
    }
    /** The routes in the chosen order. */
    val sorted: List<Itinerary> get() = if (fromArea != null || toArea != null) routes else options.sort.apply(routes, arriveBy)
}

data class Recent(val from: Endpoint, val to: Endpoint.At) {
    val key get() = from.title + "|" + to.name
}

class PlanViewModel(
    private val client: TransitousClient,
    private val location: LocationRepository,
    private val log: CrashLog,
    private val prefs: android.content.SharedPreferences,
    /** Home, Work, then saved places: they anchor the place search when there is no position (Publit#255). */
    private val savedPlaces: () -> List<LatLon> = { emptyList() },
) : ViewModel() {
    private val _state = MutableStateFlow(PlanState(options = io.github.elija7580.publit.data.RouteOptions.load(prefs)))
    val state = _state.asStateFlow()
    private var search: Job? = null

    private val _matches = MutableStateFlow<List<GeocodeMatch>>(emptyList())
    val matches = _matches.asStateFlow()
    private var geocode: Job? = null
    var lastFix: LatLon? = null
        private set

    fun setFrom(e: Endpoint) { _state.update { it.copy(from = e, fromRadiusKm = if (it.from == e) it.fromRadiusKm else null) }; plan() }
    fun setTo(e: Endpoint) { _state.update { it.copy(to = e, appointment = null, toRadiusKm = if (it.to == e) it.toRadiusKm else null) }; plan() }
    /** "Anywhere nearby": a radius (km) for the start or the destination, null = the exact place. */
    fun setRadius(destination: Boolean, km: Int?) {
        _state.update { if (destination) it.copy(toRadiusKm = km) else it.copy(fromRadiusKm = km) }
        if (_state.value.searched) plan()
    }
    /** Opens Plan with these endpoints (from a stop of a line: "Route here" / "Route from here"). */
    fun route(from: Endpoint, to: Endpoint?) { _state.update { it.copy(from = from, to = to, opened = null, appointment = null, fromRadiusKm = null, toRadiusKm = null) }; plan() }

    /** A message in place of the routes (a calendar place that was not found). */
    fun showError(message: String) { _state.update { it.copy(loading = false, error = message, routes = emptyList(), searched = true) } }

    /**
     * A `publit://plan` link (Shortcuts, automation apps): routes leaving now, from here unless it names
     * another start. Names are searched near the start or the phone; false when one was not found (shown).
     */
    suspend fun openLink(link: io.github.elija7580.publit.data.PlanLink): Boolean {
        val here = lastFix ?: withTimeoutOrNull(3_000) { here() }
        suspend fun resolve(end: io.github.elija7580.publit.data.PlanLink.End, near: LatLon?): Endpoint.At? {
            end.at?.let { return Endpoint.At(LatLon.format(it.lat, 5) + ", " + LatLon.format(it.lon, 5), it) }
            val m = try { client.geocode(end.text, near, L10n.locale.language.ifEmpty { "en" }).firstOrNull() }
                catch (e: CancellationException) { throw e } catch (e: Exception) { log.note("link geocode error ${e.javaClass.simpleName}"); null }
            if (m == null) showError(L10n.f("No place found for “%@”.", end.text))
            return m?.let { Endpoint.At(it.name, LatLon(it.lat, it.lon)) }
        }
        val from = link.from?.takeUnless { e -> e.at?.let { io.github.elija7580.publit.data.PlanLink.isHere(it, here) } == true }
        val start = if (from != null) resolve(from, here) ?: return false else null
        val to = resolve(link.to, start?.point ?: here) ?: return false
        _state.update { it.copy(time = null, arriveBy = false, lastConnection = false) }
        route(start ?: Endpoint.Here, to)
        return true
    }

    /** A place of an event is being looked up (one at a time). */
    val resolving = MutableStateFlow<String?>(null)

    /**
     * Routes from here to a calendar event, arriving a few minutes before it starts (CalendarRouting on iOS).
     * Without a pin the place is looked up now, and only now. Returns false when no place was found.
     */
    suspend fun routeTo(a: io.github.elija7580.publit.data.CalendarAppointment): Boolean {
        val point = a.coordinate ?: run {
            if (resolving.value != null) return true
            resolving.value = a.id
            try {
                client.geocode(a.searchText, lastFix, L10n.locale.language.ifEmpty { "en" }).firstOrNull()?.let { LatLon(it.lat, it.lon) }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                log.note("calendar geocode error ${e.javaClass.simpleName}"); null
            } finally { resolving.value = null }
        } ?: return false
        _state.update {
            it.copy(from = Endpoint.Here, to = Endpoint.At(a.placeName, point), time = a.arriveBy, arriveBy = true,
                lastConnection = false, opened = null, appointment = a)
        }
        plan()
        return true
    }
    /** "Where to now?" from Nearby: Plan opens with the destination search. */
    val searchRequest = MutableStateFlow(0)
    fun requestSearch() { searchRequest.value++ }
    // The way back passes the stops in between the other way round.
    fun swap() { _state.update { s -> s.copy(from = s.to ?: Endpoint.Here, to = s.from, appointment = null, fromRadiusKm = s.toRadiusKm, toRadiusKm = s.fromRadiusKm, vias = s.vias.reversed()) }; plan() }
    fun setTime(time: Instant?, arriveBy: Boolean) { _state.update { it.copy(time = time, arriveBy = arriveBy, lastConnection = false) }; plan() }
    /** "Last": the last connection tonight, from the same places. */
    fun setLastConnection(day: Instant? = null) { _state.update { it.copy(time = day, arriveBy = false, lastConnection = true) }; plan() }
    /** Depart / Arrive / Last: keeps the picked day (and time where it still means something). */
    fun setMode(mode: io.github.elija7580.publit.data.TimeMode) {
        val s = _state.value
        if (mode == s.mode) return
        val t = io.github.elija7580.publit.data.PlanTime.timeFor(mode, s.time, s.lastConnection)
        if (mode == io.github.elija7580.publit.data.TimeMode.LAST) setLastConnection(t)
        else setTime(t, mode == io.github.elija7580.publit.data.TimeMode.ARRIVE)
    }
    fun setOptions(o: io.github.elija7580.publit.data.RouteOptions) {
        val old = _state.value.options
        io.github.elija7580.publit.data.RouteOptions.save(prefs, o)
        _state.update { it.copy(options = o) }
        // Only the order changed: the same routes, sorted again.
        if (old.copy(sort = o.sort) != o) plan()
    }
    fun open(it: Itinerary?) { _state.update { s -> s.copy(opened = it) } }
    /** Only routes that ride this line (RouteLineFilter); null shows every route again. Searches again when searched. */
    fun setLine(line: String?) {
        val clean = line?.let { io.github.elija7580.publit.data.RouteLineFilter.cleaned(it) }
        if (clean == _state.value.line) return
        _state.update { it.copy(line = clean, lineNotFound = false) }
        if (_state.value.searched) plan()
    }
    /** Every connection of the searched day (iOS PlanModel.dayRoutes), with the same options and via station. */
    /** One search of "Plan in sections" (iOS SectionPlanModel.liveSearch): on the street for walk, bike and car, else
     *  public transport with the section's own options on top of the route options. Unfiltered (the model picks). */
    suspend fun sectionSearch(q: SectionPlanModel.Query): List<Itinerary> =
        q.mode.streetMode?.let { client.streetRoutes(q.from, q.to, q.time, q.arriveBy, it) }
            ?: client.plan(q.from, q.to, q.time, q.arriveBy, options = q.options.applied(io.github.elija7580.publit.data.SectionOptions.sectionBase(_state.value.options))).itineraries

    /** Where the phone is, for "Current location" in "Plan in sections"; null without a fix. */
    suspend fun currentPoint(): LatLon? = here()

    suspend fun dayRoutes(): List<Itinerary> {
        val s = _state.value
        val to = s.to ?: return emptyList()
        val a = point(s.from) ?: return emptyList()
        val b = point(to) ?: return emptyList()
        val (start, end) = io.github.elija7580.publit.data.DayOverview.window(s.time ?: java.time.Instant.now())
        val all = io.github.elija7580.publit.data.DayOverview.collect(start, end) { cursor ->
            client.plan(a, b, start, false, maxWalk = s.options.maxWalkMinutes * 60, pageCursor = cursor, options = s.options, vias = s.vias)
        }
        return io.github.elija7580.publit.data.RouteLineFilter.filter(all, s.line)
    }
    /** The way back after [outbound] (iOS PlanModel.planReturn): ends swapped, leaving when it arrives. */
    fun planReturn(outbound: Itinerary) {
        val s = _state.value
        val to = s.to ?: return
        _state.update { it.copy(from = to, to = s.from, appointment = null, opened = null, time = outbound.endTime, arriveBy = false, lastConnection = false, fromRadiusKm = s.toRadiusKm, toRadiusKm = s.fromRadiusKm, vias = s.vias.reversed()) }
        plan()
    }

    /** A stop in between is being looked up (a place that is not a stop goes via the nearest one). */
    val resolvingVia = MutableStateFlow(false)
    /** Said under "Add stop" when no stop was found near the picked place. */
    val viaMissing = MutableStateFlow<String?>(null)

    /** A stop in between from a picked place (iOS PlanView.setVia): a stop as it is, any other place via the nearest
     *  stop within about a kilometre. [index] null: a new stop after the others; else that stop is replaced. */
    fun setVia(m: GeocodeMatch, index: Int? = null) {
        val vias = io.github.elija7580.publit.data.PlanVia
        fun put(v: io.github.elija7580.publit.data.PlanVia) {
            _state.update { it.copy(vias = if (index == null) vias.added(it.vias, v) else vias.replaced(it.vias, index, v)) }
            plan()
        }
        if (m.isStop && m.id.isNotBlank()) {
            viaMissing.value = null
            put(io.github.elija7580.publit.data.PlanVia(m.name, m.id, lat = m.lat, lon = m.lon)); return
        }
        viewModelScope.launch {
            resolvingVia.value = true
            val p = LatLon(m.lat, m.lon)
            val near = try {
                val d = 0.01
                io.github.elija7580.publit.data.PlanVia.nearest(client.mapStops(LatLon(p.lat - d, p.lon - d), LatLon(p.lat + d, p.lon + d), 16), p)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { log.note("via stops error ${e.javaClass.simpleName}"); null }
            resolvingVia.value = false
            if (near == null) { viaMissing.value = L10n.f("No station found near “%@”.", m.name); return@launch }
            viaMissing.value = null
            put(io.github.elija7580.publit.data.PlanVia(near.name, near.stationId, lat = near.coordinate.lat, lon = near.coordinate.lon))
        }
    }
    fun setViaStay(index: Int, minutes: Int) {
        val v = _state.value.vias.getOrNull(index) ?: return
        _state.update { s -> s.copy(vias = s.vias.toMutableList().also { it[index] = v.copy(stayMinutes = minutes.coerceAtLeast(0)) }) }; plan()
    }
    fun removeVia(index: Int) {
        if (index !in _state.value.vias.indices) return
        _state.update { s -> s.copy(vias = s.vias.filterIndexed { i, _ -> i != index }) }; plan()
    }
    fun moveVia(index: Int, step: Int) {
        _state.update { s -> s.copy(vias = io.github.elija7580.publit.data.PlanVia.moved(s.vias, index, step)) }; plan()
    }

    /** A search for building a route leg by leg (#142, #143): from a point onward, with the own route options. */
    suspend fun planOnward(from: LatLon, to: LatLon, time: Instant, cursor: String? = null): io.github.elija7580.publit.data.PlanResponse {
        val o = _state.value.options
        return client.plan(from, to, time, false, o.maxWalkMinutes * 60, cursor, o)
    }

    /** A change no longer works: an earlier way that still catches the same connection (CatchEarlier). */
    /** Wish #45: the search for the same connection at another time. */
    val shiftSearch: io.github.elija7580.publit.data.RouteShift.Search get() = io.github.elija7580.publit.data.RouteShift.search(client)

    suspend fun catchEarlier(route: Itinerary): io.github.elija7580.publit.data.CatchEarlier.Rescue? {
        // Via a station: the earlier way is planned without it and could miss it.
        if (_state.value.vias.isNotEmpty()) return null
        val o = _state.value.options
        // Off the main thread: the chances of every change, decoding and live times would hold up taps.
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            io.github.elija7580.publit.data.CatchEarlier.search(route, { from, to, at ->
                client.plan(from.coordinate, to.coordinate, at, true, o.maxWalkMinutes * 60, options = o, fromStop = from.stopId).itineraries
            }, departures = { stopId, mode, from, window ->
                client.departures(stopId, 40, modes = mode, time = from, window = window, maxAge = 300).stopTimes
            })
        }
    }

    /** The whole trip of one vehicle, all its stops. */
    suspend fun trip(id: String): Itinerary = client.trip(id)

    /** Search as you type, 300 ms after the last key. */
    fun query(text: String) {
        geocode?.cancel()
        if (text.trim().length < 2) { _matches.value = emptyList(); return }
        geocode = viewModelScope.launch {
            delay(300)
            try {
                // Publit#255 (iOS #112): your own town first, also without a position (Home, Work, a saved place).
                // A "…straße" query also asks for stops spelt "…str."; that second answer may fail.
                val bias = io.github.elija7580.publit.data.SearchBias
                val near = bias.anchor(lastFix, savedPlaces())
                val language = L10n.locale.language.ifEmpty { "en" }
                _matches.value = kotlinx.coroutines.coroutineScope {
                    val short = bias.abbreviated(text.trim())?.let { spelling ->
                        async {
                            try { client.geocode(spelling, near, language, "STOP") }
                            catch (e: CancellationException) { throw e } catch (e: Exception) { log.note("geocode (str.) error ${e.javaClass.simpleName}"); emptyList<GeocodeMatch>() }
                        }
                    }
                    val found = client.geocode(text.trim(), near, language)
                    bias.nearFirst(bias.adding(short?.await() ?: emptyList(), found), near)
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { log.note("geocode error ${e.javaClass.simpleName}") }
        }
    }

    /** Street and number at a point picked on the map, null when unknown (ChooseOnMapView on iOS). */
    suspend fun addressAt(p: LatLon): String? = try {
        io.github.elija7580.publit.data.MapPick.label(client.reverseGeocode(p, L10n.locale.language.ifEmpty { "en" }))
    } catch (e: CancellationException) { throw e } catch (e: Exception) { log.note("reverse geocode error ${e.javaClass.simpleName}"); null }
    /** Where "Choose on map" opens: the last fix, else a fresh one if location is allowed. */
    suspend fun mapStart(): LatLon? = lastFix ?: withTimeoutOrNull(4_000) { here() }

    private suspend fun here(): LatLon? {
        if (location.access() == LocationAccess.NOT_ASKED) return null
        return withTimeoutOrNull(10_000) { location.fixes.firstOrNull()?.coordinate }?.also { lastFix = it }
    }

    private suspend fun point(e: Endpoint): LatLon? = when (e) { Endpoint.Here -> here(); is Endpoint.At -> e.point }

    /** Start/destination pairs searched before (RecentSearches on iOS): at most 20, newest first. */
    val recents = MutableStateFlow(loadRecents())

    private fun loadRecents(): List<Recent> = runCatching {
        val a = org.json.JSONArray(prefs.getString("publit.recents.v1", "[]"))
        (0 until a.length()).map { i -> a.getJSONObject(i).let { o ->
            Recent(o.optString("fromName").takeIf { n -> n.isNotEmpty() && o.has("fromLat") }?.let { n -> Endpoint.At(n, LatLon(o.getDouble("fromLat"), o.getDouble("fromLon"))) } ?: Endpoint.Here,
                Endpoint.At(o.getString("toName"), LatLon(o.getDouble("toLat"), o.getDouble("toLon")))) } }
    }.getOrDefault(emptyList())

    private fun saveRecents(list: List<Recent>) {
        val a = org.json.JSONArray()
        list.forEach { r -> a.put(org.json.JSONObject().apply {
            (r.from as? Endpoint.At)?.let { f -> put("fromName", f.name); put("fromLat", f.point.lat); put("fromLon", f.point.lon) }
            put("toName", r.to.name); put("toLat", r.to.point.lat); put("toLon", r.to.point.lon) }) }
        prefs.edit().putString("publit.recents.v1", a.toString()).apply()
        recents.value = list
    }

    private fun remember(from: Endpoint, to: Endpoint) {
        val t = to as? Endpoint.At ?: return
        val r = Recent(from, t)
        saveRecents((listOf(r) + recents.value.filter { it.key != r.key }).take(20))
    }

    fun removeRecent(r: Recent) = saveRecents(recents.value.filter { it.key != r.key })
    fun clearRecents() = saveRecents(emptyList())

    fun plan() {
        val s = _state.value
        val to = s.to ?: return
        remember(s.from, to)
        search?.cancel()
        // Last connection: searched backwards from the end of the service day.
        val qt = if (s.lastConnection) io.github.elija7580.publit.data.PlanTime.lastDeadline(s.time) else s.time
        val qa = s.lastConnection || s.arriveBy
        pageTime = qt
        searchNo++
        search = viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null, routes = emptyList(), note = null, noteIsWalk = false, walkOnly = null, searched = true, street = emptyList(), badges = emptyMap(), waits = emptyMap(), lineNotFound = false) }
            try {
                val a = point(s.from)
                val b = point(to)
                if (a == null || b == null) {
                    _state.update { it.copy(loading = false, error = L10n.t("Location is off. Choose a start point, or allow location access in Settings.")) }
                    return@launch
                }
                if (s.isAreaSearch) { areaSearch(s, a, b, qt, qa); return@launch }
                _state.update { it.copy(fromArea = null, toArea = null) }
                // Longer walks only when nothing is found (as Reach.walkSteps on iOS).
                var found = emptyList<Itinerary>()
                var res: io.github.elija7580.publit.data.PlanResponse? = null
                val o = s.options
                val street = (if (s.lastConnection) emptyList() else o.comparisonModes).map { m -> async { runCatching { client.streetRoutes(a, b, qt, qa, m) }.getOrDefault(emptyList()) } }
                val firstWalk = o.maxWalkMinutes * 60
                pageWalk = firstWalk; pageOptions = o; pageNearest = null
                // Late trains whose timetable time has passed (the router leaves them out): searched from 30 min
                // earlier alongside, with live times, and listed while they have not left (LateTrains, iOS build 110).
                val lateBase = qt ?: java.time.Instant.now()
                val lateSearch = if (qa) null else async {
                    val lw = if (o.firstMile == io.github.elija7580.publit.data.FirstMile.CAR) o.copy(firstMile = io.github.elija7580.publit.data.FirstMile.WALK) else o
                    runCatching { client.plan(a, b, lateBase.minusSeconds(io.github.elija7580.publit.data.LateTrains.LOOKBACK_SECONDS), false, firstWalk, options = lw, vias = s.vias) }.getOrNull()
                }
                var note: String? = null
                // The routes were searched with a longer walk than the usual 30 min.
                var longWalk = false
                // Park & Ride: drive to a station near home (one or two searches, see ParkAndRide); when every
                // route drives most of the way, the usual routes are shown instead.
                val car = if (o.firstMile == io.github.elija7580.publit.data.FirstMile.CAR)
                    ParkAndRide.search(minOf(firstWalk, ParkAndRide.MAX_DRIVE_SECONDS)) { d -> client.plan(a, b, qt, qa, d, options = o, vias = s.vias) }
                else null
                if (car != null) {
                    res = car.response
                    found = io.github.elija7580.publit.data.SmartRouting.run { if (isEnabled) pruned(car.routes) else car.routes }
                        .filter { !it.isDetour }.distinctBy { it.routeKey }
                    pageWalk = car.drive; pageNearest = car.nearest
                } else {
                    val w = if (o.firstMile == io.github.elija7580.publit.data.FirstMile.CAR) o.copy(firstMile = io.github.elija7580.publit.data.FirstMile.WALK) else o
                    pageOptions = w
                    fun keep(list: List<Itinerary>) = io.github.elija7580.publit.data.SmartRouting.run { if (isEnabled) pruned(list) else list }
                        .filter { !it.isDetour }.distinctBy { it.routeKey }
                    val carOptions = w.copy(firstMile = io.github.elija7580.publit.data.FirstMile.CAR)
                    when (val f = ParkAndRide.walkingFirst(firstWalk, w.maxWalkMinutes != io.github.elija7580.publit.data.RouteOptions.DEFAULT_WALK,
                        walk = { walk -> val r = client.plan(a, b, qt, qa, walk, options = w, vias = s.vias); r to keep(r.itineraries) },
                        car = { ParkAndRide.search(ParkAndRide.MAX_DRIVE_SECONDS) { d -> client.plan(a, b, qt, qa, d, options = carOptions, vias = s.vias) } })) {
                        is ParkAndRide.Found.Walk -> {
                            res = f.response; found = f.routes; pageWalk = f.walk
                            longWalk = f.walk > io.github.elija7580.publit.data.RouteOptions.DEFAULT_WALK * 60
                        }
                        is ParkAndRide.Found.Car -> {
                            res = f.result.response; found = keep(f.result.routes)
                            pageWalk = f.result.drive; pageNearest = f.result.nearest; pageOptions = carOptions
                            note = ParkAndRide.fallbackNote
                        }
                    }
                }
                // Only routes with the chosen line (Publit#323): the page is filtered, and later pages are asked for
                // (at most RouteLineFilter.EXTRA_PAGES) while too few routes ride it.
                val lineFilter = io.github.elija7580.publit.data.RouteLineFilter
                val line = s.line
                val foundAny = found.isNotEmpty()
                var nextCursor = res?.nextPageCursor
                if (line != null) {
                    found = lineFilter.filter(found, line)
                    var asked = 0
                    while (lineFilter.needsMore(found.size, asked, nextCursor != null)) {
                        asked++
                        val po = pageOptions ?: o
                        val page = client.plan(a, b, qt, qa, pageWalk ?: firstWalk, nextCursor, po, vias = s.vias)
                        var more = page.itineraries.filter { !it.isDetour }
                        if (po.firstMile == io.github.elija7580.publit.data.FirstMile.CAR) more = ParkAndRide.nearStations(ParkAndRide.sensible(more), pageNearest)
                        found = (found + lineFilter.filter(more, line)).distinctBy { it.routeKey }
                        nextCursor = page.nextPageCursor
                    }
                    found = if (qa) found.sortedBy { it.endTime } else found.sortedBy { it.startTime }
                }
                val late = lateSearch?.await()?.itineraries?.filter { !it.isDetour }?.let {
                    io.github.elija7580.publit.data.LateTrains.stillReachable(lineFilter.filter(it, line), lateBase, java.time.Instant.now(), found.map { r -> r.routeKey }.toSet())
                }.orEmpty()
                if (late.isNotEmpty()) found = (found + late).sortedBy { it.startTime }
                // Last connection: only rides that have not left yet.
                val fetched = found
                if (s.lastConnection) found = io.github.elija7580.publit.data.LastConnection.upcoming(found)
                // Walking joins the routes when it is a real choice (iOS PlanModel.merge, Publit#110): about as fast as
                // the fastest ride, short, or there before any ride door to door. Not for "Last": a walk is no connection.
                // With no ride at all the walk stays the quiet row below, as before.
                // Walking the whole way rides no line: not listed with a line filter.
                val listedWalk = if (s.lastConnection || found.isEmpty() || line != null) null
                    else io.github.elija7580.publit.data.StreetComparison.merge(found, res?.direct.orEmpty()).firstOrNull()?.takeIf { it.isDirect }
                if (listedWalk != null) found = listOf(listedWalk) + found
                // Found with a longer walk: say so, the walk is part of the decision (Reach.longWalkNote on iOS).
                val walkNote = if (longWalk) io.github.elija7580.publit.data.Reach.longWalkNote(found) else null
                if (walkNote != null) note = walkNote
                io.github.elija7580.publit.data.SmartRouting.offered = found
                if (io.github.elija7580.publit.data.SmartRouting.isEnabled) Thread { runCatching { io.github.elija7580.publit.data.DelayHistoryStore.refresh(found) } }.start()
                io.github.elija7580.publit.data.SmartRouting.offeredArriveBy = qa
                val best = found.filter { !it.isDirect }.minOfOrNull { it.duration }
                val comparisons = io.github.elija7580.publit.data.StreetComparison.from(res?.direct.orEmpty() + street.flatMap { it.await() })
                    // Walking appears once: in the list when it is a choice, otherwise in the comparison.
                    .filter { it.isRealistic(best) && !(it.mode == "WALK" && listedWalk != null) }
                log.note("plan: ${found.size} routes")
                _state.update {
                    it.copy(loading = false, routes = found, note = note, noteIsWalk = walkNote != null, nextCursor = nextCursor, previousCursor = res?.previousPageCursor, street = comparisons,
                        badges = withLast(if (io.github.elija7580.publit.data.SmartRouting.isEnabled) io.github.elija7580.publit.data.SmartRouting.badges(found, qa) else emptyMap(), found, s.lastConnection),
                        walkOnly = if (s.lastConnection || listedWalk != null || line != null) null else res?.direct?.firstOrNull(),
                        lineNotFound = line != null && found.isEmpty() && foundAny,
                        error = if (line != null && found.isEmpty() && foundAny) L10n.f("No route with line %@ found.", line)
                        else if (s.lastConnection && found.isEmpty() && fetched.isNotEmpty()) L10n.t("The last connection there has already left. Choose another day.")
                        else if (found.isEmpty() && (s.lastConnection || res?.direct.isNullOrEmpty())) (if (o.ownTickets.isNotEmpty()) L10n.t("No connection is fully covered by your tickets. Change them in Route options to see all.") else L10n.t("No connections found.")) else null)
                }
                addWaitingRoutes(found, a, qt, qa, s.vias.isNotEmpty())
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                log.note("plan error ${e.javaClass.simpleName}")
                _state.update { it.copy(loading = false, error = e.message ?: e.javaClass.simpleName) }
            }
        }
    }

    /** "Anywhere nearby" (iOS PlanModel.areaSearch): driving and walking searches side by side, the street legs on
     *  the area sides dropped, best first; no paging, no comparisons. One failing search leaves the other's routes. */
    private suspend fun areaSearch(s: PlanState, a: LatLon, b: LatLon, time: Instant?, arriveBy: Boolean) {
        val start = s.fromRadiusKm?.let { io.github.elija7580.publit.data.AreaPlan.Area(a, it) }
        val end = s.toRadiusKm?.let { io.github.elija7580.publit.data.AreaPlan.Area(b, it) }
        val results = kotlinx.coroutines.coroutineScope {
            io.github.elija7580.publit.data.AreaPlan.searches(start, end).map { legs ->
                async { runCatching { client.plan(a, b, time, arriveBy, options = s.options, area = legs).itineraries } }
            }.map { it.await() }
        }
        val lists = results.mapNotNull { it.getOrNull() }
        if (lists.isEmpty()) {
            val e = results.firstNotNullOfOrNull { it.exceptionOrNull() }
            if (e is CancellationException) throw e
            _state.update { it.copy(loading = false, error = e?.message ?: L10n.t("No connections found.")) }
            return
        }
        val all = io.github.elija7580.publit.data.AreaPlan.merge(lists, start, end, arriveBy)
        val found = io.github.elija7580.publit.data.RouteLineFilter.filter(all, s.line)
        val lineMissing = s.line != null && found.isEmpty() && all.isNotEmpty()
        _state.update {
            it.copy(loading = false, routes = found, fromArea = start, toArea = end, nextCursor = null, previousCursor = null, street = emptyList(),
                badges = emptyMap(), walkOnly = null, lineNotFound = lineMissing,
                error = if (lineMissing) L10n.f("No route with line %@ found.", s.line ?: "")
                else if (found.isEmpty()) L10n.t("No stop in this area has a connection. Try a larger radius.") else null)
        }
    }

    /** What the routes on screen were found with, so later pages search the same way. */
    private var pageWalk: Int? = null
    private var pageOptions: io.github.elija7580.publit.data.RouteOptions? = null
    private var pageNearest: Int? = null
    private var pageTime: Instant? = null
    /** Counts the searches: an earlier/later page still under way when a new search starts belongs to the old one. */
    private var searchNo = 0

    /** The route that leaves last carries "Last connection", first on its line. */
    private fun withLast(badges: Map<String, List<io.github.elija7580.publit.data.SmartRouting.Badge>>, routes: List<Itinerary>, on: Boolean):
        Map<String, List<io.github.elija7580.publit.data.SmartRouting.Badge>> {
        if (!on) return badges
        val l = io.github.elija7580.publit.data.LastConnection.last(routes) ?: return badges
        val last = io.github.elija7580.publit.data.SmartRouting.Badge.LAST_CONNECTION
        return badges + (l.routeKey to (listOf(last) + badges[l.routeKey].orEmpty().filter { it != last }))
    }

    /**
     * Earlier departures the router leaves out because they only wait longer at a change (LongerWait, iOS build 132):
     * listed after the routes, marked with the wait. Departure searches only (not Arrive by, Last, Park & Ride, via).
     */
    private fun addWaitingRoutes(listed: List<Itinerary>, from: LatLon, time: Instant?, arriveBy: Boolean, hasVia: Boolean) {
        val opts = pageOptions ?: _state.value.options
        if (arriveBy || hasVia || opts.firstMile == io.github.elija7580.publit.data.FirstMile.CAR || listed.isEmpty()) return
        val no = searchNo
        val walk = pageWalk ?: (opts.maxWalkMinutes * 60)
        val earliest = maxOf(time ?: Instant.now(), Instant.now().minusSeconds(60))
        viewModelScope.launch {
            val extra = runCatching {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    io.github.elija7580.publit.data.LongerWait.search(listed, earliest) { out, ready ->
                        client.plan(from, out.from.coordinate, ready, true, walk, options = opts).itineraries.filter { !it.isDetour }
                    }
                }
            }.getOrDefault(emptyList())
            if (no != searchNo || extra.isEmpty()) return@launch
            _state.update { st ->
                val known = st.routes.map { it.routeKey }.toHashSet()
                val add = extra.filter { it.first.routeKey !in known && (st.line == null || io.github.elija7580.publit.data.RouteLineFilter.rides(it.first, st.line)) }
                if (add.isEmpty()) st
                else st.copy(routes = st.routes.filter { it.isDirect } + (st.routes.filter { !it.isDirect } + add.map { it.first }).sortedBy { it.startTime },
                    waits = st.waits + add.associate { it.first.routeKey to it.second })
            }
        }
    }

    fun later() = page(true)
    fun earlier() = page(false)

    private fun page(next: Boolean) {
        val s = _state.value
        val cursor = (if (next) s.nextCursor else s.previousCursor) ?: return
        val to = s.to ?: return
        val no = searchNo
        viewModelScope.launch {
            try {
                val a = point(s.from) ?: return@launch
                val b = point(to) ?: return@launch
                val o = pageOptions ?: s.options
                fun usable(r: io.github.elija7580.publit.data.PlanResponse): List<Itinerary> {
                    var more = r.itineraries.filter { !it.isDetour }
                    if (o.firstMile == io.github.elija7580.publit.data.FirstMile.CAR)
                        more = ParkAndRide.nearStations(ParkAndRide.sensible(more), pageNearest)
                    if (s.lastConnection) more = io.github.elija7580.publit.data.LastConnection.upcoming(more)
                    val known = s.routes.map { it.routeKey }.toHashSet()
                    return io.github.elija7580.publit.data.RouteLineFilter.filter(more, s.line).filter { it.routeKey !in known }
                }
                suspend fun fetch(c: String) = client.plan(a, b, if (s.lastConnection) pageTime else s.time, s.lastConnection || s.arriveBy, pageWalk ?: (s.options.maxWalkMinutes * 60), c, o, vias = s.vias)
                var res = fetch(cursor)
                var more = usable(res)
                // With a line filter (Publit#323) a page may hold no route with the line: up to EXTRA_PAGES more.
                var asked = 0
                while (s.line != null && more.isEmpty() && asked < io.github.elija7580.publit.data.RouteLineFilter.EXTRA_PAGES) {
                    val c = (if (next) res.nextPageCursor else res.previousPageCursor) ?: break
                    asked++
                    if (no != searchNo) return@launch
                    res = fetch(c)
                    more = usable(res)
                }
                // A new search was started meanwhile: these routes are for the old one and must not join its list.
                if (no != searchNo) return@launch
                _state.update { st ->
                    if (next) st.copy(routes = (st.routes + more).distinctBy { it.routeKey }, nextCursor = res.nextPageCursor)
                    else st.copy(routes = (more + st.routes).distinctBy { it.routeKey }, previousCursor = res.previousPageCursor)
                }
            } catch (e: CancellationException) { throw e } catch (_: Exception) {}
        }
    }
}
