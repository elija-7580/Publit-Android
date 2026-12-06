package io.github.elija7580.publit.ui

import androidx.compose.material.icons.filled.Close
import io.github.elija7580.publit.core.Fmt
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.elija7580.publit.core.L10n
import io.github.elija7580.publit.core.LatLon
import io.github.elija7580.publit.data.GeocodeMatch
import io.github.elija7580.publit.data.Leg
import io.github.elija7580.publit.data.MapStation
import io.github.elija7580.publit.data.MapStop
import io.github.elija7580.publit.data.ModeFilter
import io.github.elija7580.publit.data.ModeGroup
import io.github.elija7580.publit.data.OnBoardPlan
import io.github.elija7580.publit.data.TransitousClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.material.icons.filled.Layers
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Spans (degrees latitude) above which stations are not loaded: too much to show or download. */
private const val MAX_STATION_SPAN = 0.08
/** Up to this span every line and vehicle; wider only trains, as small dots (TransitMapModel on iOS). */
private const val MAX_LIVE_SPAN = 0.06
/**
 * Up to this span (a city and its outskirts, about 40 km) the map looks like Apple Maps' transit view (wish 2.12.2026,
 * iOS TransitMapModel.citySpan): every line thin, metros in colour, trams grey, the big stations named. From server zoom 10
 * on map/trips sends every mode; all of Vienna is about 600 KB a request.
 */
// Dec 2026: 0.6 (was 0.35): on a phone the span is the tall side, so the metros vanished at the zoom Apple Maps
// still shows a whole city's network (iOS TransitMapModel.citySpan).
private const val CITY_SPAN = 0.6
/**
 * Buses join the city view's grey lines up to this span. Dec 2026: the whole city view (was 0.15), quieter than the
 * trams (LiveMap.lineAlpha): every line is on the map, the mode filter at the top hides what is not needed.
 */
private const val CITY_BUS_SPAN = CITY_SPAN
/** Up to this span (a region, about 300 km) regional trains too: the server is asked at zoom 8. */
private const val REGIONAL_SPAN = 3.0
/**
 * Up to this span (a large country or several, about 1000 km) long-distance trains: asked at zoom 6, the server
 * sends only high-speed, long-distance and night trains (about 1 MB). All of Europe would be 4–11 MB an answer
 * (measured 29.11.2026): wider than this the rail network alone is shown.
 */
private const val MAX_OVERVIEW_SPAN = 10.0
/** Over a region the biggest stations stay named up to this span (about 110 km); wider, the base map's towns are enough. */
private const val OVERVIEW_HUB_SPAN = 1.0
/** Height of the map in dp for the spacing of vehicle names close in (LiveMap.declutter): about a phone's. */
private const val ASSUMED_MAP_HEIGHT = 700.0

/**
 * The station map (StationMapView on iOS): stations around you, mode filter, place search.
 * Tap a station for its departures. Live vehicles, line shapes and sharing follow later.
 */
@Composable
fun StationMapScreen(client: TransitousClient, start: LatLon?, onBack: () -> Unit, onRoute: ((String, LatLon, Boolean) -> Unit)? = null,
                     onPlanFromVehicle: ((ride: Leg, lineName: String) -> Unit)? = null,
                     onOpenStation: (id: String, name: String, exact: Boolean) -> Unit) {
    val ink = LocalInk.current
    var region by remember { mutableStateOf<MapRegion?>(null) }
    /** Local lines running in the area last loaded: many of them make a "next to no data" notice wrong (iOS #76). */
    var localLines by remember { mutableStateOf(0) }
    val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    var raw by remember { mutableStateOf(emptyList<MapStop>()) }
    var hidden by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var filter by remember { mutableStateOf(ModeFilter()) }
    val initial = start ?: LatLon(48.2082, 16.3738)
    var camera by remember { mutableStateOf<MapCamera>(MapCamera.Around(initial, 1200.0)) }
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf(emptyList<GeocodeMatch>()) }
    var focus by remember { mutableStateOf<GeocodeMatch?>(null) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("publit", android.content.Context.MODE_PRIVATE) }
    var showStations by remember { mutableStateOf(prefs.getBoolean("mapStations", true)) }
    var showLines by remember { mutableStateOf(prefs.getBoolean("mapLines", true)) }
    var showVehicles by remember { mutableStateOf(prefs.getBoolean("mapVehicles", true)) }
    /** Lines and vehicles also when zoomed out past the detail view (Settings → Map on iOS). */
    var overviewLines by remember { mutableStateOf(prefs.getBoolean("mapOverviewLines", true)) }
    var overviewVehicles by remember { mutableStateOf(prefs.getBoolean("mapOverviewVehiclesOn", false)) }
    var showGaps by remember { mutableStateOf(prefs.getBoolean("mapGaps", true)) }
    /** On by default: zoomed out to a country or Europe, every railway line (OpenRailwayMap). */
    var showRailNetwork by remember { mutableStateOf(prefs.getBoolean("mapRailNetwork", true)) }
    var showSharing by remember { mutableStateOf(prefs.getBoolean("mapSharing", false)) }
    var base by remember { mutableStateOf(prefs.getString("mapBase", "muted") ?: "muted") }
    var category by remember { mutableStateOf<io.github.elija7580.publit.data.PlaceCategory?>(null) }
    var categoryHits by remember { mutableStateOf(emptyList<io.github.elija7580.publit.data.CategoryPlace>()) }
    var categoryRegion by remember { mutableStateOf<MapRegion?>(null) }
    var categoryLoading by remember { mutableStateOf(false) }
    var categoryFailed by remember { mutableStateOf(false) }
    var categoryRequest by remember { mutableStateOf(0) }
    LaunchedEffect(category, categoryRequest) {
        val c = category ?: return@LaunchedEffect
        val r = region ?: return@LaunchedEffect
        categoryLoading = true; categoryFailed = false
        runCatching { io.github.elija7580.publit.data.OSMPlaces.places(r.center, r.latSpan, r.lonSpan, c) }
            .onSuccess { categoryHits = it; categoryRegion = r }.onFailure { categoryFailed = true }
        categoryLoading = false
    }
    var layers by remember { mutableStateOf(false) }
    var tracks by remember { mutableStateOf(emptyList<io.github.elija7580.publit.data.VehicleTrack>()) }
    var shapes by remember { mutableStateOf(emptyList<io.github.elija7580.publit.data.LineShape>()) }
    var hubs by remember { mutableStateOf(emptyList<io.github.elija7580.publit.data.MapHub>()) }
    var liveHidden by remember { mutableStateOf(false) }
    var rentals by remember { mutableStateOf(io.github.elija7580.publit.data.RentalsResponse()) }
    var tick by remember { mutableStateOf(java.time.Instant.now()) }
    var selected by remember { mutableStateOf<String?>(null) }
    // The ride of the vehicle picked on the map, for "Plan from this vehicle" (VehicleTripView on iOS, Publit#192;
    // idea: BudapestGO, BKK). Loaded once per picked vehicle; without it the card stays as it is.
    var vehicleRide by remember { mutableStateOf<Pair<String, Leg>?>(null) }
    LaunchedEffect(selected) {
        val id = selected?.takeIf { it.startsWith("v|") }?.removePrefix("v|")
        if (id == null || onPlanFromVehicle == null) { vehicleRide = null; return@LaunchedEffect }
        if (vehicleRide?.first == id) return@LaunchedEffect
        vehicleRide = null
        try {
            // Live times from every source the departure board uses, not only the trip's ends (wish #58).
            val trip = client.trip(id).let { t -> t.copy(legs = t.legs.map { l -> if (l.isTransit) io.github.elija7580.publit.data.TripLive.merge(l, null) else l }) }
            OnBoardPlan.vehicleRide(trip, java.time.Instant.now())?.let { vehicleRide = id to it }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { /* the card stays without the entry */ }
    }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    // Vehicles move twice a second (every 2 s in battery saver) and are fetched again every 30 s, only while the map is in front.
    LaunchedEffect(region, showLines, showVehicles, filter, overviewLines, overviewVehicles) {
        val r = region ?: return@LaunchedEffect
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            while (true) {
                // Zoomed out: trains only, as dots on thin lines; wider than a region only long-distance trains,
                // wider than a large country nothing live (the rail network stays).
                val overview = r.latSpan > MAX_LIVE_SPAN
                val wide = r.latSpan > REGIONAL_SPAN
                // Over a city vehicles follow the normal "Vehicles" switch (Dec 2026); only wider "Vehicles when zoomed out".
                val wanted = (showLines && (!overview || overviewLines)) || (showVehicles && (r.latSpan <= CITY_SPAN || overviewVehicles))
                val tier = if (!overview) io.github.elija7580.publit.data.LiveMap.Tier.DETAIL
                    else if (r.latSpan <= CITY_SPAN) io.github.elija7580.publit.data.LiveMap.Tier.CITY else io.github.elija7580.publit.data.LiveMap.Tier.OVERVIEW
                val city = tier == io.github.elija7580.publit.data.LiveMap.Tier.CITY
                if (r.latSpan > MAX_OVERVIEW_SPAN || !wanted) { liveHidden = r.latSpan > MAX_OVERVIEW_SPAN; tracks = emptyList(); shapes = emptyList(); hubs = emptyList(); localLines = 0 }
                else {
                    liveHidden = false
                    val dl = r.latSpan * 0.75; val dn = r.lonSpan * 0.75
                    val z = log2(360 / max(r.lonSpan, 0.0001)).roundToInt()
                    // Below zoom 14 the server leaves buses, trams and ferries out: in the detail view ask as if zoomed in.
                    // The city view asks at zoom 10 or more: every mode, so trams and metros are drawn too.
                    val zoom = if (!overview) max(14, z) else if (city) max(10, z) else if (wide) min(6, z) else min(8, z)
                    val now = java.time.Instant.now()
                    runCatching { client.mapTrips(LatLon(r.center.lat - dl, r.center.lon - dn), LatLon(r.center.lat + dl, r.center.lon + dn), zoom, now.minusSeconds(io.github.elija7580.publit.data.LiveMap.LOOK_BACK_SECONDS), now.plusSeconds(io.github.elija7580.publit.data.LiveMap.windowSeconds(tier, wide))) }
                        .onSuccess { segs ->
                            // Delays the departure board found with extra live sources (VRR …) move these vehicles too (wish #58).
                            val known = io.github.elija7580.publit.data.LiveTripMemory.shared.delays()
                            val (snap, found) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                                io.github.elija7580.publit.data.LiveMap.build(segs, filter, if (zoom >= 14) 5 else 4,
                                    io.github.elija7580.publit.data.LiveMap.tolerance(r.latSpan * 111_000), tier = tier, buses = r.latSpan <= CITY_BUS_SPAN,
                                    known = known) to
                                    (if (overview && r.latSpan <= OVERVIEW_HUB_SPAN) io.github.elija7580.publit.data.LiveMap.hubs(segs, filter, r.latSpan * 111_000, tier) else emptyList())
                            }
                            tracks = snap.tracks; shapes = snap.shapes; hubs = found
                            localLines = if (overview) 0 else io.github.elija7580.publit.data.CoverageGuide.localLines(segs)
                            val notice = io.github.elija7580.publit.data.CoverageGuide.notice(r.center)
                            if (!overview && notice != null && io.github.elija7580.publit.data.CoverageGuide.isContradicted(notice, localLines))
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { io.github.elija7580.publit.data.CoverageAtlas.recheck(appContext) }
                        }
                }
                // Zoomed out a dot moves a pixel in minutes: fetch less often, it saves battery and data.
                delay(if (wide) 120_000 else if (overview) 60_000 else 30_000)
            }
        }
    }
    // Before, the dots jumped every 2 s (with the whole map redrawn), "like pigeons" (Munich, Nov. 2026). Now only the
    // vehicles' own layer is updated, often enough that they glide.
    LaunchedEffect(Unit) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            while (true) {
                tick = java.time.Instant.now()
                val saver = appContext.getSystemService(android.os.PowerManager::class.java)?.isPowerSaveMode == true
                delay(io.github.elija7580.publit.data.LiveMap.frameMillis(saver))
            }
        }
    }
    LaunchedEffect(region, showSharing) {
        val r = region ?: return@LaunchedEffect
        if (!showSharing || r.latSpan > 0.03) { rentals = io.github.elija7580.publit.data.RentalsResponse(); return@LaunchedEffect }
        delay(300)
        val dl = r.latSpan * 0.75; val dn = r.lonSpan * 0.75
        runCatching { client.rentals(LatLon(r.center.lat - dl, r.center.lon - dn), LatLon(r.center.lat + dl, r.center.lon + dn)) }.onSuccess { rentals = it }
    }

    LaunchedEffect(region) {
        val r = region ?: return@LaunchedEffect
        delay(250)
        if (r.latSpan > MAX_STATION_SPAN) { hidden = true; raw = emptyList(); return@LaunchedEffect }
        hidden = false
        val zoom = max(14, min(16, log2(360 / max(r.lonSpan, 0.0001)).roundToInt()))
        val dl = r.latSpan * 0.8; val dn = r.lonSpan * 0.8
        try {
            raw = client.mapStops(LatLon(r.center.lat - dl, r.center.lon - dn), LatLon(r.center.lat + dl, r.center.lon + dn), zoom)
            error = null
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            error = L10n.t("Stations could not be loaded.")
        }
    }
    LaunchedEffect(query) {
        val text = query.trim()
        if (text.length < 2) { results = emptyList(); return@LaunchedEffect }
        delay(300)
        results = runCatching { client.geocode(text, region?.center ?: start, L10n.locale.language.ifEmpty { "en" }) }.getOrDefault(emptyList())
    }

    val separate = (region?.latSpan ?: 1.0) <= MapStation.POLE_SPAN
    val stations = remember(raw, separate, filter) {
        MapStation.group(raw, separate).filter { s -> !filter.isActive || s.modes.any { filter.allows(it) } }
    }
    val vehicles = remember(tracks, tick, showVehicles, region, filter, overviewVehicles) {
        val r = region
        if (!showVehicles || r == null || ((r.latSpan > CITY_SPAN) && !overviewVehicles)) emptyList() else io.github.elija7580.publit.data.LiveMap.vehicles(tracks, tick,
            LatLon(r.center.lat - r.latSpan, r.center.lon - r.lonSpan), LatLon(r.center.lat + r.latSpan, r.center.lon + r.lonSpan), filter)
            // Close in, a name that would touch another becomes a small dot (Apple Maps thins out its labels too).
            .let { list -> if (r.latSpan > MAX_LIVE_SPAN) list else io.github.elija7580.publit.data.LiveMap.declutter(list, r.latSpan * 111_000 / ASSUMED_MAP_HEIGHT) }
    }
    val overview = (region?.latSpan ?: 0.0) > MAX_LIVE_SPAN
    val mapTier = when {
        !overview -> io.github.elija7580.publit.data.LiveMap.Tier.DETAIL
        (region?.latSpan ?: 0.0) <= CITY_SPAN -> io.github.elija7580.publit.data.LiveMap.Tier.CITY
        else -> io.github.elija7580.publit.data.LiveMap.Tier.OVERVIEW
    }
    // Zoomed out (or crowded close in) a small dot in the line's colour on a thin rim in the map's colour: 8 dp over a
    // city, 6 over a region (before 8–13 dp on a white ring, which crowded the lines).
    val vehicleDots = remember(vehicles, mapTier, ink.dark) {
        val rim = if (ink.dark) Color(0xFF141414) else Color.White
        vehicles.map { v ->
            val fill = hexColor(io.github.elija7580.publit.data.LiveMap.strokeHex(v.colorHex, ink.dark))
            if (mapTier != io.github.elija7580.publit.data.LiveMap.Tier.DETAIL || v.compact)
                MapContent.Dot(v.coordinate, fill, rim, io.github.elija7580.publit.data.LiveMap.dotSize(mapTier), 1f, id = "v|" + v.id)
            else MapContent.Dot(v.coordinate, hexColor(v.colorHex), Color.White, 13f, 2f, id = "v|" + v.id, label = v.name)
        }
    }
    val railNetworkShown = showRailNetwork && RailTiles.shows(region?.latSpan ?: 0.0)
    // Data gaps only up to a country's size: further out they drown out the rail network and the trains.
    val gapsShown = showGaps && (region?.latSpan ?: 0.0) <= REGIONAL_SPAN
    // The city view's stations (MapHub): above the stations' own pins only, closer in those show the stations.
    val hubsShown = showStations && showLines && overviewLines && (region?.latSpan ?: 0.0) in MAX_STATION_SPAN..OVERVIEW_HUB_SPAN
    val content = remember(stations, focus, ink.dark, shapes, showLines, rentals, showStations, categoryHits, region?.center, gapsShown, filter, mapTier, overviewLines, hubs, hubsShown) {
        val categoryDots = categoryHits.mapIndexed { i, c -> MapContent.Dot(c.at, hexColor(c.category.colorHex), Color.White, 14f, 2f, id = "c|$i", label = c.name) }
        // Like Apple Maps' transit view (LiveMap.lineWidth): thin lines zoomed out, the grey web a little transparent,
        // rail blue and grey in their night shades on a dark map.
        val lines = if (showLines && (!overview || overviewLines)) io.github.elija7580.publit.data.LiveMap.shapes(shapes, filter).map {
            MapContent.Line(it.points, hexColor(io.github.elija7580.publit.data.LiveMap.strokeHex(it.colorHex, ink.dark))
                .copy(alpha = io.github.elija7580.publit.data.LiveMap.lineAlpha(it.colorHex, mapTier, it.mode)),
                io.github.elija7580.publit.data.LiveMap.lineWidth(it.mode, mapTier))
        } else emptyList()
        // Small equal dots on the lines, blue where trains stop, light where only the metro does; the big stations named
        // in bold beside the dot, the main one bigger.
        val rim = if (ink.dark) Color(0xFF1A1A1A) else Color.White
        val hubDots = if (hubsShown) hubs.map { h ->
            val fill = if (h.rail) hexColor(io.github.elija7580.publit.data.LiveMap.strokeHex(io.github.elija7580.publit.data.LiveMap.RAIL_BLUE_HEX, ink.dark))
                else if (ink.dark) Color(0xFFE0E0E0) else Color.White
            MapContent.Dot(h.coordinate, fill, if (h.rail || ink.dark) rim else Color(0xFF737373), if (h.labeled) 7f else 6f, 1f, id = "h|" + h.id,
                label = if (h.labeled) h.name else null, labelSize = if (h.primary) 16f else 13f, labelBold = h.labeled)
        } else emptyList()
        val rentalDots = rentals.stations.map { MapContent.Dot(LatLon(it.lat, it.lon), Color(0xFF1B7A33), Color.White, 9f, 1.5f, id = "rs|" + it.id) } +
            rentals.vehicles.filter { it.isAvailable }.map { MapContent.Dot(LatLon(it.lat, it.lon), Color(0xFF00727A), Color.White, 7f, 1f, id = "rv|" + it.id) }
        val dots = (if (showStations) stations else emptyList()).map { s ->
            // On a dark map the dark mode colours are lifted until they stand off the map (Publit#335).
            val c = hexColor(io.github.elija7580.publit.data.LiveMap.symbolHex(s.mainMode, ink.dark))
            MapContent.Dot(s.coordinate, if (s.isMajor) c else Color.White, if (s.isMajor) Color.White else c,
                if (s.isMajor) 14f else 10f, 2f, id = "s|" + s.id, label = if (s.isMajor || separate) MapStation.shortName(s.name) else null)
        } + hubDots + rentalDots + categoryDots + listOfNotNull(focus?.let { MapContent.Dot(LatLon(it.lat, it.lon), ink.ink, Color.White, 18f, 3f, label = it.name) })
        val gaps = region?.takeIf { gapsShown }?.let { r -> io.github.elija7580.publit.data.CoverageAtlas.areas(r.center.lat - r.latSpan, r.center.lat + r.latSpan, r.center.lon - r.lonSpan, r.center.lon + r.lonSpan) }.orEmpty()
            .map { MapContent.Area(it.outline, it.level == io.github.elija7580.publit.data.CoverageLevel.NONE,
                when (it.level) { io.github.elija7580.publit.data.CoverageLevel.NONE -> 2; io.github.elija7580.publit.data.CoverageLevel.SPARSE -> 1; else -> 0 },
                it.summary, it.labelPoint) }
        MapContent(lines = lines, dots = dots, areas = gaps)
    }

    Box(Modifier.fillMaxSize()) {
        // The compass above the layers and location buttons, never under the search bar or a rounded corner (Publit#335).
        PublitMap(content, camera, Modifier.fillMaxSize(), moving = vehicleDots, railNetwork = railNetworkShown, compassBottom = 148.dp, onRegion = { region = it }, base = base, onLongPress = { p -> focus = GeocodeMatch(name = L10n.t("Dropped pin"), lat = p.lat, lon = p.lon) }, onTap = { id ->
            when {
                id == null -> selected = null
                id.startsWith("s|") -> stations.firstOrNull { it.id == id.removePrefix("s|") }?.let { s -> onOpenStation(s.id, s.name, s.isPole) }
                // A station on the city view: zoom in to it, where its pin and departures are.
                id.startsWith("h|") -> hubs.firstOrNull { it.id == id.removePrefix("h|") }?.let { h -> camera = MapCamera.Around(h.coordinate, 1250.0 + (System.nanoTime() % 7)) }
                else -> selected = id
            }
        })
        Column(Modifier.statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(shape = RoundedCornerShape(14.dp), color = ink.surface, shadowElevation = 3.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { if (searching) { searching = false; query = "" } else onBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, L10n.t("Back"))
                    }
                    TextField(query, { query = it; searching = true }, Modifier.weight(1f), singleLine = true,
                        placeholder = { Text(L10n.t("Search places, sights and stops"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = { Icon(Icons.Filled.Search, null) },
                        colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
                }
            }
            val typed = io.github.elija7580.publit.data.PlaceCategory.matching(query)
            if (searching && (query.isBlank() || typed != null)) {
                Surface(shape = RoundedCornerShape(14.dp), color = ink.surface, shadowElevation = 3.dp) {
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(if (typed != null) listOf(typed) else io.github.elija7580.publit.data.PlaceCategory.entries.toList()) { c ->
                            Row(Modifier.fillMaxWidth().clickable { searching = false; query = ""; selected = null; category = c; categoryRequest++ }
                                .padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(14.dp).background(hexColor(c.colorHex), CircleShape)); Spacer(Modifier.width(12.dp)); Text(c.title)
                            }
                        }
                    }
                }
            }
            if (searching && results.isNotEmpty()) {
                Surface(shape = RoundedCornerShape(14.dp), color = ink.surface, shadowElevation = 3.dp) {
                    LazyColumn {
                        items(results, key = { it.id + it.name }) { m ->
                            Row(Modifier.fillMaxWidth().clickable {
                                searching = false; query = ""
                                if (m.isStop) { onOpenStation(m.id, m.name, false) } else {
                                    focus = m
                                    camera = MapCamera.Around(LatLon(m.lat, m.lon), if (m.type == "ADDRESS") 450.0 else 900.0)
                                }
                            }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(if (m.isStop) modeIcon("BUS") else Icons.Filled.Place, null, tint = ink.muted, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text(m.name, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (m.subtitle.isNotEmpty()) Text(m.subtitle, fontSize = 13.sp, color = ink.muted, maxLines = 1)
                                }
                            }
                            HorizontalDivider(color = ink.hairline)
                        }
                    }
                }
            } else {
                ModeChips(ModeGroup.entries.filter { it != ModeGroup.OTHER }, filter.included, filter.isActive) { filter = filter.toggleOnly(it) }
                io.github.elija7580.publit.data.CoverageGuide.notice(region?.center)?.takeIf { n -> !io.github.elija7580.publit.data.CoverageGuide.isContradicted(n, localLines) }?.let { n -> Box(Modifier.align(Alignment.CenterHorizontally)) { CoverageMapNote(n) } }
                category?.let { c ->
                    val moved = categoryRegion?.let { a -> region?.let { b -> a.center.distanceTo(b.center) > 300 || kotlin.math.abs(a.latSpan - b.latSpan) > a.latSpan * 0.3 } } == true
                    Row(Modifier.align(Alignment.CenterHorizontally), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Surface(shape = RoundedCornerShape(50), color = ink.surface, shadowElevation = 2.dp) {
                            Row(Modifier.padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(12.dp).background(hexColor(c.colorHex), CircleShape)); Spacer(Modifier.width(6.dp))
                                Text(c.title, fontWeight = FontWeight.SemiBold, fontSize = 13.sp); Spacer(Modifier.width(6.dp))
                                Text(if (categoryLoading) "…" else if (categoryFailed) "!" else "${categoryHits.size}", color = ink.muted, fontSize = 13.sp)
                                IconButton(onClick = { category = null; categoryHits = emptyList(); selected = null }, modifier = Modifier.size(32.dp)) {
                                    Icon(androidx.compose.material.icons.Icons.Filled.Close, L10n.t("Close"), Modifier.size(16.dp))
                                }
                            }
                        }
                        if (moved || categoryFailed) Surface(onClick = { categoryRequest++ }, shape = RoundedCornerShape(50), color = ink.surface, shadowElevation = 2.dp) {
                            Text(L10n.t(if (categoryFailed) "Try again" else "Search this area"), fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                        }
                    }
                }
                val hint = error ?: if (hidden && showStations) L10n.t("Zoom in to see stations") else if (liveHidden && (showLines || showVehicles)) L10n.t(if (railNetworkShown) "Zoom in to see trains live" else "Zoom in to see lines and vehicles") else null
                hint?.let {
                    Surface(shape = RoundedCornerShape(50), color = ink.surface, shadowElevation = 2.dp, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Text(it, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                    }
                }
            }
        }
        if (selected == null) focus?.let { f ->
            val at = LatLon(f.lat, f.lon)
            Surface(Modifier.align(Alignment.BottomCenter).padding(12.dp).padding(bottom = 64.dp).fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = ink.surface, shadowElevation = 4.dp) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(f.name, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
                        IconButton(onClick = { focus = null }) { Icon(Icons.Filled.Close, L10n.t("Close")) }
                    }
                    start?.distanceTo(at)?.let { d -> Text(Fmt.distance(d) + " · " + L10n.f("%@ walk", Fmt.duration((d * 1.3 / 1.3).toInt().coerceAtLeast(60))), color = ink.muted) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        androidx.compose.material3.TextButton({ onRoute?.invoke(f.name, at, true) }) { Text(L10n.t("Route here"), color = ink.ink) }
                        androidx.compose.material3.TextButton({ onRoute?.invoke(f.name, at, false) }) { Text(L10n.t("Route from here"), color = ink.ink) }
                    }
                }
            }
        }
        selected?.let { sel ->
            Surface(Modifier.align(Alignment.BottomCenter).padding(12.dp).padding(bottom = 64.dp).fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = ink.surface, shadowElevation = 4.dp) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    when {
                        sel.startsWith("v|") -> vehicles.firstOrNull { it.id == sel.removePrefix("v|") }?.let { v ->
                            Text(v.name, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            Text(L10n.f("Next: %@", v.nextStop), color = ink.muted)
                            Text(if (!v.realTime) L10n.t("Position estimated from the timetable.") else if (v.delayMinutes > 0) L10n.f("+%lld min", v.delayMinutes) else L10n.t("On time"),
                                color = if (v.delayMinutes > 0) ink.delay else ink.muted, fontSize = 13.sp)
                            // You sit in this vehicle: plan on from it. Only while it has not arrived.
                            val ride = vehicleRide?.takeIf { it.first == v.id }?.second
                            if (ride != null) androidx.compose.material3.TextButton({ onPlanFromVehicle?.invoke(ride, v.name) }) {
                                Text(L10n.t("Plan from this vehicle"), color = ink.ink)
                            }
                            Unit
                        } ?: Text(L10n.t("Trip"), color = ink.muted)
                        sel.startsWith("c|") -> categoryHits.getOrNull(sel.removePrefix("c|").toIntOrNull() ?: -1)?.let { c ->
                            Text(c.name, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            Text(listOfNotNull(c.category.title, c.street).joinToString(" · "), color = ink.muted)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                androidx.compose.material3.TextButton({ onRoute?.invoke(c.name, c.at, true) }) { Text(L10n.t("Route here"), color = ink.ink) }
                                androidx.compose.material3.TextButton({ onRoute?.invoke(c.name, c.at, false) }) { Text(L10n.t("Route from here"), color = ink.ink) }
                            }
                        }
                        sel.startsWith("rs|") -> rentals.stations.firstOrNull { it.id == sel.removePrefix("rs|") }?.let { st ->
                            Text(st.name, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            Text(rentals.groupName(st.providerGroupId), color = ink.muted)
                            st.numVehiclesAvailable?.let { n -> Text(L10n.t("Available now") + ": " + n, fontWeight = FontWeight.SemiBold, color = if (n > 0) ink.live else ink.muted) }
                            Text(L10n.t("Rent in the provider's app"), color = ink.muted, fontSize = 13.sp)
                            (st.rentalUriAndroid ?: st.rentalUriWeb)?.let { u -> androidx.compose.material3.TextButton({ runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(u)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }) { Text(L10n.t("Open in the provider's app"), color = ink.ink) } }
                        }
                        sel.startsWith("rv|") -> rentals.vehicles.firstOrNull { it.id == sel.removePrefix("rv|") }?.let { v ->
                            Text(rentals.groupName(v.providerGroupId), fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            (v.rentalUriAndroid ?: v.rentalUriWeb)?.let { u -> androidx.compose.material3.TextButton({ runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(u)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }) { Text(L10n.t("Open in the provider's app"), color = ink.ink) } }
                        }
                    }
                }
            }
        }
        // OpenRailwayMap's attribution, visible while its rail network is on the map (CC BY-SA, their terms of use).
        if (railNetworkShown) Text(L10n.t(RailTiles.ATTRIBUTION), fontSize = 10.sp, color = Color(0xFF262626), maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(start = 6.dp, bottom = 4.dp, end = 120.dp)
                .background(Color.White.copy(alpha = 0.85f), RoundedCornerShape(50)).padding(horizontal = 6.dp, vertical = 2.dp))
        Surface(shape = CircleShape, color = ink.surface, shadowElevation = 3.dp,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 88.dp)) {
            IconButton(onClick = { layers = !layers }) { Icon(androidx.compose.material.icons.Icons.Filled.Layers, L10n.t("Map layers")) }
        }
        if (layers) Surface(Modifier.align(Alignment.BottomEnd).padding(end = 64.dp, bottom = 28.dp).width(260.dp), shape = RoundedCornerShape(14.dp), color = ink.surface, shadowElevation = 4.dp) {
            Column(Modifier.padding(vertical = 8.dp)) {
                fun set(key: String, v: Boolean) = prefs.edit().putBoolean(key, v).apply()
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("muted" to "Transit", "standard" to "Standard", "satellite" to "Satellite").forEach { (k, t) ->
                        androidx.compose.material3.FilterChip(base == k, { base = k; prefs.edit().putString("mapBase", k).apply() }, { Text(L10n.t(t), fontSize = 12.sp) })
                    }
                }
                SwitchRow(L10n.t("Stations"), showStations) { showStations = it; set("mapStations", it) }
                SwitchRow(L10n.t("Lines"), showLines) { showLines = it; set("mapLines", it) }
                SwitchRow(L10n.t("Vehicles"), showVehicles) { showVehicles = it; set("mapVehicles", it) }
                SwitchRow(L10n.t("Lines when zoomed out"), overviewLines) { overviewLines = it; set("mapOverviewLines", it) }
                SwitchRow(L10n.t("Vehicles when zoomed out"), overviewVehicles) { overviewVehicles = it; set("mapOverviewVehiclesOn", it) }
                SwitchRow(L10n.t("Bikes and scooters"), showSharing) { showSharing = it; set("mapSharing", it) }
                SwitchRow(L10n.t("Data gaps"), showGaps) { showGaps = it; set("mapGaps", it) }
                SwitchRow(L10n.t("Rail network"), showRailNetwork) { showRailNetwork = it; set("mapRailNetwork", it) }
            }
        }
        // Back to the departures around you (iOS #17): one key at the bottom while nothing is open on the map.
        if (selected == null && focus == null && !layers) Surface(shape = RoundedCornerShape(50), color = ink.surface, shadowElevation = 3.dp,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 30.dp)) {
            Row(Modifier.clickable(onClick = onBack).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Filled.List, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(L10n.t("Departures nearby"), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            }
        }
        if (start != null) Surface(shape = CircleShape, color = ink.surface, shadowElevation = 3.dp,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 28.dp)) {
            IconButton(onClick = { focus = null; camera = MapCamera.Around(start, 1200.0 + (System.nanoTime() % 7)) }) {
                Icon(Icons.Filled.MyLocation, L10n.t("My location"))
            }
        }
    }
}
