package io.github.elija7580.publit.data

import io.github.elija7580.publit.core.LatLon
import io.github.elija7580.publit.core.Polyline
import kotlinx.serialization.Serializable
import java.time.Instant
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** One vehicle trip between two consecutive stops, with the shape it travels on (/api/v6/map/trips). */
@Serializable
data class TripSegment(
    val trips: List<TripInfo> = emptyList(), val routeColor: String? = null, val mode: String, val distance: Double = 0.0,
    val from: SegmentStop, val to: SegmentStop, val departure: ApiInstant, val arrival: ApiInstant,
    val scheduledDeparture: ApiInstant, val scheduledArrival: ApiInstant? = null, val realTime: Boolean = false, val polyline: String = "",
) {
    @Serializable data class TripInfo(val tripId: String, val displayName: String? = null, val routeShortName: String? = null)
}

/** Bike and scooter sharing in a map rectangle (/api/v1/rentals). */
@Serializable
data class RentalsResponse(val providerGroups: List<Group> = emptyList(), val stations: List<Station> = emptyList(), val vehicles: List<Vehicle> = emptyList()) {
    @Serializable data class Group(val id: String, val name: String, val color: String? = null)
    @Serializable data class Station(val id: String, val providerGroupId: String, val name: String, val lat: Double, val lon: Double,
                                     val numVehiclesAvailable: Int? = null, val formFactors: List<String>? = null, val rentalUriWeb: String? = null,
                                     val rentalUriAndroid: String? = null)
    @Serializable data class Vehicle(val id: String, val providerGroupId: String, val lat: Double, val lon: Double, val formFactor: String? = null,
                                     val isReserved: Boolean? = null, val isDisabled: Boolean? = null, val rentalUriWeb: String? = null,
                                     val rentalUriAndroid: String? = null) { val isAvailable get() = isReserved != true && isDisabled != true }
    fun groupName(id: String) = providerGroups.firstOrNull { it.id == id }?.name ?: id
}

/** Distances along a polyline, to place a vehicle at a share of the way between two stops. */
class PolylineRuler(points: List<LatLon>) {
    val points = points.filter { it.lat in -90.0..90.0 && it.lon in -180.0..180.0 }
    private val cumulative = DoubleArray(this.points.size).also { acc ->
        for (i in 1 until this.points.size) acc[i] = acc[i - 1] + this.points[i - 1].distanceTo(this.points[i])
    }
    val length get() = cumulative.lastOrNull() ?: 0.0

    /** Point `meters` along the line, and the direction of travel there (degrees from north). */
    fun point(meters: Double): Pair<LatLon, Double?>? {
        val first = points.firstOrNull() ?: return null
        if (points.size == 1 || !meters.isFinite()) return first to null
        val d = meters.coerceIn(0.0, length)
        var lo = 0; var hi = cumulative.size - 1
        while (hi - lo > 1) { val mid = (lo + hi) / 2; if (cumulative[mid] <= d) lo = mid else hi = mid }
        val a = points[lo]; val b = points[hi]
        val span = cumulative[hi] - cumulative[lo]
        val f = if (span > 0) (d - cumulative[lo]) / span else 0.0
        return LatLon(a.lat + (b.lat - a.lat) * f, a.lon + (b.lon - a.lon) * f) to bearing(a, b)
    }

    private fun bearing(a: LatLon, b: LatLon): Double? {
        if (a == b) return null
        val p1 = Math.toRadians(a.lat); val p2 = Math.toRadians(b.lat); val dl = Math.toRadians(b.lon - a.lon)
        val deg = Math.toDegrees(atan2(sin(dl) * cos(p2), cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)))
        return if (deg < 0) deg + 360 else deg
    }
}

/**
 * A vehicle drawn on the map at its estimated position. [compact]: close in, drawn as a small dot without its name
 * because its badge would touch another one (LiveMap.declutter, as on iOS).
 */
data class LiveVehicle(val id: String, val name: String, val mode: String, val colorHex: String, val coordinate: LatLon,
                       val heading: Double?, val nextStop: String, val delayMinutes: Int, val realTime: Boolean,
                       val compact: Boolean = false)

/** Part of a line's route, drawn once however many vehicles use it. */
data class LineShape(val id: String, val mode: String, val colorHex: String, val points: List<LatLon>)

/**
 * A train or metro station on the zoomed-out city map: a dot on its lines, the biggest named (MapHub on iOS).
 * [rail]: trains stop there (a blue dot, metro only: light). [primary]: the most important named station in view,
 * its name a size bigger ("Wien Hbf" over "Wien Meidling").
 */
data class MapHub(val id: String, val name: String, val coordinate: LatLon, val importance: Double, val labeled: Boolean,
                  val rail: Boolean = false, val primary: Boolean = false)

/** The way one vehicle takes through the visible area, stop to stop. */
class VehicleTrack(val id: String, val name: String, val mode: String, val colorHex: String, val realTime: Boolean, val pieces: List<Piece>) {
    class Piece(val departure: Instant, val arrival: Instant, val ruler: PolylineRuler, val toName: String, val delayMinutes: Int)

    /** Where the vehicle is at `t`; null before it comes or after it has left the area. */
    fun vehicle(t: Instant): LiveVehicle? {
        pieces.forEachIndexed { i, p ->
            if (t < p.departure) {
                val waiting = if (i > 0) t >= pieces[i - 1].arrival else p.departure.epochSecond - t.epochSecond < 60
                val start = p.ruler.points.firstOrNull()
                return if (waiting && start != null) make(start, null, p.toName, p.delayMinutes) else null
            }
            if (t <= p.arrival) {
                val span = (p.arrival.toEpochMilli() - p.departure.toEpochMilli()).toDouble()
                val f = if (span > 0) (t.toEpochMilli() - p.departure.toEpochMilli()) / span else 1.0
                val (pos, heading) = p.ruler.point(f * p.ruler.length) ?: return null
                return make(pos, heading, p.toName, p.delayMinutes)
            }
        }
        return null
    }

    private fun make(pos: LatLon, heading: Double?, next: String, delay: Int) = LiveVehicle(id, name, mode, colorHex, pos, heading, next, delay, realTime)
}

/** Turns /map/trips segments into line shapes and vehicle tracks (LiveMap on iOS). */
object LiveMap {
    private val excluded = setOf("AIRPLANE")
    private const val MAX_SEGMENT = 200_000.0
    /** 2500 since Dec 2026 (was 1500): buses over a whole city (iOS LiveMap.maxShapes). */
    const val MAX_SHAPES = 2500
    /** 500 since Dec 2026 (was 300): over a city view buses and trams move too (iOS LiveMap.maxVehicles). */
    const val MAX_VEHICLES = 500

    class Snapshot(val shapes: List<LineShape>, val tracks: List<VehicleTrack>)

    /**
     * How much of the network the map shows at a zoom level (LiveMap.Tier on iOS). CITY: a city as a whole, like
     * Apple Maps' transit view (wish 2.12.2026): metros and trains in colour, trams (and buses, closer in) as thin
     * grey lines, the big stations named; only trains and metros move. OVERVIEW: trains only, as dots.
     */
    enum class Tier { DETAIL, CITY, OVERVIEW }

    /** Zoomed out, trams and buses are a quiet grey web under the metro and train lines. */
    const val CITY_GREY_HEX = "8E949C"
    /** Railway blue of the zoomed-out map until build 145 (now each train keeps its badge colour); rail hub dots. */
    const val RAIL_BLUE_HEX = "3F7BE0"

    /**
     * A line has one colour everywhere: on the map the same as on its badge ([RouteStyled.lineColors]), the
     * feed's own, else the operator's ([TrainBrand]), else the train's tier or the mode's (iOS LiveMap.colorHex).
     * Until build 145 trains without a feed colour were one railway blue zoomed out and the mode's colour close
     * in, so the same train was teal in the list and blue on the map. Over a city trams and buses stay grey.
     */
    fun colorHex(routeColor: String?, mode: String, tier: Tier, line: String? = null, tripId: String? = null): String {
        // Dec 2026 (after build 146): trams and buses keep their colour over a city too (iOS LiveMap.colorHex).
        return MapLineStyle(mode, routeColor, line, tripId).lineColors.background
    }

    /** A map segment's line as [RouteStyled], so the map resolves colours like the badges. */
    private data class MapLineStyle(
        override val mode: String,
        override val routeColor: String?,
        override val routeShortName: String?,
        override val brandTripId: String?,
    ) : RouteStyled {
        override val routeTextColor: String? get() = null
        override val displayName: String? get() = null
    }

    /** What a tier draws. */
    fun shows(mode: String, tier: Tier, buses: Boolean) = when (tier) {
        Tier.DETAIL -> true
        Tier.OVERVIEW -> isRail(mode)
        Tier.CITY -> when (ModeGroup.of(mode)) { ModeGroup.BUS -> buses && mode != "COACH"; ModeGroup.OTHER -> false; else -> true }
    }

    /** Vehicles a tier moves: in the city view only trains and metros. */
    /** Over a city every vehicle moves as a dot (Dec 2026, before only trains and metros); over a region only trains. */
    fun moves(mode: String, tier: Tier) = tier != Tier.OVERVIEW || isRail(mode)

    /** Zoomed out: trains and metros thicker, trams and buses a fine web under them (see [lineWidth]). */
    fun thinWidth(mode: String) = lineWidth(mode, Tier.CITY)

    // Look like Apple Maps' transit view (Dec 2026, iOS LiveMap: same rules and numbers).

    /** Railway blue on dark maps: a touch lighter, as Apple draws it at night. */
    const val RAIL_BLUE_DARK_HEX = "4C8DF6"
    /** The grey web of trams and buses on dark maps: quieter than the light map's grey. */
    const val CITY_GREY_DARK_HEX = "6F7782"

    /** Colour a line is drawn in: the zoomed-out blue and grey get their night shades, the rest LineColors.strokeHex. */
    fun strokeHex(hex: String, dark: Boolean): String {
        if (!dark) return LineColors.strokeHex(hex, false)
        return when (LineColors.normalized(hex)) {
            RAIL_BLUE_HEX -> RAIL_BLUE_DARK_HEX
            CITY_GREY_HEX -> CITY_GREY_DARK_HEX
            else -> LineColors.strokeHex(hex, true)
        }
    }

    /**
     * Line width (dp). Close in 4 for trains and metros, 3 for trams, 2.5 for buses. Zoomed out, as on Apple's transit
     * map: trains and metros 2.25, trams and ferries 1.25, buses 1.
     */
    fun lineWidth(mode: String, tier: Tier): Float {
        val group = ModeGroup.of(mode)
        val rail = group == ModeGroup.TRAIN || group == ModeGroup.SUBURBAN || group == ModeGroup.SUBWAY
        return if (tier == Tier.DETAIL) when { rail -> 4f; group == ModeGroup.TRAM -> 3f; else -> 2.5f }
        else when { rail -> 2.25f; group == ModeGroup.TRAM || group == ModeGroup.FERRY -> 1.25f; else -> 1f }
    }

    /** Opacity of a line: the grey web zoomed out stays behind the coloured lines. */
    /** Buses, drawn over the whole city view since Dec 2026, a step quieter than trams (iOS LiveMap.lineAlpha). */
    fun lineAlpha(hex: String, tier: Tier, mode: String = ""): Float = when {
        tier == Tier.DETAIL -> 1f
        LineColors.normalized(hex) == CITY_GREY_HEX -> if (ModeGroup.of(mode) == ModeGroup.BUS) 0.55f else 0.8f
        // Over a city every bus line in its own colour, a little lighter so trams and metros lead.
        tier == Tier.CITY && ModeGroup.of(mode) == ModeGroup.BUS -> 0.8f
        else -> 1f
    }

    /** Diameter of a vehicle drawn as a dot: 8 over a city (and close in when crowded), 6 over a region (was 8–13). */
    fun dotSize(tier: Tier) = if (tier == Tier.OVERVIEW) 6f else 8f

    /** A station symbol's fill: the mode's colour, on a dark map lifted towards white until it stands off the map (Publit#335). */
    const val MINIMUM_SYMBOL_CONTRAST = 2.4
    fun symbolHex(mode: String, dark: Boolean): String {
        val hex = ModeStyle.defaultHex(mode)
        val c = LineColors.RGB.parse(hex)
        if (!dark || c == null || LineColors.contrast(c, LineColors.darkSurface) >= MINIMUM_SYMBOL_CONTRAST) return hex
        for (step in 1..20) {
            val f = step / 20.0
            val m = LineColors.RGB(c.r + (1 - c.r) * f, c.g + (1 - c.g) * f, c.b + (1 - c.b) * f)
            if (LineColors.contrast(m, LineColors.darkSurface) >= MINIMUM_SYMBOL_CONTRAST) return m.hex
        }
        return "FFFFFF"
    }

    /**
     * Seconds of trips asked for ahead of now (LiveMap.window on iOS). Close in 5 min. Zoomed out the lines are the
     * point and a few minutes leave gaps wherever no train happens to run: city view 15 min, region 30, countries 20.
     * Measured 4.12.2026, Vienna (gzip): city 0.81 MB for 8 min, 0.96 MB for 18; region 0.72 → 0.88 MB for 33 min
     * (rail hops x2.3); Central Europe at zoom 6 1.83 → 1.98 MB for 23 min. Android asks anew every time (the lines
     * are not kept between answers), so there is no shorter refresh window.
     */
    fun windowSeconds(tier: Tier, wide: Boolean): Long = when (tier) {
        Tier.DETAIL -> 300L
        Tier.CITY -> 900L
        Tier.OVERVIEW -> if (wide) 1200L else 1800L
    }

    /** Close in, a line name needs this much room (dp): one that would touch a name already placed becomes a dot. */
    const val BADGE_GAP_POINTS = 40.0

    /** Names that stay: trains first, then metro, tram, bus; within a mode by id, so they do not jump between frames. */
    fun declutter(vehicles: List<LiveVehicle>, metersPerPoint: Double): List<LiveVehicle> {
        if (!metersPerPoint.isFinite() || metersPerPoint <= 0 || vehicles.size < 2) return vehicles
        val gap = BADGE_GAP_POINTS * metersPerPoint
        val order = vehicles.indices.sortedWith(compareByDescending<Int> { rank(vehicles[it].mode) }.thenBy { vehicles[it].id })
        val placed = ArrayList<LatLon>()
        val out = vehicles.toMutableList()
        for (i in order) {
            val v = vehicles[i]
            if (v.compact) continue
            if (placed.any { kotlin.math.abs(it.lat - v.coordinate.lat) * 111_000 < gap && it.distanceTo(v.coordinate) < gap }) out[i] = v.copy(compact = true)
            else placed += v.coordinate
        }
        return out
    }

    /** At most [MAX_SHAPES] lines in drawing order; over the cap the lowest ranks go first (the trains used to). */
    fun capped(shapes: List<LineShape>): List<LineShape> {
        val kept = if (shapes.size <= MAX_SHAPES) shapes
            else shapes.sortedWith(compareByDescending<LineShape> { rank(it.mode) }.thenBy { it.id }).take(MAX_SHAPES)
        return kept.sortedWith(compareBy({ rank(it.mode) }, { it.id }))
    }

    const val HUB_MERGE_METERS = 350.0
    const val MAX_HUBS = 250
    /** Names on the city view: about as many as Apple Maps shows over a city. */
    const val MAX_HUB_LABELS = 12
    /** Over a region only the biggest few stations, each a dot with its name. */
    const val MAX_OVERVIEW_HUBS = 8

    /**
     * Train and metro stations of the zoomed-out map, biggest first (LiveMap.hubs on iOS): in the city view each a dot,
     * the biggest named when no bigger name is closer than an eighth of the map; over a region only the few biggest,
     * named, a sixth of the map apart. The same station under two names within 350 m is one, with the shorter name
     * ("Wien Hbf" rather than "Wien Hauptbahnhof").
     */
    fun hubs(segments: List<TripSegment>, filter: ModeFilter, spanMeters: Double, tier: Tier = Tier.CITY): List<MapHub> {
        val best = LinkedHashMap<String, SegmentStop>()
        val railStops = HashSet<String>()
        for (s in segments) {
            if (s.mode in excluded || !filter.allows(s.mode) || !(isRail(s.mode) || ModeGroup.of(s.mode) == ModeGroup.SUBWAY)) continue
            for (p in listOf(s.from, s.to)) if (p.lat in -90.0..90.0 && p.lon in -180.0..180.0) {
                val key = p.stopId ?: "${p.name}@${p.lat},${p.lon}"
                best.putIfAbsent(key, p)
                if (isRail(s.mode)) railStops += key
            }
        }
        val sorted = best.entries.sortedWith(compareByDescending<Map.Entry<String, SegmentStop>> { it.value.importance ?: 0.0 }.thenBy { it.value.name })
        class Kept(val stop: SegmentStop, var name: String, var rail: Boolean)
        val kept = ArrayList<Kept>()
        for ((key, p) in sorted) {
            val at = LatLon(p.lat, p.lon)
            val k = kept.firstOrNull { LatLon(it.stop.lat, it.stop.lon).distanceTo(at) < HUB_MERGE_METERS }
            if (k != null) {
                if (p.name.length < k.name.length && p.name.length >= 3) k.name = p.name
                if (key in railStops) k.rail = true
                continue
            }
            kept += Kept(p, p.name, key in railStops)
            if (kept.size >= MAX_HUBS) break
        }
        val overview = tier == Tier.OVERVIEW
        val gap = maxOf(400.0, spanMeters / (if (overview) 6 else 8))
        val maxLabels = if (overview) MAX_OVERVIEW_HUBS else MAX_HUB_LABELS
        val named = ArrayList<LatLon>()
        val list = ArrayList<MapHub>()
        for (k in kept) {
            val at = LatLon(k.stop.lat, k.stop.lon)
            val free = named.size < maxLabels && (k.stop.importance ?: 0.0) > 0 && named.none { it.distanceTo(at) < gap }
            if (free) named += at
            // Over a region an unnamed station is no dot of its own: hundreds of them would be noise.
            if (overview && !free) continue
            list += MapHub(k.stop.stopId ?: k.name, k.name, at, k.stop.importance ?: 0.0, free, k.rail, free && named.size == 1)
        }
        return list
    }

    fun colorHex(routeColor: String?, mode: String): String {
        val c = (routeColor ?: "").trim('#', ' ').uppercase()
        return if (c.length == 6 && c.all { it in "0123456789ABCDEF" }) c else ModeStyle.defaultHex(mode)
    }

    /** Line shapes the mode filter lets through (see `vehicles`). */
    fun shapes(shapes: List<LineShape>, filter: ModeFilter): List<LineShape> = shapes.filter { filter.allows(it.mode) }

    /** Drawing order: buses at the bottom, rail on top. */
    fun rank(mode: String) = when (ModeGroup.of(mode)) {
        ModeGroup.BUS -> 0; ModeGroup.OTHER, ModeGroup.FERRY -> 1; ModeGroup.TRAM -> 2; ModeGroup.SUBWAY -> 3; ModeGroup.SUBURBAN -> 4; ModeGroup.TRAIN -> 5
    }

    /** Trains of every kind: what the zoomed-out map still shows. */
    /**
     * Zoomed out, a bus or tram hop without a shape longer than this is left out: drawn it is a straight grey stroke
     * across blocks and parks (feedback Dec 2026, "white lines"). Close in it stays (iOS LiveMap.isStrayStraight).
     */
    const val MAX_STRAIGHT_CITY_HOP_METERS = 2_500.0

    fun isStrayStraight(s: TripSegment, followsTracks: Boolean, tier: Tier): Boolean {
        if (tier == Tier.DETAIL || followsTracks) return false
        return when (ModeGroup.of(s.mode)) {
            ModeGroup.BUS, ModeGroup.TRAM -> LatLon(s.from.lat, s.from.lon).distanceTo(LatLon(s.to.lat, s.to.lon)) > MAX_STRAIGHT_CITY_HOP_METERS
            else -> false
        }
    }

    fun isRail(mode: String) = ModeGroup.of(mode).let { it == ModeGroup.TRAIN || it == ModeGroup.SUBURBAN }

    /**
     * How far a segment without live times moves for a delay known from elsewhere: from the stop the delay was found
     * at on (a minute's slack), only later, never earlier (iOS `LiveMap.knownShift`).
     */
    fun knownShift(s: TripSegment, known: TripLive.Known?): Long {
        val delay = known?.delaySeconds ?: return 0
        if (delay <= 0 || s.scheduledDeparture < known.scheduled.minusSeconds(60)) return 0
        return minOf(delay, 24 * 3600L)
    }

    /** [tier]: what the zoom level shows ([overview] = trains only); [buses]: in the city view, buses too (iOS LiveMap.build). */
    fun build(segments: List<TripSegment>, filter: ModeFilter, precision: Int, tolerance: Double, overview: Boolean = false,
              tier: Tier = if (overview) Tier.OVERVIEW else Tier.DETAIL, buses: Boolean = true,
              known: Map<String, TripLive.Known> = emptyMap()): Snapshot {
        val shapes = LinkedHashMap<String, LineShape>()
        val pieces = HashMap<String, MutableList<VehicleTrack.Piece>>()
        val info = HashMap<String, VehicleTrack>()
        for (s in segments) {
            if (s.mode in excluded || !filter.allows(s.mode) || s.arrival < s.departure || !shows(s.mode, tier, buses)) continue
            val trip = s.trips.firstOrNull() ?: continue
            val color = colorHex(s.routeColor, s.mode, tier, TransitLabels.clean(trip.routeShortName) ?: TransitLabels.clean(trip.displayName), trip.tripId)
            val way = trackPoints(s, Polyline.decode(s.polyline, precision))
            // `distance` is the length of the whole trip (927 km for a Frecciarossa): only a hop without a shape whose
            // stops lie that far apart is left out, it would be a straight line across the country (iOS, Milan feedback).
            if (way.points.size <= 2 && LatLon(s.from.lat, s.from.lon).distanceTo(LatLon(s.to.lat, s.to.lon)) > MAX_SEGMENT) continue
            if (isStrayStraight(s, way.followsTracks, tier)) continue
            val points = Polyline.simplify(way.points, tolerance)
            if (points.size < 2) continue
            val key = shapeKey(s, color, straight = !way.followsTracks)
            shapes.getOrPut(key) { LineShape(key, s.mode, color, points) }
            if (!moves(s.mode, tier)) continue
            // Without live data from Transitous, the delay the departure board found (extra live sources such as
            // VRR's) moves the vehicle too (wish #58).
            val shift = if (s.realTime) 0L else knownShift(s, known[trip.tripId])
            val departure = s.departure.plusSeconds(shift)
            val arrival = s.arrival.plusSeconds(shift)
            val delay = ((departure.epochSecond - s.scheduledDeparture.epochSecond) / 60.0).let { Math.round(it).toInt().coerceIn(-1440, 1440) }
            pieces.getOrPut(trip.tripId) { ArrayList() } += VehicleTrack.Piece(departure, arrival, PolylineRuler(points), s.to.name, delay)
            val live = s.realTime || known[trip.tripId]?.expected != null
            val had = info[trip.tripId]
            if (had == null) {
                val name = TransitLabels.clean(trip.routeShortName) ?: TransitLabels.clean(trip.displayName) ?: ModeStyle.label(s.mode)
                info[trip.tripId] = VehicleTrack(trip.tripId, name, s.mode, color, live, emptyList())
            } else if (live && !had.realTime) {
                info[trip.tripId] = VehicleTrack(had.id, had.name, had.mode, had.colorHex, true, emptyList())
            }
        }
        val tracks = pieces.mapNotNull { (id, list) -> info[id]?.let { VehicleTrack(id, it.name, it.mode, it.colorHex, it.realTime, list.sortedBy { p -> p.departure }) } }
        return Snapshot(capped(shapes.values.toList()), tracks)
    }

    /**
     * A shape this many times longer than the straight line between its two stops (and at least
     * [MIN_DETOUR_METERS] longer) does not follow the tracks: Metrovalencia's shapes run back and forth
     * across the city between two stations 500 m apart (Publit#224). Real shapes stay well below that.
     */
    const val MAX_DETOUR_RATIO = 2.5
    const val MIN_DETOUR_METERS = 1_000.0
    /**
     * ... and only when it also strays far from both stops: farther than they are apart, and more than 1.5 km.
     * A bus that goes round a river keeps its road (Krems to Mautern, bus 486: 2.6 km apart, 7.5 km over the
     * bridge, was drawn straight across the Danube, feedback 2026-11-30). Same as iOS.
     */
    const val MIN_STRAY_METERS = 1_500.0

    /** The way a segment is drawn and travelled (LiveMap.trackPoints on iOS). */
    class Way(val points: List<LatLon>, val followsTracks: Boolean)

    /** Its shape, or the straight hop between its stops when the shape wanders far off. */
    fun trackPoints(s: TripSegment, raw: List<LatLon>): Way {
        if (raw.size <= 2) return Way(raw, false)
        val from = LatLon(s.from.lat, s.from.lon); val to = LatLon(s.to.lat, s.to.lon)
        val direct = from.distanceTo(to)
        val length = raw.zipWithNext { a, b -> a.distanceTo(b) }.sum()
        if (length <= direct * MAX_DETOUR_RATIO || length - direct <= MIN_DETOUR_METERS) return Way(raw, true)
        val stray = raw.maxOf { minOf(it.distanceTo(from), it.distanceTo(to)) }
        return if (stray > maxOf(direct, MIN_STRAY_METERS)) Way(listOf(from, to), false) else Way(raw, true)
    }

    /** One drawing per hop and colour; a straight hop is the same line both ways, so drawn once for A–B and B–A. */
    fun shapeKey(s: TripSegment, color: String, straight: Boolean): String {
        val a = s.from.stopId ?: s.from.name; val b = s.to.stopId ?: s.to.name
        if (!straight) return "$a>$b|$color"
        return if (a <= b) "$a-$b|$color" else "$b-$a|$color"
    }

    /**
     * Vehicles inside the box at `t` that the mode filter lets through, rail first when there are too many to draw.
     * The filter is applied here too, not only in `build`: tracks loaded before a chip was tapped stay until the next
     * answer (or for 30 s when the request fails) and showed the modes just switched off.
     */
    fun vehicles(tracks: List<VehicleTrack>, t: Instant, min: LatLon, max: LatLon, filter: ModeFilter = ModeFilter()): List<LiveVehicle> {
        val list = tracks.filter { filter.allows(it.mode) }.mapNotNull { it.vehicle(t) }.filter { it.coordinate.lat in min.lat..max.lat && it.coordinate.lon in min.lon..max.lon }
        return if (list.size <= MAX_VEHICLES) list else list.sortedByDescending { rank(it.mode) }.take(MAX_VEHICLES)
    }

    /**
     * Vehicles are asked for from this long ago: a bus that stands at a stop for a minute or two keeps
     * the hop it came on and stays on the map, instead of vanishing until it leaves again (LiveMap.lookBack on iOS).
     */
    const val LOOK_BACK_SECONDS = 180L

    /** How often vehicle positions are worked out on the map: twice a second, every 2 s in battery saver. */
    fun frameMillis(batterySaver: Boolean) = if (batterySaver) 2_000L else 500L

    /** Simplification for a map showing `spanMeters` across: about a pixel or two. */
    fun tolerance(spanMeters: Double) = (spanMeters / 800).coerceIn(2.0, 500.0)
}
