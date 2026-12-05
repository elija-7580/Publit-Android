package io.github.elija7580.publit.data

import io.github.elija7580.publit.core.L10n

object ModeStyle {
    private val streetModes = setOf("WALK", "BIKE", "RENTAL", "CAR", "HGV", "CAR_PARKING", "CAR_DROPOFF")

    fun isTransit(mode: String) = mode !in streetModes

    /**
     * The symbol for a mode (ModeStyle.symbol on iOS), decided per mode and not per filter group: a walk is not
     * a train and a flight is not a mountain. "METRO" is what MOTIS called S-Bahn before API v5 (kSuburban).
     */
    fun symbol(mode: String): ModeSymbol = when (mode) {
        "WALK" -> ModeSymbol.WALK
        "BIKE", "RENTAL" -> ModeSymbol.BIKE
        "CAR", "CAR_PARKING", "CAR_DROPOFF", "ODM", "RIDE_SHARING", "HGV" -> ModeSymbol.CAR
        "BUS", "COACH", "FLEX" -> ModeSymbol.BUS
        "TRAM" -> ModeSymbol.TRAM
        "SUBWAY" -> ModeSymbol.SUBWAY
        "SUBURBAN", "METRO" -> ModeSymbol.SUBURBAN
        "FERRY" -> ModeSymbol.FERRY
        "AIRPLANE" -> ModeSymbol.AIRPLANE
        "FUNICULAR", "AERIAL_LIFT", "AREAL_LIFT", "CABLE_CAR" -> ModeSymbol.CABLE_CAR
        "OTHER" -> ModeSymbol.OTHER
        else -> ModeSymbol.TRAIN
    }

    fun label(mode: String): String = when (mode) {
        "WALK" -> L10n.t("Walk")
        "BIKE" -> L10n.t("Bike")
        "RENTAL" -> L10n.t("Rental")
        "CAR" -> L10n.t("Car")
        "BUS" -> L10n.t("Bus")
        "COACH" -> L10n.t("Coach")
        "TRAM" -> L10n.t("Tram")
        "SUBWAY" -> L10n.t("Metro")
        "FERRY" -> L10n.t("Ferry")
        "AIRPLANE" -> L10n.t("Flight")
        "SUBURBAN", "METRO" -> L10n.t("S-Bahn")
        "HIGHSPEED_RAIL" -> L10n.t("High-speed")
        "NIGHT_RAIL" -> L10n.t("Night train")
        "FUNICULAR" -> L10n.t("Funicular")
        "AERIAL_LIFT", "AREAL_LIFT", "CABLE_CAR" -> L10n.t("Cable car")
        else -> L10n.t("Train")
    }

    /** How far a train goes, from its category ("Intercity", "IC 3037", "ICE 615", "Sprinter"), for its colour when the feed has none (wish #40). */
    enum class RailTier { HIGH_SPEED, INTERCITY, NIGHT, REGIONAL }

    private val highSpeedCodes = setOf("ICE", "ECE", "RJ", "RJX", "TGV", "INOUI", "OUIGO", "FR", "FA", "AVE", "EST", "ES", "THA", "EUROSTAR", "RAILJET", "FRECCIAROSSA")
    private val intercityCodes = setOf("IC", "ICD", "INTERCITY", "EC", "IR", "IRE", "INTERREGIO", "WB", "FLX", "FB", "ALVIA", "SC", "EX", "ICN", "ICL", "EIC", "TLK")
    private val nightCodes = setOf("NJ", "EN", "NIGHTJET", "EURONIGHT")
    private val railModes = setOf("HIGHSPEED_RAIL", "LONG_DISTANCE", "REGIONAL_RAIL", "REGIONAL_FAST_RAIL", "NIGHT_RAIL", "RAIL")

    /** The tier of a train from its mode and names; null off the rails and for S-Bahn (iOS `ModeStyle.railTier`). */
    fun railTier(s: RouteStyled): RailTier? {
        when (s.mode) {
            "HIGHSPEED_RAIL" -> return RailTier.HIGH_SPEED
            "NIGHT_RAIL" -> return RailTier.NIGHT
        }
        if (s.mode !in railModes) return null
        for (value in listOf(s.routeShortName, s.displayName)) {
            val v = TransitLabels.clean(value) ?: continue
            val word = v.takeWhile { it.isLetter() }.uppercase()
            if (word in highSpeedCodes) return RailTier.HIGH_SPEED
            if (word in nightCodes) return RailTier.NIGHT
            if (word in intercityCodes) return RailTier.INTERCITY
        }
        return if (s.mode == "LONG_DISTANCE") RailTier.INTERCITY else RailTier.REGIONAL
    }

    /** The colour for a line without its own: by train tier on the rails, else by mode. */
    fun fallbackHex(s: RouteStyled): String =
        TrainBrand.hex(s.mode, s.lineName, s.routeId, s.brandTripId, s.brandAgency) ?: tierHex(s)

    private fun tierHex(s: RouteStyled): String = when (railTier(s)) {
        RailTier.HIGH_SPEED -> "9E1B32"
        RailTier.INTERCITY -> "1D3F8F"
        RailTier.NIGHT -> "33308C"
        RailTier.REGIONAL -> "17707F"
        null -> defaultHex(s.mode)
    }

    /** Fallback line colour when the feed has none. */
    fun defaultHex(mode: String): String = when (mode) {
        "BUS", "COACH", "FLEX" -> "2973CC"
        "TRAM" -> "CC2633"
        "SUBWAY" -> "5940B3"
        "FERRY" -> "0D8CA6"
        "SUBURBAN", "METRO" -> "1A8C4D"
        "HIGHSPEED_RAIL" -> "9E1B32"
        // Intercity blue (wish #40): long-distance trains are no longer the high-speed red.
        "LONG_DISTANCE" -> "1D3F8F"
        "NIGHT_RAIL" -> "33308C"
        "FUNICULAR", "AERIAL_LIFT", "AREAL_LIFT", "CABLE_CAR" -> "A15C0F"
        "AIRPLANE" -> "1F6FA8"
        "ODM", "RIDE_SHARING" -> "7A3DB8"
        "WALK", "BIKE", "RENTAL", "CAR", "CAR_PARKING", "CAR_DROPOFF", "HGV" -> "8E8E93"
        // Regional and other rail: teal, not orange, which stands for delays (wish #40).
        else -> "17707F"
    }
}

/** What a mode looks like as an icon; the UI turns it into a Material icon (`modeIcon`). */
enum class ModeSymbol { WALK, BIKE, CAR, BUS, TRAM, SUBWAY, SUBURBAN, FERRY, AIRPLANE, CABLE_CAR, TRAIN, OTHER }

/** A headsign is the vehicle's advertised direction, not the passenger's stop. */
object TransitLabels {
    fun clean(value: String?): String? = value?.trim()?.takeIf { it.isNotEmpty() }
    fun identity(value: String): String = value.uppercase().filter { it.isLetterOrDigit() }

    /*
     * Austrian regional trains (ÖBB feed in Transitous): the feed puts the train number in the short name
     * ("REX 2855", "R 6050"), which changes with every run, while people and the ÖBB app know the line
     * ("REX 4" Krems – Wien, "R 44" Krems – St. Pölten). The line is in the route ID: "…Data-2026_2-RW4-j26-…"
     * = category 2 (REX), line 4; "_3-R44-" = R 44; "_4-CJ5-" = CJX 5. Only REX, R and CJX are renamed;
     * S-Bahn already carries its line, long-distance trains are known by their number (RJX 769).
     */
    private val austrianRailRoute = Regex("(?:_|\\|)([234])-([A-Z]{1,3})(\\d{1,3})(?:-|$)")
    private val trainNumber = Regex("^(REX|R|CJX)\\s*\\d{3,}$")

    private fun austrianRail(routeId: String?): MatchResult? {
        val id = routeId ?: return null
        if (!id.contains("Railway-Current-Reference-Data") && !id.startsWith(AT_RAIL)) return null
        return austrianRailRoute.find(id)
    }

    /** "REX 4" for an ÖBB train labelled "REX 2855" on line RW4; null when the label is already a line. */
    fun railLine(routeId: String?, shortName: String?): String? {
        val m = austrianRail(routeId) ?: return null
        val product = trainNumber.matchEntire(clean(shortName) ?: return null)?.groupValues?.get(1) ?: return null
        return product + " " + m.groupValues[3]
    }

    /** One key per Austrian rail line instead of one per train (the feed has a route per train). */
    fun lineKey(routeId: String?): String? {
        val m = austrianRail(routeId) ?: return routeId
        return AT_RAIL + m.groupValues[1] + "-" + m.groupValues[2] + m.groupValues[3]
    }

    private const val AT_RAIL = "at-rail|"
}

/**
 * Transport modes as people choose them ("no buses", "only trains").
 *
 * `apiModes` goes to MOTIS as `mode`/`transitModes`, where some names are umbrellas: "RAIL" also lets S-Bahn and
 * U-Bahn through, and "METRO" means S-Bahn (old name of SUBURBAN). With them "Train only" brought S-Bahn and
 * metro rides, and "Metro only" S-Bahn rides. Each group therefore lists only the exact classes it stands for.
 */
enum class ModeGroup(val apiModes: List<String>) {
    TRAIN(listOf("HIGHSPEED_RAIL", "LONG_DISTANCE", "NIGHT_RAIL", "REGIONAL_FAST_RAIL", "REGIONAL_RAIL")),
    SUBURBAN(listOf("SUBURBAN")),
    SUBWAY(listOf("SUBWAY")),
    TRAM(listOf("TRAM")),
    BUS(listOf("BUS", "COACH")),
    FERRY(listOf("FERRY")),
    OTHER(listOf("AIRPLANE", "FUNICULAR", "AERIAL_LIFT", "CABLE_CAR", "ODM", "RIDE_SHARING", "OTHER"));

    /** Stored value, the same as iOS ("train", "bus"). */
    val raw: String get() = name.lowercase()

    val title: String
        get() = when (this) {
            TRAIN -> L10n.t("Train")
            SUBURBAN -> L10n.t("S-Bahn")
            SUBWAY -> L10n.t("Metro")
            TRAM -> L10n.t("Tram")
            BUS -> L10n.t("Bus")
            FERRY -> L10n.t("Ferry")
            OTHER -> L10n.t("Other")
        }

    /** Representative mode for colours. */
    val mode: String get() = if (this == TRAIN) "RAIL" else apiModes[0]

    /** Chip icon (ModeGroup.symbol on iOS): "Other" shows a cable car, not the plane its first mode is. */
    val symbol: ModeSymbol
        get() = when (this) {
            TRAIN -> ModeSymbol.TRAIN
            SUBURBAN -> ModeSymbol.SUBURBAN
            SUBWAY -> ModeSymbol.SUBWAY
            TRAM -> ModeSymbol.TRAM
            BUS -> ModeSymbol.BUS
            FERRY -> ModeSymbol.FERRY
            OTHER -> ModeSymbol.CABLE_CAR
        }

    companion object {
        fun of(mode: String): ModeGroup = when (mode) {
            "SUBURBAN", "METRO" -> SUBURBAN
            "SUBWAY" -> SUBWAY
            "TRAM" -> TRAM
            "BUS", "COACH", "FLEX" -> BUS
            "FERRY" -> FERRY
            "AIRPLANE", "FUNICULAR", "AERIAL_LIFT", "AREAL_LIFT", "CABLE_CAR", "ODM", "OTHER", "RIDE_SHARING" -> OTHER
            else -> TRAIN
        }

        /** Groups present in some modes, in fixed order. */
        fun present(modes: Iterable<String>): List<ModeGroup> {
            val found = modes.filter(ModeStyle::isTransit).map(::of).toSet()
            return entries.filter { it in found }
        }

        fun fromRaw(raw: String): ModeGroup? = entries.firstOrNull { it.raw == raw }
    }
}

/** Which modes to show. Empty means all: a new mode in a feed is never hidden by accident. */
data class ModeFilter(val included: Set<ModeGroup> = emptySet()) {
    val isActive: Boolean get() = included.isNotEmpty() && included != ModeGroup.entries.toSet()

    fun allows(mode: String): Boolean = !isActive || !ModeStyle.isTransit(mode) || ModeGroup.of(mode) in included
    fun allows(group: ModeGroup): Boolean = !isActive || group in included

    /** Comma list for the API, null when nothing is filtered. */
    val apiValue: String?
        get() = if (!isActive) null else ModeGroup.entries.filter { it in included }.flatMap { it.apiModes }.joinToString(",")

    /** Chip behaviour: from "all" a tap shows only that group; then add/remove; none left = all. */
    fun toggleOnly(group: ModeGroup): ModeFilter {
        if (!isActive) return ModeFilter(setOf(group))
        val next = if (group in included) included - group else included + group
        return ModeFilter(next).let { if (!it.isActive) ModeFilter() else it }
    }

    val summary: String?
        get() {
            if (!isActive) return null
            val on = ModeGroup.entries.filter { it in included }
            val off = ModeGroup.entries.filter { it !in included }
            if (off.size < on.size) return io.github.elija7580.publit.core.L10n.f("Without %@", off.joinToString(", ") { it.title })
            return on.joinToString(", ") { it.title }
        }

    /** Stored as "train,bus", like @AppStorage on iOS. */
    val storageValue: String get() = ModeGroup.entries.filter { it in included }.joinToString(",") { it.raw }

    companion object {
        fun fromStorage(value: String) = ModeFilter(value.split(',').mapNotNull { ModeGroup.fromRaw(it.trim()) }.toSet())
    }
}

/**
 * The colours riders know trains by, for feeds that give none (iOS `TrainBrand`): the Austrian rail feed has no
 * colours at all, so the S-Bahn Wien was drawn in the German S-Bahn green and the Railjet in a generic red
 * (Dec 2026). Operators' own sign and map colours; a colour in the feed always wins.
 */
object TrainBrand {
    /** ÖBB S-Bahn sign blue, as on Apple's transit map of Vienna. */
    const val AUSTRIAN_S_BAHN = "0067B3"
    /** S45 (Vorortelinie): light green on the Vienna network maps. */
    const val VIENNA_S45 = "6CB33F"
    /** ÖBB red: Railjet and Railjet Xpress. */
    const val OEBB_RED = "E2002A"
    /** ÖBB Nightjet blue. */
    const val NIGHTJET = "1B2A5B"
    /** DB S-Bahn green. */
    const val GERMAN_S_BAHN = "008D4F"

    private val trainModes = setOf("HIGHSPEED_RAIL", "LONG_DISTANCE", "REGIONAL_RAIL", "REGIONAL_FAST_RAIL", "NIGHT_RAIL", "RAIL", "SUBURBAN", "METRO")

    /** "S45", "S 7", "S2A". */
    fun isSLine(compact: String): Boolean {
        if (!compact.startsWith("S") || compact.length !in 2..5) return false
        val rest = compact.substring(1)
        if (!rest[0].isDigit()) return false
        return rest.withIndex().all { (i, c) -> c.isDigit() || (c.isLetter() && i == rest.lastIndex) }
    }

    /** Country of a train from its feed, as MOTIS names it in route and trip IDs ("at-Railway-…", "…_de-DELFI_…"). */
    fun country(routeId: String?, tripId: String?): String? {
        for (id in listOfNotNull(routeId, tripId)) for (part in id.split("_")) {
            val p = part.split("-", limit = 2)
            if (p.size == 2 && p[0].length == 2 && p[0].all { it in 'a'..'z' }) return p[0]
        }
        return null
    }

    fun isOebb(agency: String?): Boolean {
        val w = java.text.Normalizer.normalize(agency ?: "", java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")
            .lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
        return "oebb" in w || "obb" in w || ("osterreichische" in w && "bundesbahnen" in w)
    }

    /** Null: no brand colour known, the usual fallback by train tier or mode applies. */
    fun hex(mode: String, line: String, routeId: String?, tripId: String?, agency: String?): String? {
        if (mode !in trainModes) return null
        val country = country(routeId, tripId)
        val compact = line.uppercase().replace(" ", "")
        val isS = mode == "SUBURBAN" || mode == "METRO" || isSLine(compact)
        if (country == "at" || isOebb(agency)) {
            if (isS) return if (compact == "S45") VIENNA_S45 else AUSTRIAN_S_BAHN
            val word = compact.takeWhile { it.isLetter() }
            if (word == "RJ" || word == "RJX") return OEBB_RED
            if (word == "NJ" || word == "EN" || mode == "NIGHT_RAIL") return NIGHTJET
            return null
        }
        if (country == "de" && isS) return GERMAN_S_BAHN
        return null
    }
}
