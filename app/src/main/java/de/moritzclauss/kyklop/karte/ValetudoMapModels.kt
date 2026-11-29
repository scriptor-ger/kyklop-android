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
    /** Copy of the map without the segment layers of the given segment IDs. */
    fun hidingSegments(segmentIDs: Set<String>): ValetudoMap {
        if (segmentIDs.isEmpty()) return this
        return copy(
            layers = layers.filter { layer ->
                val segmentID = layer.metaData.segmentId
                layer.type != "segment" || segmentID == null || segmentID !in segmentIDs
            },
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
