// Editable map objects: virtual walls, no-go and no-mop areas, and annotations such as thresholds, curtains
// and ramps. Objects are kept in map pixels and only converted to Valetudo coordinates (centimeters) when
// saving.
// iOS counterpart: Karte/MapObjects.swift.

package de.moritzclauss.kyklop.karte

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import de.moritzclauss.kyklop.R
import de.moritzclauss.kyklop.main.CleaningZonePoints
import de.moritzclauss.kyklop.main.MapCoordinate
import java.util.UUID
import kotlin.math.roundToLong

/** Line with two end points in map pixels, e.g. the dividing line when splitting a room. */
data class MapLine(val start: Offset, val end: Offset) {
    val points: List<Offset> get() = listOf(start, end)

    /** Moves both end points by [delta]. */
    fun offsetBy(delta: Offset) = MapLine(start + delta, end + delta)
}

/** Corners clockwise from the top left; the index is used by handle gestures. */
fun Rect.corners(): List<Offset> = listOf(topLeft, topRight, bottomRight, bottomLeft)

/** Layer edited in the map editor. */
enum class MapEditingLayer(@StringRes val title: Int) {
    Rooms(R.string.rooms_title),
    Restrictions(R.string.map_editor_restrictions),
    Annotations(R.string.map_editor_annotations),
    ;

    /** Object kinds that belong to this layer. */
    val objectKinds: List<MapObjectKind>
        get() = when (this) {
            Rooms -> emptyList()
            Restrictions -> listOf(MapObjectKind.VirtualWall, MapObjectKind.NoGoArea, MapObjectKind.NoMopArea)
            Annotations -> listOf(MapObjectKind.Threshold, MapObjectKind.Curtain, MapObjectKind.Ramp)
        }
}

/** Kind of map object. The raw value is the entity type in the Valetudo map. */
enum class MapObjectKind(val rawValue: String, @StringRes val title: Int, @DrawableRes val icon: Int) {
    VirtualWall("virtual_wall", R.string.map_editor_wall, R.drawable.ic_horizontal_rule),
    NoGoArea("no_go_area", R.string.map_editor_noGo, R.drawable.ic_block),
    NoMopArea("no_mop_area", R.string.map_editor_noMop, R.drawable.ic_format_color_reset),
    Threshold("threshold", R.string.map_editor_threshold, R.drawable.ic_door_open),
    Curtain("curtain", R.string.map_editor_curtain, R.drawable.ic_curtains),
    Ramp("ramp", R.string.map_editor_ramp, R.drawable.ic_north_east),
    ;

    /** Whether the object is drawn and edited as a line instead of an area. */
    val isLine: Boolean get() = this == VirtualWall || this == Threshold || this == Curtain

    /** Zone type in `CombinedVirtualRestrictionsCapability`; only for areas. */
    val restrictedZoneType: String?
        get() = when (this) {
            NoGoArea -> "regular"
            NoMopArea -> "mop"
            else -> null
        }

    companion object {
        /** Kind for a Valetudo entity type; `null` for unknown types. */
        fun fromRawValue(value: String) = entries.firstOrNull { it.rawValue == value }
    }
}

/** A map object in map pixels. Lines have two end points, areas are axis-aligned rectangles. */
data class MapEditableObject(
    val kind: MapObjectKind,
    val shape: Shape,
    val id: UUID = UUID.randomUUID(),
) {
    /** Geometry of an object: a line or an axis-aligned rectangle. */
    sealed interface Shape {
        data class Line(val line: MapLine) : Shape
        data class Area(val rect: Rect) : Shape
    }

    /** Outline used for drawing and hit testing. */
    val points: List<Offset>
        get() = when (shape) {
            is Shape.Line -> shape.line.points
            is Shape.Area -> shape.rect.corners()
        }

    /** Moves the object by [delta] map pixels. */
    fun offsetBy(delta: Offset): MapEditableObject = copy(
        shape = when (shape) {
            is Shape.Line -> Shape.Line(shape.line.offsetBy(delta))
            is Shape.Area -> Shape.Area(shape.rect.translate(delta))
        },
    )
}

/**
 * Unsaved state of a layer's objects. It is only sent to Valetudo on save, because Valetudo accepts
 * restrictions and annotations only as a complete set.
 */
data class MapObjectDraft(
    val layer: MapEditingLayer,
    /** State as loaded from the map, used to detect changes. */
    val original: List<MapEditableObject>,
    val objects: List<MapEditableObject>,
    /** Annotations of kinds the editor does not handle; they are saved back unchanged so nothing is lost. */
    val preservedAnnotations: List<ValetudoMapAnnotation>,
) {
    /** Whether the draft differs from the loaded state. */
    val hasChanges: Boolean get() = objects != original

    /** Whether the map contains the same objects in content, regardless of their IDs. */
    fun matchesContent(other: MapObjectDraft): Boolean =
        original.map { it.kind } == other.original.map { it.kind } &&
            original.map { it.shape } == other.original.map { it.shape } &&
            preservedAnnotations == other.preservedAnnotations

    /**
     * Adopts the saved objects as the new baseline. Coordinates are rounded to whole centimeters so they
     * match the map Valetudo delivers afterwards.
     */
    fun committed(pixelSize: Double): MapObjectDraft {
        fun snapped(point: Offset): Offset {
            val coordinate = coordinate(point, pixelSize)
            return Offset((coordinate.x / pixelSize).toFloat(), (coordinate.y / pixelSize).toFloat())
        }
        val snappedObjects = objects.map { item ->
            item.copy(
                shape = when (val shape = item.shape) {
                    is MapEditableObject.Shape.Line -> MapEditableObject.Shape.Line(MapLine(snapped(shape.line.start), snapped(shape.line.end)))
                    is MapEditableObject.Shape.Area -> MapEditableObject.Shape.Area(Rect(snapped(shape.rect.topLeft), snapped(shape.rect.bottomRight)))
                },
            )
        }
        return copy(original = snappedObjects, objects = snappedObjects)
    }

    /** Walls and zones of this draft in centimeters, ready for `setVirtualRestrictions`. */
    fun virtualRestrictions(pixelSize: Double): ValetudoVirtualRestrictions {
        val walls = mutableListOf<ValetudoVirtualWall>()
        val zones = mutableListOf<ValetudoRestrictedZone>()
        for (item in objects) {
            when (val shape = item.shape) {
                is MapEditableObject.Shape.Line -> if (item.kind == MapObjectKind.VirtualWall) {
                    walls += ValetudoVirtualWall(
                        ValetudoLinePoints(coordinate(shape.line.start, pixelSize), coordinate(shape.line.end, pixelSize)),
                    )
                }
                is MapEditableObject.Shape.Area -> {
                    val type = item.kind.restrictedZoneType ?: continue
                    val corners = shape.rect.corners().map { coordinate(it, pixelSize) }
                    zones += ValetudoRestrictedZone(CleaningZonePoints(corners[0], corners[1], corners[2], corners[3]), type)
                }
            }
        }
        return ValetudoVirtualRestrictions(walls, zones)
    }

    /** Edited annotations plus the preserved ones, in centimeters. */
    fun annotations(pixelSize: Double): List<ValetudoMapAnnotation> =
        objects.map { item -> ValetudoMapAnnotation(item.kind.rawValue, item.points.map { coordinate(it, pixelSize) }) } +
            preservedAnnotations

    companion object {
        /** Builds the draft of a layer from the map's entities. */
        fun from(layer: MapEditingLayer, map: ValetudoMap, supportedAnnotationTypes: List<String>): MapObjectDraft {
            val pixelSize = if (map.pixelSize > 0) map.pixelSize else 5.0
            val kinds = layer.objectKinds.map { it.rawValue }.toSet()
            val objects = mutableListOf<MapEditableObject>()
            val preserved = mutableListOf<ValetudoMapAnnotation>()

            for (entity in map.entities) {
                val pairs = (0 until entity.points.size - 1 step 2)
                val points = pairs.map { Offset((entity.points[it] / pixelSize).toFloat(), (entity.points[it + 1] / pixelSize).toFloat()) }
                val kind = MapObjectKind.fromRawValue(entity.type)
                if (entity.type in kinds && kind != null) {
                    if (kind.isLine && points.size >= 2) {
                        objects += MapEditableObject(kind, MapEditableObject.Shape.Line(MapLine(points[0], points[1])))
                    } else if (!kind.isLine && points.size >= 3) {
                        objects += MapEditableObject(kind, MapEditableObject.Shape.Area(boundingRect(points)))
                    }
                } else if (layer == MapEditingLayer.Annotations && entity.type in supportedAnnotationTypes) {
                    preserved += ValetudoMapAnnotation(entity.type, pairs.map { MapCoordinate(entity.points[it], entity.points[it + 1]) })
                }
            }
            return MapObjectDraft(layer, objects, objects, preserved)
        }

        /** Converts map pixels to whole centimeters. */
        private fun coordinate(point: Offset, pixelSize: Double) =
            MapCoordinate((point.x * pixelSize).roundToLong().toDouble(), (point.y * pixelSize).roundToLong().toDouble())

        /** Axis-aligned rectangle enclosing the points. */
        private fun boundingRect(points: List<Offset>) =
            Rect(points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x }, points.maxOf { it.y })
    }
}
