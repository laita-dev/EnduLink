package com.oscar.endulink.trail.offline

import com.oscar.endulink.trail.RouteTerrainProfile

/**
 * Clasificación compacta de una vía decodificada de los tags OSM de BRouter (lookups.dat v11).
 * Se calcula una sola vez por hoja del árbol Huffman de tags de cada subtile.
 */
internal data class ParsedWayTags(
    val highway: Int = 0,       // inum 1 (valor rotado d >= 2 según lookups.dat)
    val surface: Int = 0,       // inum 2
    val service: Int = 0,       // inum 9
    val tracktype: Int = 0,     // inum 10
    val access: Int = 0,        // inum 11
    val motorVehicle: Int = 0,  // inum 22
    val motorcar: Int = 0,      // inum 23
    val motorcycle: Int = 0,    // inum 24
    val oneway: Int = 0,        // inum 42
    val junction: Int = 0,      // inum 43
    val toll: Boolean = false,  // inum 57
    val isFerry: Boolean = false // inum 63 == ferry (d=2)
)

/**
 * Resultado de evaluar una arista para un perfil de terreno y una dirección dada.
 */
internal data class EdgeProfileEval(
    val costFactor: Double,
    val speedKmh: Double,
    val isToll: Boolean
)

/**
 * Tabla de índices y evaluador de costes basado en BRouter lookups.dat v11.
 * Referencia exacta de inum (1-based porque inum=0 es reversedirection) y d (2-based tras rotación dd->d):
 *
 * inum=1 highway:
 *   2=residential, 3=service, 4=track, 5=unclassified, 6=footway, 7=tertiary,
 *   8=path, 9=secondary, 10=primary, 11=cycleway, 12=trunk, 13=living_street,
 *   14=motorway, 15=motorway_link, 16=steps, 17=road, 18=pedestrian,
 *   19=trunk_link, 20=primary_link, 21=secondary_link, 22=tertiary_link,
 *   23=construction, 24=bridleway, 25=platform, 26=proposed, 27=raceway,
 *   28=rest_area, 29=abandoned, 30=services, 31=corridor, 32=bus_stop,
 *   33=busway, 34=elevator, 35=via_ferrata
 *
 * inum=2 surface:
 *   2=asphalt, 3=paved, 4=unpaved, 5=gravel, 6=ground, 7=dirt, 8=grass,
 *   9=concrete, 10=paving_stones, 11=cobblestone, 12=compacted, 13=sand,
 *   14=wood, 15=pebblestone, 16=fine_gravel, 17=earth, 18=sett, 19=mud,
 *   20=grass_paver, 21=clay, 22=metal, 23=rock, 24=stone, 25=laterite
 *
 * inum=10 tracktype: 2=grade2, 3=grade3, 4=grade1, 5=grade4, 6=grade5
 * inum=11 access: 2=private, 3=yes, 4=no, 5=permissive, 6=destination, 7=agricultural, ...
 * inum=22 motor_vehicle: 2=no, 3=yes, 4=private, 5=agricultural, 6=designated, 7=destination, 8=permissive
 * inum=23 motorcar: 2=no, 3=yes, 4=agricultural, 5=destination, 6=private, ...
 * inum=24 motorcycle: 2=no, 3=yes, 4=agricultural, 5=destination, 6=designated, 7=private, 8=permissive
 * inum=42 oneway: 2=yes, 3=no, 4=-1, 5=reversible, 6=1, 7=true
 * inum=43 junction: 2=roundabout, 3=spui, 4=jughandle, 5=approach, 6=circular
 * inum=57 toll: 2=yes
 * inum=63 route: 2=ferry
 */
internal object BRouterTagLookup {
    const val INUM_HIGHWAY = 1
    const val INUM_SURFACE = 2
    const val INUM_SERVICE = 9
    const val INUM_TRACKTYPE = 10
    const val INUM_ACCESS = 11
    const val INUM_MOTOR_VEHICLE = 22
    const val INUM_MOTORCAR = 23
    const val INUM_MOTORCYCLE = 24
    const val INUM_ONEWAY = 42
    const val INUM_JUNCTION = 43
    const val INUM_TOLL = 57
    const val INUM_ROUTE = 63

    // Highway values (d)
    const val HW_RESIDENTIAL = 2
    const val HW_SERVICE = 3
    const val HW_TRACK = 4
    const val HW_UNCLASSIFIED = 5
    const val HW_FOOTWAY = 6
    const val HW_TERTIARY = 7
    const val HW_PATH = 8
    const val HW_SECONDARY = 9
    const val HW_PRIMARY = 10
    const val HW_CYCLEWAY = 11
    const val HW_TRUNK = 12
    const val HW_LIVING_STREET = 13
    const val HW_MOTORWAY = 14
    const val HW_MOTORWAY_LINK = 15
    const val HW_STEPS = 16
    const val HW_ROAD = 17
    const val HW_PEDESTRIAN = 18
    const val HW_TRUNK_LINK = 19
    const val HW_PRIMARY_LINK = 20
    const val HW_SECONDARY_LINK = 21
    const val HW_TERTIARY_LINK = 22
    const val HW_CONSTRUCTION = 23
    const val HW_BRIDLEWAY = 24

    fun decodeWayTagTree(bc: Rd5BitCoder): Any? {
        val isNode = bc.decodeBit()
        if (isNode) {
            val c1 = decodeWayTagTree(bc)
            val c2 = decodeWayTagTree(bc)
            return TagTreeNode(c1, c2)
        }
        var inum = 0
        var hasData = false
        var highway = 0
        var surface = 0
        var service = 0
        var tracktype = 0
        var access = 0
        var motorVehicle = 0
        var motorcar = 0
        var motorcycle = 0
        var oneway = 0
        var junction = 0
        var toll = false
        var isFerry = false

        while (true) {
            val delta = bc.decodeVarBits()
            if (delta == 0) {
                return if (!hasData) null else ParsedWayTags(
                    highway = highway,
                    surface = surface,
                    service = service,
                    tracktype = tracktype,
                    access = access,
                    motorVehicle = motorVehicle,
                    motorcar = motorcar,
                    motorcycle = motorcycle,
                    oneway = oneway,
                    junction = junction,
                    toll = toll,
                    isFerry = isFerry
                )
            }
            hasData = true
            inum += delta
            val dd = bc.decodeVarBits()
            // Rotación exacta de BExpressionContext.decode: dd==7 -> 1 (unknown), dd<7 -> dd+2, else dd+1
            val d = if (dd == 7) 1 else if (dd < 7) dd + 2 else dd + 1
            when (inum) {
                INUM_HIGHWAY -> highway = d
                INUM_SURFACE -> surface = d
                INUM_SERVICE -> service = d
                INUM_TRACKTYPE -> tracktype = d
                INUM_ACCESS -> access = d
                INUM_MOTOR_VEHICLE -> motorVehicle = d
                INUM_MOTORCAR -> motorcar = d
                INUM_MOTORCYCLE -> motorcycle = d
                INUM_ONEWAY -> oneway = d
                INUM_JUNCTION -> junction = d
                INUM_TOLL -> toll = (d == 2)
                INUM_ROUTE -> isFerry = (d == 2)
            }
        }
    }

    /** Salta el árbol de tags de nodo (no necesitamos tags de nodo para enrutado básico, pero debemos consumir sus bits exactos). */
    fun skipTagTree(bc: Rd5BitCoder): Any? {
        val isNode = bc.decodeBit()
        if (isNode) {
            val c1 = skipTagTree(bc)
            val c2 = skipTagTree(bc)
            return TagTreeNode(c1, c2)
        }
        while (true) {
            val delta = bc.decodeVarBits()
            if (delta == 0) return null
            bc.decodeVarBits() // dd
        }
    }

    fun decodeFromTree(tree: Any?, bc: Rd5BitCoder): ParsedWayTags? {
        var node = tree
        while (node is TagTreeNode) {
            node = if (bc.decodeBit()) node.child2 else node.child1
        }
        return node as? ParsedWayTags
    }

    fun skipFromTree(tree: Any?, bc: Rd5BitCoder) {
        var node = tree
        while (node is TagTreeNode) {
            node = if (bc.decodeBit()) node.child2 else node.child1
        }
    }

    private fun isUnpavedSurface(surface: Int): Boolean {
        // unpaved(4), gravel(5), ground(6), dirt(7), grass(8), compacted(12), sand(13),
        // pebblestone(15), fine_gravel(16), earth(17), mud(19), clay(21), rock(23), stone(24), laterite(25)
        return surface in intArrayOf(4, 5, 6, 7, 8, 12, 13, 15, 16, 17, 19, 21, 23, 24, 25)
    }

    /**
     * Evalúa si una vía con [tags] es transitable en dirección [isReverse] para el [profile] dado,
     * devolviendo su factor de coste (>= 1.0) y velocidad media esperada.
     * Devuelve `null` si la arista está prohibida en esa dirección para este perfil.
     */
    fun evaluateEdge(
        tags: ParsedWayTags?,
        isReverse: Boolean,
        profile: RouteTerrainProfile,
        relaxedAccess: Boolean = false
    ): EdgeProfileEval? {
        if (tags == null) return null
        if (tags.isFerry) return null

        val hw = tags.highway
        // Descartar vías no construidas/inexistentes/no viales
        if (hw == 0 || hw == HW_CONSTRUCTION || hw >= 25) return null

        // Sentido único (oneway): respetar estrictamente en carreteras
        val isOneWayForward = tags.oneway == 2 || tags.oneway == 6 || tags.oneway == 7 ||
            tags.junction == 2 || tags.junction == 6 ||
            hw == HW_MOTORWAY || hw == HW_MOTORWAY_LINK
        val isOneWayBackward = tags.oneway == 4 // -1
        if (isOneWayForward && isReverse && (!profile.isOffRoad || hw != HW_TRACK && hw != HW_PATH)) {
            return null
        }
        if (isOneWayBackward && !isReverse && (!profile.isOffRoad || hw != HW_TRACK && hw != HW_PATH)) {
            return null
        }

        // Restricciones de acceso
        if (!relaxedAccess) {
            if (tags.motorcycle == 2) return null // motorcycle=no
            if (tags.motorcycle == 0) {
                val explicitMotorBlocked = tags.motorVehicle == 2 ||
                    (tags.motorVehicle == 0 && tags.motorcar == 2 && !profile.isOffRoad)
                if (explicitMotorBlocked && !profile.isOffRoad) return null
                if (tags.access == 4 && tags.motorVehicle != 3 && tags.motorcycle != 3) return null // access=no
            }
        }

        val unpaved = isUnpavedSurface(tags.surface)
        val isPrivate = tags.access == 2 || tags.motorVehicle == 4

        return when (profile) {
            RouteTerrainProfile.ROAD_FAST -> evalRoadFast(hw, tags, unpaved, isPrivate, relaxedAccess)
            RouteTerrainProfile.ROAD_TWISTY -> evalRoadTwisty(hw, tags, unpaved, isPrivate, relaxedAccess)
            RouteTerrainProfile.TRAIL_EASY -> evalTrailEasy(hw, tags, unpaved, isPrivate)
            RouteTerrainProfile.OFFROAD_MEDIUM -> evalOffroadMedium(hw, tags, unpaved, isPrivate)
            RouteTerrainProfile.ENDURO_HARD -> evalEnduroHard(hw, tags, unpaved, isPrivate)
        }
    }

    private fun evalRoadFast(
        hw: Int,
        tags: ParsedWayTags,
        unpaved: Boolean,
        isPrivate: Boolean,
        relaxedAccess: Boolean
    ): EdgeProfileEval? {
        val (baseCost, speed) = when (hw) {
            HW_MOTORWAY -> 1.00 to 112.0
            HW_MOTORWAY_LINK -> 1.10 to 72.0
            HW_TRUNK -> 1.06 to 95.0
            HW_TRUNK_LINK -> 1.15 to 65.0
            HW_PRIMARY -> 1.16 to 82.0
            HW_PRIMARY_LINK -> 1.25 to 58.0
            HW_SECONDARY -> 1.32 to 70.0
            HW_SECONDARY_LINK -> 1.40 to 52.0
            HW_TERTIARY -> 1.52 to 58.0
            HW_TERTIARY_LINK -> 1.60 to 46.0
            HW_UNCLASSIFIED -> 1.85 to 46.0
            HW_RESIDENTIAL -> 2.15 to 34.0
            HW_LIVING_STREET -> 2.80 to 22.0
            HW_ROAD -> 2.00 to 42.0
            HW_SERVICE -> {
                if (tags.service == 2 || tags.service == 3) 4.2 to 18.0 else 3.2 to 24.0
            }
            HW_TRACK -> if (relaxedAccess || tags.tracktype == 4) 5.5 to 22.0 else return null
            else -> return null
        }
        var cost = baseCost
        if (unpaved) cost *= 2.4
        if (isPrivate) cost *= 3.5
        return EdgeProfileEval(costFactor = cost, speedKmh = speed, isToll = tags.toll)
    }

    private fun evalRoadTwisty(
        hw: Int,
        tags: ParsedWayTags,
        unpaved: Boolean,
        isPrivate: Boolean,
        relaxedAccess: Boolean
    ): EdgeProfileEval? {
        // Prefiere secundarias, terciarias y comarcales; evita autopistas y autovías
        val (baseCost, speed) = when (hw) {
            HW_SECONDARY, HW_SECONDARY_LINK -> 1.00 to 64.0
            HW_TERTIARY, HW_TERTIARY_LINK -> 1.04 to 56.0
            HW_UNCLASSIFIED -> 1.16 to 48.0
            HW_PRIMARY, HW_PRIMARY_LINK -> 1.24 to 72.0
            HW_RESIDENTIAL -> 1.75 to 32.0
            HW_ROAD -> 1.45 to 45.0
            HW_TRUNK, HW_TRUNK_LINK -> 2.35 to 85.0
            HW_MOTORWAY, HW_MOTORWAY_LINK -> 3.40 to 100.0
            HW_LIVING_STREET -> 2.50 to 20.0
            HW_SERVICE -> 3.60 to 20.0
            HW_TRACK -> if (relaxedAccess || tags.tracktype == 4) 4.8 to 24.0 else return null
            else -> return null
        }
        var cost = baseCost
        if (unpaved) cost *= 2.2
        if (isPrivate) cost *= 3.5
        return EdgeProfileEval(costFactor = cost, speedKmh = speed, isToll = tags.toll)
    }

    private fun evalTrailEasy(
        hw: Int,
        tags: ParsedWayTags,
        unpaved: Boolean,
        isPrivate: Boolean
    ): EdgeProfileEval? {
        // Favorece pistas anchas (track grade1-3) y carreteras comarcales/terciarias de enlace
        val (baseCost, speed) = when (hw) {
            HW_TRACK -> when (tags.tracktype) {
                4 -> 0.98 to 38.0 // grade1
                2 -> 0.92 to 34.0 // grade2
                3 -> 1.02 to 28.0 // grade3
                5 -> 1.55 to 22.0 // grade4
                6 -> 2.20 to 16.0 // grade5
                else -> 1.05 to 30.0
            }
            HW_UNCLASSIFIED -> 1.15 to 46.0
            HW_TERTIARY, HW_TERTIARY_LINK -> 1.22 to 54.0
            HW_SECONDARY, HW_SECONDARY_LINK -> 1.42 to 62.0
            HW_RESIDENTIAL -> 1.60 to 32.0
            HW_SERVICE -> 1.75 to 24.0
            HW_ROAD -> 1.30 to 40.0
            HW_PRIMARY, HW_PRIMARY_LINK -> 1.95 to 70.0
            HW_BRIDLEWAY -> 1.85 to 20.0
            HW_PATH -> 2.60 to 16.0
            HW_LIVING_STREET -> 2.00 to 20.0
            HW_TRUNK, HW_TRUNK_LINK -> 3.80 to 80.0
            HW_MOTORWAY, HW_MOTORWAY_LINK -> return null
            else -> return null
        }
        var cost = baseCost
        if (unpaved && hw != HW_TRACK && hw != HW_PATH) cost *= 0.88
        if (isPrivate) cost *= 2.8
        return EdgeProfileEval(costFactor = cost, speedKmh = speed, isToll = tags.toll)
    }

    private fun evalOffroadMedium(
        hw: Int,
        tags: ParsedWayTags,
        unpaved: Boolean,
        isPrivate: Boolean
    ): EdgeProfileEval? {
        // Favorece caminos de tierra y pistas forestales
        val (baseCost, speed) = when (hw) {
            HW_TRACK -> when (tags.tracktype) {
                2, 3 -> 0.85 to 30.0
                5 -> 0.95 to 24.0
                4 -> 1.02 to 36.0
                6 -> 1.25 to 18.0
                else -> 0.90 to 28.0
            }
            HW_BRIDLEWAY -> 1.10 to 22.0
            HW_PATH -> 1.35 to 18.0
            HW_UNCLASSIFIED -> 1.35 to 44.0
            HW_TERTIARY, HW_TERTIARY_LINK -> 1.55 to 52.0
            HW_SERVICE -> 1.60 to 24.0
            HW_RESIDENTIAL -> 1.80 to 30.0
            HW_SECONDARY, HW_SECONDARY_LINK -> 1.90 to 60.0
            HW_ROAD -> 1.50 to 38.0
            HW_PRIMARY, HW_PRIMARY_LINK -> 2.60 to 68.0
            HW_LIVING_STREET -> 2.20 to 20.0
            HW_CYCLEWAY -> 2.80 to 22.0
            else -> return null
        }
        var cost = baseCost
        if (unpaved && hw != HW_TRACK && hw != HW_PATH) cost *= 0.85
        if (isPrivate) cost *= 2.5
        return EdgeProfileEval(costFactor = cost, speedKmh = speed, isToll = tags.toll)
    }

    private fun evalEnduroHard(
        hw: Int,
        tags: ParsedWayTags,
        unpaved: Boolean,
        isPrivate: Boolean
    ): EdgeProfileEval? {
        // Favorece senderos, trialeras y pistas técnicas
        val (baseCost, speed) = when (hw) {
            HW_PATH -> 0.85 to 16.0
            HW_TRACK -> when (tags.tracktype) {
                5, 6 -> 0.82 to 20.0
                3 -> 0.92 to 24.0
                2 -> 1.05 to 28.0
                4 -> 1.20 to 32.0
                else -> 0.90 to 24.0
            }
            HW_BRIDLEWAY -> 0.95 to 20.0
            HW_FOOTWAY -> 1.80 to 14.0
            HW_UNCLASSIFIED -> 1.65 to 40.0
            HW_SERVICE -> 1.70 to 22.0
            HW_TERTIARY, HW_TERTIARY_LINK -> 1.95 to 48.0
            HW_RESIDENTIAL -> 2.10 to 28.0
            HW_SECONDARY, HW_SECONDARY_LINK -> 2.40 to 56.0
            HW_ROAD -> 1.80 to 34.0
            HW_PRIMARY, HW_PRIMARY_LINK -> 3.20 to 64.0
            HW_LIVING_STREET -> 2.40 to 20.0
            HW_CYCLEWAY -> 2.40 to 20.0
            else -> return null
        }
        var cost = baseCost
        if (unpaved && hw != HW_TRACK && hw != HW_PATH) cost *= 0.85
        if (isPrivate) cost *= 2.4
        return EdgeProfileEval(costFactor = cost, speedKmh = speed, isToll = tags.toll)
    }

    internal class TagTreeNode(val child1: Any?, val child2: Any?)
}
