package io.github.elija7580.publit.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.elija7580.publit.core.LatLon
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.expressions.Expression.toColor
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory as P
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import kotlin.math.cos
import kotlin.math.max

/** What a map shows (GoogleMapContent on iOS): lines, then round dots, drawn in this order. */
data class MapContent(val lines: List<Line> = emptyList(), val dots: List<Dot> = emptyList(), val areas: List<Area> = emptyList()) {
    /**
     * A filled outline (rings by the even-odd rule): areas with missing timetable data. [level] 0 partial, 1 sparse,
     * 2 none (the veil deepens); [label] at [labelAt] says what is missing there.
     */
    data class Area(val rings: List<List<LatLon>>, val strong: Boolean, val level: Int = if (strong) 2 else 0,
                    val label: String? = null, val labelAt: LatLon? = null)
    /** [dash]: drawn dashed (a stretch that does not run, see DisruptionMarks). */
    data class Line(val points: List<LatLon>, val color: Color, val width: Float, val dash: Boolean = false)
    /**
     * A round dot: stop, vehicle, start, destination. [labelSize]/[labelBold]: a station of the zoomed-out map, its name
     * bold beside the dot, as on Apple Maps' transit view (the main station bigger).
     */
    data class Dot(val at: LatLon, val fill: Color, val border: Color, val size: Float, val borderWidth: Float,
                   val id: String? = null, val label: String? = null, val labelSize: Float = 11f, val labelBold: Boolean = false)
}

/** The visible area: centre, size in degrees latitude/longitude. */
data class MapRegion(val center: LatLon, val latSpan: Double, val lonSpan: Double)

/** Where a map looks (GoogleCamera on iOS). */
sealed class MapCamera {
    data class Fit(val points: List<LatLon>) : MapCamera()
    data class Around(val center: LatLon, val meters: Double) : MapCamera()
    /** Following you, the map turned so that ahead is up ("Turn the map with you"). */
    data class Follow(val center: LatLon, val bearing: Double) : MapCamera()
}

/**
 * Publit's route and trip maps on OpenStreetMap (MapLibre, OpenFreeMap tiles). The "Transit" look
 * (pale streets) is the default, as MapBase.muted on iOS. Runs only while the screen is resumed.
 */
@Composable
fun PublitMap(content: MapContent, camera: MapCamera, modifier: Modifier = Modifier, description: String? = null,
              onTap: ((String?) -> Unit)? = null, onRegion: ((MapRegion) -> Unit)? = null, base: String = "muted", onLongPress: ((LatLon) -> Unit)? = null,
              onTapAt: ((LatLon) -> Unit)? = null, onUserMove: (() -> Unit)? = null,
              moving: List<MapContent.Dot> = emptyList(), railNetwork: Boolean = false,
              bottomInset: androidx.compose.ui.unit.Dp = androidx.compose.ui.unit.Dp(0f),
              compassBottom: androidx.compose.ui.unit.Dp? = null) {
    val context = LocalContext.current
    val dark = LocalInk.current.dark
    val holder = remember { MapHolder(context) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, e -> holder.lifecycle(e) }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); holder.destroy() }
    }
    AndroidView({ holder.view }, modifier.then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)) {
        holder.inset((bottomInset.value * holder.density).toInt())
        holder.compass(compassBottom?.let { (it.value * holder.density).toInt() })
        holder.onTap = onTap; holder.onTapAt = onTapAt; holder.onUserMove = onUserMove; holder.onLongPress = onLongPress; holder.onRegion = onRegion; holder.base = base
        holder.update(content, camera, dark, moving)
        holder.showRailNetwork(railNetwork)
    }
}

/**
 * OpenRailwayMap's rail network (standard style, CC BY-SA) over the base map when zoomed out to a country or
 * Europe (RailTiles on iOS): only zoom 3–10, the few tiles on screen, MapLibre's cache and its back-off on 429.
 */
object RailTiles {
    const val URL = "https://tiles.openrailwaymap.org/standard/{z}/{x}/{y}.png"
    const val MIN_ZOOM = 3f
    const val MAX_ZOOM = 10f
    /** Drawn while the map shows at least this much (degrees latitude, about 45 km). */
    const val MIN_SPAN = 0.4
    const val ATTRIBUTION = "Rail network © OpenRailwayMap (CC BY-SA), © OpenStreetMap contributors"
    fun shows(span: Double) = !span.isNaN() && span >= MIN_SPAN
}

/** Cloud-free Sentinel-2 imagery (EOX, CC BY 4.0), glyphs from OpenFreeMap for the labels. */
private val SATELLITE = """{"version":8,"glyphs":"https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf",
 "sources":{"eox":{"type":"raster","tileSize":256,"maxzoom":17,
   "tiles":["https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless-2020_3857/default/g/{z}/{y}/{x}.jpg"],
   "attribution":"Sentinel-2 cloudless – https://s2maps.eu by EOX IT Services GmbH (Contains modified Copernicus Sentinel data 2020)"}},
 "layers":[{"id":"background","type":"background","paint":{"background-color":"#0b1a24"}},{"id":"eox","type":"raster","source":"eox"}]}""".trimIndent()

private class MapHolder(ctx: Context) {
    val view: MapView
    private var map: MapLibreMap? = null
    private var style: Style? = null
    private var styleUrl = ""
    private var content = MapContent()
    /** Vehicles, in a source of their own: they move several times a second without redrawing the rest. */
    private var moving: List<MapContent.Dot> = emptyList()
    private var camera: MapCamera? = null
    private var shownCamera: MapCamera? = null
    private var dark = false
    private var destroyed = false
    /** A finger moves the map: the vehicles wait (they were redrawn twice a second mid-pan, which stuttered). */
    private var gesture = false
    val density = ctx.resources.displayMetrics.density
    /**
     * Pixels at the bottom covered by a sheet: the camera frames the part above it. A map under a draggable
     * sheet stays full size and gets this inset instead of being resized on every frame of the drag
     * (a resized TextureView rebuilds its surface each time: the drag stuttered, feedback 2026-11-30).
     */
    var bottomInset = 0
        private set

    fun inset(px: Int) {
        if (px == bottomInset) return
        bottomInset = px
        map?.let { m -> runCatching { attribution(m) } }
    }

    /** The licence key stays above the sheet. */
    private fun attribution(m: MapLibreMap) {
        val edge = (8 * density).toInt()
        m.uiSettings.setAttributionMargins(edge, 0, 0, edge + bottomInset)
    }
    /**
     * The compass (Publit#335: it sat in the top corner, under the search bar and the status bar, cut off by rounded
     * screen corners). With [compassBottom] (px) it sits at the bottom end above the map's own buttons; without, in the
     * top end corner but inside the status bar and display cutout, with a margin.
     */
    private var compassBottom: Int? = null
    private var compassSet = false
    /** Gravity and margins last set: a layout pass that changes nothing does not touch the compass again. */
    private var compassPlacement: List<Int>? = null

    fun compass(bottomPx: Int?) {
        if (compassSet && bottomPx == compassBottom) return
        compassBottom = bottomPx
        map?.let { m -> runCatching { placeCompass(m) } }
    }

    private fun placeCompass(m: MapLibreMap) {
        compassSet = true
        val edge = (12 * density).toInt()
        val bottom = compassBottom
        if (bottom != null) {
            setCompass(m, android.view.Gravity.BOTTOM or android.view.Gravity.END, 0, edge + (6 * density).toInt(), bottom)
            return
        }
        val insets = androidx.core.view.ViewCompat.getRootWindowInsets(view)?.getInsets(
            androidx.core.view.WindowInsetsCompat.Type.systemBars() or androidx.core.view.WindowInsetsCompat.Type.displayCutout())
        val at = IntArray(2).also { view.getLocationInWindow(it) }
        val rootWidth = view.rootView?.width ?: 0
        val top = max(0, (insets?.top ?: 0) - at[1])
        val right = if (rootWidth > 0) max(0, (insets?.right ?: 0) - (rootWidth - at[0] - view.width)) else 0
        setCompass(m, android.view.Gravity.TOP or android.view.Gravity.END, top + edge, right + edge, 0)
    }

    private fun setCompass(m: MapLibreMap, gravity: Int, top: Int, right: Int, bottom: Int) {
        val placement = listOf(gravity, top, right, bottom)
        if (placement == compassPlacement) return
        compassPlacement = placement
        m.uiSettings.setCompassGravity(gravity)
        m.uiSettings.setCompassMargins(0, top, right, bottom)
    }

    var onTap: ((String?) -> Unit)? = null
    var onLongPress: ((LatLon) -> Unit)? = null
    /** A tap anywhere, as a point (the pin of "Choose on map"); wins over onTap. */
    var onTapAt: ((LatLon) -> Unit)? = null
    /** The map was moved by hand (a gesture, not the app). */
    var onUserMove: (() -> Unit)? = null
    var onRegion: ((MapRegion) -> Unit)? = null
    private var railNetwork = false

    /** Shows or hides the rail network layer (added with the style, hidden until asked for). */
    fun showRailNetwork(on: Boolean) {
        if (on == railNetwork) return
        railNetwork = on
        style?.let { s -> runCatching { applyRail(s) } }
    }

    private fun applyRail(s: Style) {
        s.getLayer("pub-rail")?.setProperties(P.visibility(if (railNetwork) Property.VISIBLE else Property.NONE))
    }

    /** "muted" (pale Transit look), "standard" (OSM Liberty) or "satellite" (Sentinel-2 imagery), as MapBase on iOS. */
    var base = "muted"

    init {
        MapLibre.getInstance(ctx)
        // OpenGL ES build of MapLibre (android-sdk-opengl), not Vulkan (Publit#187): taking a map away blocks the
        // main thread until the render thread has torn its renderer down, and with Vulkan that teardown hung
        // (TextureView and SurfaceView alike). TextureView keeps the map inside Compose's drawing.
        view = MapView(ctx, MapLibreMapOptions.createFromAttributes(ctx).textureMode(true))
        view.onCreate(null)
        view.getMapAsync { m ->
            if (destroyed) return@getMapAsync
            map = m
            runCatching {
                m.uiSettings.isLogoEnabled = false
                m.uiSettings.isAttributionEnabled = true
                if (bottomInset > 0) attribution(m)
                m.uiSettings.isTiltGesturesEnabled = false
                m.uiSettings.isCompassEnabled = true
                placeCompass(m)
                // Insets are known only once the map is laid out in its window.
                view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> if (!destroyed && compassBottom == null) runCatching { placeCompass(m) } }
                m.addOnCameraMoveStartedListener { reason ->
                    if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) { gesture = true; onUserMove?.invoke() }
                }
                m.addOnCameraIdleListener {
                    if (gesture) {
                        gesture = false
                        style?.let { s -> runCatching { drawMoving(s) } }
                    }
                    region(m)?.let { r -> onRegion?.invoke(r) }
                }
                m.addOnMapLongClickListener { p -> onLongPress?.let { it(LatLon(p.latitude, p.longitude)); true } ?: false }
                m.addOnMapClickListener { p ->
                    onTapAt?.let { it(LatLon(p.latitude, p.longitude)); return@addOnMapClickListener true }
                    val tap = onTap ?: return@addOnMapClickListener false
                    val pt = m.projection.toScreenLocation(p)
                    val r = 14 * density
                    val hit = runCatching {
                        m.queryRenderedFeatures(android.graphics.RectF(pt.x - r, pt.y - r, pt.x + r, pt.y + r), "pub-moving", "pub-dots")
                            .firstNotNullOfOrNull { f -> f.getStringProperty("id") }
                    }.getOrNull()
                    tap(hit); true
                }
            }
            refresh()
        }
    }

    fun lifecycle(e: Lifecycle.Event) {
        if (destroyed) return
        runCatching {
            when (e) {
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> view.onStop()
                else -> {}
            }
        }
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true
        runCatching { view.onPause(); view.onStop(); view.onDestroy() }
        map = null; style = null
    }

    fun update(content: MapContent, camera: MapCamera, dark: Boolean, moving: List<MapContent.Dot> = emptyList()) {
        val changed = content != this.content || dark != this.dark
        val moved = moving !== this.moving
        this.content = content; this.camera = camera; this.dark = dark; this.moving = moving
        if (changed || camera != shownCamera) refresh()
        else if (moved && !gesture) style?.let { s -> runCatching { drawMoving(s) } }
    }

    private fun refresh() {
        val m = map ?: return
        val url = when {
            base == "satellite" -> SATELLITE
            dark -> "https://tiles.openfreemap.org/styles/dark"
            base == "standard" -> "https://tiles.openfreemap.org/styles/liberty"
            else -> "https://tiles.openfreemap.org/styles/positron"
        }
        if (url != styleUrl) {
            styleUrl = url
            style = null
            m.setStyle(if (url == SATELLITE) Style.Builder().fromJson(SATELLITE) else Style.Builder().fromUri(url)) { s ->
                if (destroyed || styleUrl != url) return@setStyle
                runCatching { setup(s) }
                style = s
                refresh()
            }
            return
        }
        val s = style ?: return
        runCatching { draw(s) }
        val cam = camera
        if (cam != null && cam != shownCamera) {
            val animated = shownCamera != null
            shownCamera = cam
            move(m, cam, animated)
        }
    }

    private fun region(m: MapLibreMap): MapRegion? = runCatching {
        val b = m.projection.visibleRegion.latLngBounds
        val c = m.cameraPosition.target ?: b.center
        MapRegion(LatLon(c.latitude, c.longitude), b.latitudeSpan, b.longitudeSpan)
    }.getOrNull()

    private fun setup(s: Style) {
        val rail = org.maplibre.android.style.sources.TileSet("2.2.0", RailTiles.URL).apply {
            minZoom = RailTiles.MIN_ZOOM; maxZoom = RailTiles.MAX_ZOOM; attribution = RailTiles.ATTRIBUTION
        }
        // 512 px tiles drawn as 256: sharp on dense screens, lines as wide as on their own map.
        s.addSource(org.maplibre.android.style.sources.RasterSource("pub-rail", rail, 256))
        val railLayer = org.maplibre.android.style.layers.RasterLayer("pub-rail", "pub-rail").withProperties(
            // In grey and lighter: only the live trains and their lines on top carry colour.
            P.rasterOpacity(0.6f), P.rasterSaturation(-1f), P.visibility(if (railNetwork) Property.VISIBLE else Property.NONE))
        // Under the base map's place names, as on iOS (above the roads, below the labels).
        val firstLabel = s.layers.firstOrNull { it is org.maplibre.android.style.layers.SymbolLayer }?.id
        if (firstLabel != null) s.addLayerBelow(railLayer, firstLabel) else s.addLayer(railLayer)
        s.addSource(GeoJsonSource("pub-areas"))
        s.addLayer(org.maplibre.android.style.layers.FillLayer("pub-areas", "pub-areas").withProperties(
            P.fillColor(toColor(get("fill"))), P.fillOutlineColor(toColor(get("edge")))))
        s.addLayer(LineLayer("pub-area-edges", "pub-areas").withProperties(P.lineColor(toColor(get("edge"))), P.lineWidth(1.25f)))
        // What each gap is, in a quiet label inside it; left out where it would overlap other names.
        s.addSource(GeoJsonSource("pub-area-labels"))
        s.addLayer(org.maplibre.android.style.layers.SymbolLayer("pub-area-labels", "pub-area-labels").withProperties(
            P.textField(get("label")), P.textSize(11f), P.textFont(arrayOf("Noto Sans Bold")), P.textOptional(true),
            P.textColor(toColor(get("textColor"))), P.textHaloColor(toColor(get("halo"))), P.textHaloWidth(1.5f)))
        s.addSource(GeoJsonSource("pub-lines"))
        s.addSource(GeoJsonSource("pub-dots"))
        s.addLayer(LineLayer("pub-lines", "pub-lines").withProperties(
            P.lineColor(toColor(get("color"))), P.lineWidth(get("width")),
            P.lineCap(Property.LINE_CAP_ROUND), P.lineJoin(Property.LINE_JOIN_ROUND)).apply {
                setFilter(org.maplibre.android.style.expressions.Expression.eq(get("dash"), false))
            })
        // Closed stretches (Dec 2026): red dashes on top of the line, as on iOS (DisruptionMarks).
        s.addLayer(LineLayer("pub-dashes", "pub-lines").withProperties(
            P.lineColor(toColor(get("color"))), P.lineWidth(get("width")), P.lineDasharray(arrayOf(1.75f, 1.25f)),
            P.lineCap(Property.LINE_CAP_BUTT), P.lineJoin(Property.LINE_JOIN_ROUND)).apply {
                setFilter(org.maplibre.android.style.expressions.Expression.eq(get("dash"), true))
            })
        s.addLayer(CircleLayer("pub-dots", "pub-dots").withProperties(
            P.circleColor(toColor(get("fill"))), P.circleRadius(get("radius")),
            P.circleStrokeColor(toColor(get("border"))), P.circleStrokeWidth(get("stroke"))))
        s.addLayer(org.maplibre.android.style.layers.SymbolLayer("pub-labels", "pub-dots").withProperties(
            P.textField(get("label")), P.textSize(11f), P.textFont(arrayOf("Noto Sans Regular")),
            P.textAnchor(Property.TEXT_ANCHOR_TOP), P.textOffset(arrayOf(0f, 0.9f)), P.textOptional(true),
            P.textColor(toColor(get("textColor"))), P.textHaloColor(toColor(get("halo"))), P.textHaloWidth(1.5f)).apply {
                setFilter(org.maplibre.android.style.expressions.Expression.eq(get("bold"), false))
            })
        // Station names of the zoomed-out map: bold beside the dot, the main station bigger (Apple Maps' transit view).
        // MapLibre leaves out names that would overlap; the list comes biggest station first.
        s.addLayer(org.maplibre.android.style.layers.SymbolLayer("pub-hub-labels", "pub-dots").withProperties(
            P.textField(get("label")), P.textSize(get("labelSize")), P.textFont(arrayOf("Noto Sans Bold")),
            P.textAnchor(Property.TEXT_ANCHOR_LEFT), P.textOffset(arrayOf(0.6f, 0f)), P.textOptional(true),
            P.textColor(toColor(get("textColor"))), P.textHaloColor(toColor(get("halo"))), P.textHaloWidth(1.5f)).apply {
                setFilter(org.maplibre.android.style.expressions.Expression.eq(get("bold"), true))
            })
        s.addSource(GeoJsonSource("pub-moving"))
        s.addLayer(CircleLayer("pub-moving", "pub-moving").withProperties(
            P.circleColor(toColor(get("fill"))), P.circleRadius(get("radius")),
            P.circleStrokeColor(toColor(get("border"))), P.circleStrokeWidth(get("stroke"))))
        s.addLayer(org.maplibre.android.style.layers.SymbolLayer("pub-moving-labels", "pub-moving").withProperties(
            P.textField(get("label")), P.textSize(11f), P.textFont(arrayOf("Noto Sans Regular")),
            P.textAnchor(Property.TEXT_ANCHOR_TOP), P.textOffset(arrayOf(0f, 0.9f)), P.textOptional(true),
            P.textColor(toColor(get("textColor"))), P.textHaloColor(toColor(get("halo"))), P.textHaloWidth(1.5f)))
    }

    private fun rgba(c: Color): String {
        val argb = c.toArgb()
        return "rgba(${(argb shr 16) and 255},${(argb shr 8) and 255},${argb and 255},${((argb ushr 24) / 255.0)})"
    }

    private fun draw(s: Style) {
        val lines = content.lines.filter { it.points.size > 1 }.map { l ->
            Feature.fromGeometry(LineString.fromLngLats(l.points.map { Point.fromLngLat(it.lon, it.lat) })).apply {
                addStringProperty("color", rgba(l.color)); addNumberProperty("width", l.width); addBooleanProperty("dash", l.dash)
            }
        }
        val dots = content.dots.map(::feature)
        val areas = content.areas.map { a ->
            Feature.fromGeometry(org.maplibre.geojson.Polygon.fromLngLats(a.rings.map { r -> r.map { Point.fromLngLat(it.lon, it.lat) } + listOfNotNull(r.firstOrNull()?.let { Point.fromLngLat(it.lon, it.lat) }) })).apply {
                // Dec 2026 (feedback before 1.4): a light grey fill and edge drew whitish strokes on the dark map and read
                // like barriers. Now a quiet veil as maps grey out what they do not know: darker on a dark map, soft grey
                // on a light one, the edge mid grey, never lighter than the roads (iOS CoverageOverlays.style).
                val alpha = when (a.level) { 2 -> if (dark) 0.34 else 0.13; 1 -> if (dark) 0.26 else 0.10; else -> if (dark) 0.18 else 0.07 }
                addStringProperty("fill", if (dark) "rgba(0,0,0,$alpha)" else "rgba(89,89,89,$alpha)")
                addStringProperty("edge", if (dark) "rgba(107,107,107,${if (a.level == 2) 0.9 else 0.7})" else "rgba(115,115,115,${if (a.level == 2) 0.75 else 0.55})")
            }
        }
        val areaLabels = content.areas.mapNotNull { a ->
            val at = a.labelAt ?: return@mapNotNull null
            val text = a.label ?: return@mapNotNull null
            Feature.fromGeometry(Point.fromLngLat(at.lon, at.lat)).apply {
                addStringProperty("label", text)
                addStringProperty("textColor", if (dark) "rgba(170,170,170,1)" else "rgba(90,90,90,1)")
                addStringProperty("halo", if (dark) "rgba(11,11,12,0.9)" else "rgba(255,255,255,0.9)")
            }
        }
        s.getSourceAs<GeoJsonSource>("pub-area-labels")?.setGeoJson(FeatureCollection.fromFeatures(areaLabels))
        s.getSourceAs<GeoJsonSource>("pub-areas")?.setGeoJson(FeatureCollection.fromFeatures(areas))
        s.getSourceAs<GeoJsonSource>("pub-lines")?.setGeoJson(FeatureCollection.fromFeatures(lines))
        s.getSourceAs<GeoJsonSource>("pub-dots")?.setGeoJson(FeatureCollection.fromFeatures(dots))
        drawMoving(s)
    }

    private fun drawMoving(s: Style) {
        s.getSourceAs<GeoJsonSource>("pub-moving")?.setGeoJson(FeatureCollection.fromFeatures(moving.map(::feature)))
    }

    private fun feature(d: MapContent.Dot): Feature =
        Feature.fromGeometry(Point.fromLngLat(d.at.lon, d.at.lat)).apply {
            addStringProperty("fill", rgba(d.fill)); addStringProperty("border", rgba(d.border))
            addNumberProperty("radius", d.size / 2); addNumberProperty("stroke", d.borderWidth)
            d.id?.let { addStringProperty("id", it) }
            addStringProperty("label", d.label ?: "")
            addNumberProperty("labelSize", d.labelSize)
            addBooleanProperty("bold", d.labelBold)
            addStringProperty("textColor", if (dark) "rgba(244,244,242,1)" else "rgba(17,17,17,1)")
            addStringProperty("halo", if (dark) "rgba(11,11,12,0.9)" else "rgba(255,255,255,0.9)")
        }

    private fun move(m: MapLibreMap, cam: MapCamera, animated: Boolean) {
        if (view.width == 0 || view.height == 0) {
            view.post { if (!destroyed) move(m, cam, animated) }
            return
        }
        val update = runCatching {
            when (cam) {
                is MapCamera.Fit -> {
                    val pts = cam.points
                    when {
                        pts.isEmpty() -> null
                        pts.size == 1 -> CameraUpdateFactory.newCameraPosition(
                            org.maplibre.android.camera.CameraPosition.Builder().target(LatLng(pts[0].lat, pts[0].lon)).zoom(15.0)
                                .padding(0.0, 0.0, 0.0, bottomInset.toDouble()).build())
                        else -> {
                            val b = LatLngBounds.Builder()
                            pts.forEach { b.include(LatLng(it.lat, it.lon)) }
                            val pad = (40 * density).toInt()
                            CameraUpdateFactory.newLatLngBounds(b.build(), pad, pad, pad, pad + bottomInset)
                        }
                    }
                }
                is MapCamera.Follow -> CameraUpdateFactory.newCameraPosition(
                    org.maplibre.android.camera.CameraPosition.Builder().target(LatLng(cam.center.lat, cam.center.lon)).zoom(17.0).bearing(cam.bearing)
                        .padding(0.0, 0.0, 0.0, bottomInset.toDouble()).build())
                is MapCamera.Around -> {
                    val dLat = cam.meters / 2 / 111_320
                    val dLon = dLat / max(cos(Math.toRadians(cam.center.lat)), 0.01)
                    val b = LatLngBounds.Builder()
                        .include(LatLng(cam.center.lat - dLat, cam.center.lon - dLon))
                        .include(LatLng(cam.center.lat + dLat, cam.center.lon + dLon)).build()
                    CameraUpdateFactory.newLatLngBounds(b, 0, 0, 0, bottomInset)
                }
            }
        }.getOrNull() ?: return
        runCatching { if (animated) m.animateCamera(update, if (cam is MapCamera.Follow) 250 else 600) else m.moveCamera(update) }
    }
}

/** Line colour as drawn on maps (LineColors.strokeHex). */
fun lineStroke(style: io.github.elija7580.publit.data.RouteStyled, dark: Boolean): Color =
    hexColor(io.github.elija7580.publit.data.LineColors.strokeHex(style.lineColors.background, dark))

/** A route on the map (RouteMap on iOS): lines per leg, change points, start and destination. */
@Composable
fun RouteMap(it: io.github.elija7580.publit.data.Itinerary, modifier: Modifier = Modifier) {
    val ink = LocalInk.current
    val ahead = if (ink.dark) Color(0xFF409CFF) else Color(0xFF0A7CFF)
    val content = remember(it.routeKey, ink.dark) {
        val dots = ArrayList<MapContent.Dot>()
        it.legs.filter { l -> l.isTransit }.drop(1).forEach { l -> dots += MapContent.Dot(l.from.coordinate, Color.White, ink.ink, 10f, 2f) }
        it.legs.firstOrNull()?.let { l -> dots += MapContent.Dot(l.from.coordinate, Color.White, ink.ink, 16f, 4f) }
        it.legs.lastOrNull()?.let { l -> dots += MapContent.Dot(l.to.coordinate, ink.ink, Color.White, 18f, 3f) }
        // Closed stretches and alerts (Dec 2026, DisruptionMarks).
        DisruptionMarks.add(MapContent(it.legs.map { l -> MapContent.Line(l.mapPath, if (l.isTransit) lineStroke(l, ink.dark) else ahead, if (l.isTransit) 5f else 4f) }, dots),
            io.github.elija7580.publit.data.DisruptionMap.of(it), ink)
    }
    val frame = remember(it.routeKey) { MapCamera.Fit(it.legs.flatMap { l -> l.mapPath + listOf(l.from.coordinate, l.to.coordinate) }) }
    PublitMap(content, frame, modifier, io.github.elija7580.publit.core.L10n.t("Trip overview"))
}
