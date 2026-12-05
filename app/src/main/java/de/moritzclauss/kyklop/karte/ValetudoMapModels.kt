// Models of the map returned by the Valetudo API (`/api/v2/robot/state/map`). As in iOS, missing or
// unexpected fields are read leniently with fallback values, so a single deviation does not make the whole
// map unusable.
// iOS counterpart: Karte/ValetudoMapModels.swift.

package de.moritzclauss.kyklop.karte

import de.moritzclauss.kyklop.main.MapCoordinate
import de.moritzclauss.kyklop.main.ValetudoHTTP
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/**
 * The robot's map. Decoding is lenient: missing or malformed fields fall back to defaults so a partially
 * unexpected map from another Valetudo version still renders.
 */
data class ValetudoMap(
    /** Map size in centimeters. */
    val size: MapCoordinate,
    /** Edge length of one map pixel in centimeters. */
    val pixelSize: Double,
    val layers: List<MapLayer>,
    val entities: List<MapEntity>,
    val metaData: MapMetadata,
) {
    /**
     * Copy of the map in which the given rooms do not exist: their segment layers are removed, and so are wall
     * pixels that border only these rooms. Walls shared with a visible room or with floor stay. Because the
     * scene bounds are derived from the remaining pixels, hidden rooms at the edge no longer count when the
     * map is fitted and centered. Callers keep the result with `remember`, since it is computed per map.
     */
    fun hidingSegments(segmentIDs: Set<String>): ValetudoMap {
        if (segmentIDs.isEmpty()) return this
        fun isHidden(layer: MapLayer) = layer.type == "segment" && layer.metaData.segmentId in segmentIDs
        val hiddenLayers = layers.filter(::isHidden)
        if (hiddenLayers.isEmpty()) return this
        val remainingLayers = layers.filterNot(::isHidden)
        val walls = HiddenRoomWalls(hiddenLayers, remainingLayers.filter { it.type != "wall" })
        return copy(
            layers = remainingLayers.map { if (it.type == "wall") walls.removingHiddenRoomWalls(it) else it },
            // The nonce identifies the scene; without this suffix, changing the hidden rooms would keep showing
            // the previously built scene.
            metaData = metaData.copy(nonce = metaData.nonce?.let { "$it-hidden-${segmentIDs.sorted().joinToString(",")}" }),
        )
    }

    companion object {
        /** Decodes the JSON response of the map endpoint. */
        fun decode(text: String): ValetudoMap = from(ValetudoHTTP.decode<JsonElement>(text))

        fun from(element: JsonElement): ValetudoMap {
            val values = element as? JsonObject ?: JsonObject(emptyMap())
            val size = values.obj("size")
            return ValetudoMap(
                size = MapCoordinate(size?.double("x") ?: 0.0, size?.double("y") ?: 0.0),
                pixelSize = values.double("pixelSize") ?: 5.0,
                layers = values.array("layers")?.mapNotNull { (it as? JsonObject)?.let(MapLayer::from) } ?: emptyList(),
                entities = values.array("entities")?.mapNotNull { (it as? JsonObject)?.let(MapEntity::from) } ?: emptyList(),
                metaData = values.obj("metaData")?.let(MapMetadata::from) ?: MapMetadata.empty,
            )
        }
    }
}

/** Map-level metadata. `nonce` changes with every map update. */
data class MapMetadata(val nonce: String?, val mapId: String?, val version: Int?) {
    companion object {
        val empty = MapMetadata(null, null, null)

        fun from(values: JsonObject) = MapMetadata(values.string("nonce"), values.string("mapId"), values.int("version"))
    }
}

/**
 * Finds the wall pixels that border only hidden rooms. A wall pixel counts as bordering an area if that area
 * lies within [REACH] pixels; this also covers walls that are several pixels thick or separated from the floor
 * by a small gap. Only the surroundings of the hidden rooms are examined, since walls farther away cannot
 * border them.
 */
internal class HiddenRoomWalls(hiddenLayers: List<MapLayer>, visibleLayers: List<MapLayer>) {
    private val originX: Int
    private val originY: Int
    private val width: Int
    private val height: Int
    /** Pixels within [REACH] of a hidden room, or `null` if there is nothing to remove. */
    private val nearHidden: BooleanArray?
    private val nearVisible: BooleanArray

    init {
        var minX = Int.MAX_VALUE
        var minY = Int.MAX_VALUE
        var maxX = Int.MIN_VALUE
        var maxY = Int.MIN_VALUE
        for (layer in hiddenLayers) {
            MapScene.forEachRun(layer.compressedPixels) { startX, y, runLength ->
                minX = minOf(minX, startX)
                maxX = maxOf(maxX, startX + runLength - 1)
                minY = minOf(minY, y)
                maxY = maxOf(maxY, y)
            }
        }
        // Walls within reach of a hidden room are candidates; visible areas within reach of a candidate decide
        // whether it stays, hence twice the reach.
        val margin = 2 * REACH
        val isEmpty = minX == Int.MAX_VALUE
        originX = if (isEmpty) 0 else minX - margin
        originY = if (isEmpty) 0 else minY - margin
        width = if (isEmpty) 0 else maxX - minX + 1 + 2 * margin
        height = if (isEmpty) 0 else maxY - minY + 1 + 2 * margin
        if (width <= 0 || height <= 0 || width.toLong() * height > 16_000_000) {
            nearHidden = null
            nearVisible = BooleanArray(0)
        } else {
            val hidden = BooleanArray(width * height)
            val visible = BooleanArray(width * height)
            hiddenLayers.forEach { mark(it, hidden) }
            visibleLayers.forEach { mark(it, visible) }
            nearHidden = dilated(hidden)
            nearVisible = dilated(visible)
        }
    }

    /** The wall layer without the pixels that border only hidden rooms. */
    fun removingHiddenRoomWalls(layer: MapLayer): MapLayer {
        val nearHidden = nearHidden ?: return layer
        val pixels = ArrayList<Int>(layer.compressedPixels.size)
        MapScene.forEachRun(layer.compressedPixels) { startX, y, runLength ->
            // Coordinates can be negative, so an open run is tracked as nullable.
            var runStart: Int? = null
            for (x in startX until startX + runLength) {
                val localX = x - originX
                val localY = y - originY
                val isInside = localX in 0 until width && localY in 0 until height
                val removes = isInside && nearHidden[localY * width + localX] && !nearVisible[localY * width + localX]
                if (removes) {
                    runStart?.let { start -> pixels += listOf(start, y, x - start) }
                    runStart = null
                } else if (runStart == null) {
                    runStart = x
                }
            }
            runStart?.let { start -> pixels += listOf(start, y, startX + runLength - start) }
        }
        return MapLayer(layer.type, pixels.toIntArray(), layer.metaData)
    }

    private fun mark(layer: MapLayer, mask: BooleanArray) {
        MapScene.forEachRun(layer.compressedPixels) { startX, y, runLength ->
            val localY = y - originY
            if (localY !in 0 until height) return@forEachRun
            val from = maxOf(startX - originX, 0)
            val to = minOf(startX + runLength - originX, width)
            for (localX in from until to) mask[localY * width + localX] = true
        }
    }

    /**
     * Grows the marked pixels by [REACH] in every direction (a square neighborhood): first along the rows, then
     * along the columns, with a sliding count per pass.
     */
    private fun dilated(mask: BooleanArray): BooleanArray {
        fun pass(source: BooleanArray, lines: Int, length: Int, index: (line: Int, position: Int) -> Int): BooleanArray {
            val result = BooleanArray(source.size)
            for (line in 0 until lines) {
                var count = 0
                for (position in 0 until minOf(REACH, length)) if (source[index(line, position)]) count++
                for (position in 0 until length) {
                    val entering = position + REACH
                    if (entering < length && source[index(line, entering)]) count++
                    val leaving = position - REACH - 1
                    if (leaving >= 0 && source[index(line, leaving)]) count--
                    result[index(line, position)] = count > 0
                }
            }
            return result
        }
        val rows = pass(mask, height, width) { row, column -> row * width + column }
        return pass(rows, width, height) { column, row -> row * width + column }
    }

    private companion object {
        const val REACH = 3
    }
}

/** A pixel layer such as floor, wall or segment. */
class MapLayer(
    val type: String,
    /** Run-length encoded pixels as repeating triples of x, y and run length. */
    val compressedPixels: IntArray,
    val metaData: MapLayerMetadata,
) {
    /** Stable identity of the layer for change detection. */
    val id: String get() = "$type-${metaData.segmentId ?: ""}-${compressedPixels.contentHashCode()}"

    companion object {
        fun from(values: JsonObject) = MapLayer(
            type = values.string("type") ?: "unknown",
            compressedPixels = values.array("compressedPixels")
                ?.let { array -> IntArray(array.size) { (array[it] as? JsonPrimitive)?.intOrNull ?: 0 } }
                ?: IntArray(0),
            metaData = values.obj("metaData")?.let(MapLayerMetadata::from) ?: MapLayerMetadata.empty,
        )
    }
}

/**
 * Layer metadata. Valetudo sends `segmentId` as a string or a number depending on the robot, and some
 * versions name the floor material `floorMaterial` instead of `material`.
 */
data class MapLayerMetadata(
    val segmentId: String?,
    val name: String?,
    val active: Boolean?,
    val material: String?,
) {
    companion object {
        val empty = MapLayerMetadata(null, null, null, null)

        fun from(values: JsonObject): MapLayerMetadata {
            // Depending on the robot, the ID arrives as a string or as a number.
            val rawID = values["segmentId"] as? JsonPrimitive
            val segmentID = when {
                rawID == null -> null
                rawID.isString -> rawID.content
                else -> rawID.intOrNull?.toString()
            }
            return MapLayerMetadata(
                segmentId = segmentID,
                name = values.string("name"),
                active = (values["active"] as? JsonPrimitive)?.booleanOrNull,
                material = values.string("material") ?: values.string("floorMaterial"),
            )
        }
    }
}

/** A vector entity such as the robot position, the path or a restricted zone. */
class MapEntity(
    /** Valetudo class name from the `__class` field, e.g. `PointMapEntity` or `PolygonMapEntity`. */
    val kind: String,
    val type: String,
    /** Flat list of alternating x and y coordinates in centimeters. */
    val points: DoubleArray,
    val metaData: MapEntityMetadata?,
) {
    /** Stable identity of the entity for change detection. */
    val id: String get() = "$kind-$type-${points.joinToString(",")}"

    companion object {
        fun from(values: JsonObject) = MapEntity(
            kind = values.string("__class") ?: "UnknownMapEntity",
            type = values.string("type") ?: "unknown",
            points = values.array("points")
                ?.let { array -> DoubleArray(array.size) { (array[it] as? JsonPrimitive)?.doubleOrNull ?: 0.0 } }
                ?: DoubleArray(0),
            metaData = values.obj("metaData")?.let(MapEntityMetadata::from),
        )
    }
}

/** Optional entity details, used for the robot angle and for detected obstacles. */
data class MapEntityMetadata(
    val angle: Double?,
    val label: String?,
    val description: String?,
    val image: String?,
    val confidence: Double?,
    val id: String?,
) {
    companion object {
        fun from(values: JsonObject) = MapEntityMetadata(
            angle = values.double("angle"),
            label = values.string("label"),
            description = values.string("description"),
            image = values.string("image"),
            confidence = values.double("confidence"),
            id = values.string("id"),
        )
    }
}

/** Lenient JSON accessors: a value of the wrong type counts as missing. */
private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
private fun JsonObject.double(key: String): Double? = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
private fun JsonObject.array(key: String): JsonArray? = this[key] as? JsonArray
