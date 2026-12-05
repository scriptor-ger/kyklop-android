// Prepares a Valetudo map once for drawing. The drawing order follows the Valetudo renderer.
// iOS counterpart: Karte/MapScene.swift.

package de.moritzclauss.kyklop.karte

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import de.moritzclauss.kyklop.main.SegmentSymbol
import de.moritzclauss.kyklop.ui.theme.StatusColors
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Color palette of the map. Rooms are neutral; color only carries meaning: accent for selection and activity,
 * red for restrictions. Unlike iOS (Apple system colors), Android derives the colors from the Material color
 * scheme so the map matches the rest of the app.
 */
@Immutable
data class MapPalette(
    val background: Color,
    /** Detected floor that does not belong to any room. */
    val floor: Color,
    val wall: Color,
    val room: Color,
    val selectedRoom: Color,
    val hiddenRoom: Color,
    val accent: Color,
    val red: Color,
    val orange: Color,
    val gray: Color,
    /** Cleaning path. */
    val path: Color,
    /** Fill of the charging station. */
    val badge: Color,
    /** Tint for carpets: darkens in light mode, lightens in dark mode. */
    val tint: Color,
    /** Target point; green as in iOS. */
    val target: Color,
) {
    /** Fill color of a room; hidden takes precedence over selected. */
    fun roomFill(isSelected: Boolean, isHidden: Boolean): Color = when {
        isHidden -> hiddenRoom
        isSelected -> selectedRoom
        else -> room
    }

    companion object {
        /** Derives the palette from the Material color scheme and the app's status colors. */
        fun from(colors: ColorScheme, status: StatusColors, isDark: Boolean): MapPalette {
            val room = if (isDark) colors.surfaceContainerHigh else colors.surfaceContainerLowest
            return MapPalette(
                background = colors.surfaceContainer,
                floor = if (isDark) colors.surfaceContainerLow else colors.surfaceContainerHighest,
                wall = colors.outline,
                room = room,
                selectedRoom = lerp(room, colors.primary, if (isDark) 0.55f else 0.4f),
                hiddenRoom = if (isDark) colors.surfaceContainer else colors.surfaceContainerLow,
                accent = colors.primary,
                red = colors.error,
                orange = status.warning,
                gray = colors.outline,
                path = colors.primary,
                badge = Color.Black,
                tint = if (isDark) Color.White else Color.Black,
                target = status.okay,
            )
        }
    }
}

/**
 * Draw-ready representation of a Valetudo map in map pixels. One map pixel equals `pixelSize` centimeters;
 * entities are converted while building.
 */
class MapScene private constructor(
    /** Identity of the underlying map; changes with every map update. */
    val key: String,
    val pixelSize: Double,
    /** Occupied area of the map in map pixels. */
    val bounds: Rect,
    /** Rooms in drawing order. */
    val segments: List<Segment>,
    /** Cleaning paths driven so far. */
    val paths: List<List<Offset>>,
    /** Path the robot plans to drive next. */
    val predictedPaths: List<List<Offset>>,
    /** Polygon entities such as restricted zones, carpets or ramps. */
    val areas: List<Area>,
    /** Line entities such as virtual walls, thresholds or curtains. */
    val lines: List<Line>,
    /** Point entities other than robot, charger and obstacles, e.g. the go-to target. */
    val markers: List<Marker>,
    val obstacles: List<Obstacle>,
    val robot: Marker?,
    val charger: Marker?,
    /** Map pixel of the top-left corner of the rasterized area. */
    private val originX: Int,
    private val originY: Int,
    /** Size of the rasterized area in map pixels. */
    val width: Int,
    val height: Int,
    /** Per pixel: 0 empty, 1 floor, 2 wall, from 3 on the index in [segments] plus 3. */
    private val cells: IntArray,
) {
    /** A room (Valetudo segment). */
    data class Segment(
        val id: String,
        val name: String?,
        /** Room symbol name shared with iOS, e.g. `sofa.fill`. */
        val symbolName: String,
        /** Floor material as reported by Valetudo, e.g. `tile`, `wood_vertical` or `carpet`. */
        val material: String?,
        val centroid: Offset,
    )

    /** Obstacle detected by the robot. [imageID] refers to its photo, if one exists. */
    data class Obstacle(
        val id: Int,
        val imageID: String?,
        val label: String?,
        val confidence: Double?,
        val position: Offset,
    )

    /** Polygon entity such as a restricted zone, carpet or ramp. */
    data class Area(val type: String, val points: List<Offset>)
    /** Line entity such as a virtual wall, threshold or curtain. */
    data class Line(val type: String, val points: List<Offset>)
    /** Point entity with an orientation in degrees, such as the robot or the charger. */
    data class Marker(val type: String, val position: Offset, val angle: Double)

    /** Returns the segment under a point given in map pixels. */
    fun segmentID(point: Offset): String? {
        if (!point.x.isFinite() || !point.y.isFinite()) return null
        val x = floor(point.x).toInt() - originX
        val y = floor(point.y).toInt() - originY
        if (x < 0 || y < 0 || x >= width || y >= height) return null
        val cell = cells[y * width + x]
        if (cell < FIRST_SEGMENT_CELL) return null
        return segments[cell - FIRST_SEGMENT_CELL].id
    }

    /**
     * Rasterizes floor, walls and segments into ARGB pixels. Rooms are neutral, selected ones get the accent
     * color, hidden ones recede. A narrow gap in the background color separates neighboring rooms; the floor
     * material appears as a very subtle pattern.
     */
    fun makePixels(palette: MapPalette, selectedSegmentIDs: Set<String>, hiddenSegmentIDs: Set<String> = emptySet()): IntArray {
        val segmentColors = segments.map { palette.roomFill(it.id in selectedSegmentIDs, it.id in hiddenSegmentIDs) }
        val segmentArgb = segmentColors.map { it.toArgb() }
        val patternArgb = segmentColors.map { lerp(it, palette.wall, 0.06f).toArgb() }
        // Carpets are tinted opaquely so neither the floor pattern nor the untinted room color shows through.
        val carpetArgb = segmentColors.map { lerp(it, palette.tint, 0.2f).toArgb() }
        val patterns = segments.map { FloorPattern.from(it.material) }
        val carpetMask = makeCarpetMask()
        val floor = palette.floor.toArgb()
        val wall = palette.wall.toArgb()
        val background = palette.background.toArgb()

        val pixels = IntArray(width * height)
        for (index in cells.indices) {
            val cell = cells[index]
            pixels[index] = when (cell) {
                EMPTY_CELL -> 0
                FLOOR_CELL -> floor
                WALL_CELL -> wall
                else -> {
                    val column = index % width
                    val row = index / width
                    val segmentIndex = cell - FIRST_SEGMENT_CELL
                    when {
                        isRoomBoundary(cell, column, row) -> background
                        carpetMask?.get(index) == true -> carpetArgb[segmentIndex]
                        patterns[segmentIndex].marks(column + originX, row + originY) -> patternArgb[segmentIndex]
                        else -> segmentArgb[segmentIndex]
                    }
                }
            }
        }
        return pixels
    }

    /** Marks all pixels whose center lies inside a carpet area; `null` if the map has no carpets. */
    private fun makeCarpetMask(): BooleanArray? {
        val carpets = areas.filter { it.type == "carpet" }
        if (carpets.isEmpty()) return null
        val mask = BooleanArray(width * height)
        for (carpet in carpets) {
            val minColumn = maxOf(0, floor(carpet.points.minOf { it.x }).toInt() - originX)
            val maxColumn = minOf(width - 1, ceil(carpet.points.maxOf { it.x }).toInt() - originX)
            val minRow = maxOf(0, floor(carpet.points.minOf { it.y }).toInt() - originY)
            val maxRow = minOf(height - 1, ceil(carpet.points.maxOf { it.y }).toInt() - originY)
            if (minColumn > maxColumn || minRow > maxRow) continue
            for (row in minRow..maxRow) {
                for (column in minColumn..maxColumn) {
                    val center = Offset(column + originX + 0.5f, row + originY + 0.5f)
                    if (polygonContains(carpet.points, center)) mask[row * width + column] = true
                }
            }
        }
        return mask
    }

    /**
     * A room pixel lies on the gap if another room starts to its left or above it. This leaves exactly one
     * row of pixels between two rooms.
     */
    private fun isRoomBoundary(cell: Int, column: Int, row: Int): Boolean {
        fun isOtherRoom(other: Int) = other >= FIRST_SEGMENT_CELL && other != cell
        if (column > 0 && isOtherRoom(cells[row * width + column - 1])) return true
        if (row > 0 && isOtherRoom(cells[(row - 1) * width + column])) return true
        return false
    }

    /**
     * Floor material pattern in map pixels (one pixel is usually 5 cm). Coordinates are absolute so the
     * pattern stays continuous across room borders.
     */
    private enum class FloorPattern {
        None, Tile, WoodHorizontal, WoodVertical, Carpet;

        /** Whether the pixel at absolute map coordinates is part of the pattern. */
        fun marks(x: Int, y: Int): Boolean = when (this) {
            None -> false
            // Grout lines every 30 cm.
            Tile -> x % 6 == 0 || y % 6 == 0
            // Planks 20 cm wide.
            WoodHorizontal -> y % 4 == 0
            WoodVertical -> x % 4 == 0
            // Fine dots suggesting pile.
            Carpet -> x % 2 == 0 && y % 2 == 0
        }

        companion object {
            fun from(material: String?) = when (material) {
                "tile" -> Tile
                "wood", "wood_horizontal" -> WoodHorizontal
                "wood_vertical" -> WoodVertical
                "carpet", "carpet_low", "carpet_high" -> Carpet
                else -> None
            }
        }
    }

    companion object {
        private const val EMPTY_CELL = 0
        private const val FLOOR_CELL = 1
        private const val WALL_CELL = 2
        private const val FIRST_SEGMENT_CELL = 3

        /**
         * Largest magnitude for coordinates and run lengths. Real maps stay far below it; the limit keeps all
         * subsequent arithmetic free of overflows.
         */
        internal const val MAX_PIXEL_VALUE = 1_000_000

        /** Center of mass of a room in map pixels, without building the whole scene. */
        fun segmentCentroid(id: String, map: ValetudoMap): Offset? {
            val layer = map.layers.firstOrNull { it.type == "segment" && it.metaData.segmentId == id } ?: return null
            val centroid = CentroidSum()
            forEachRun(layer.compressedPixels) { startX, y, runLength -> centroid.add(startX, y, runLength) }
            return centroid.point
        }

        /**
         * Yields the valid runs from `compressedPixels` as (x, y, length). Implausible values from a faulty
         * or manipulated robot are skipped.
         */
        internal inline fun forEachRun(pixels: IntArray, body: (startX: Int, y: Int, runLength: Int) -> Unit) {
            var index = 0
            while (index + 2 < pixels.size) {
                val startX = pixels[index]
                val y = pixels[index + 1]
                val runLength = pixels[index + 2]
                index += 3
                if (runLength <= 0 || runLength > MAX_PIXEL_VALUE) continue
                if (startX !in -MAX_PIXEL_VALUE..MAX_PIXEL_VALUE || y !in -MAX_PIXEL_VALUE..MAX_PIXEL_VALUE) continue
                body(startX, y, runLength)
            }
        }

        /** Identity for `key`: Valetudo's `nonce` if present, otherwise a hash of layers and entities. */
        fun renderKey(map: ValetudoMap): String {
            map.metaData.nonce?.takeIf { it.isNotEmpty() }?.let { return it }
            var hash = 17
            for (layer in map.layers) hash = 31 * hash + layer.id.hashCode()
            // Include positions so the robot and its path also move along without a `nonce`.
            for (entity in map.entities) hash = 31 * hash + entity.id.hashCode()
            return hash.toString()
        }

        /**
         * Builds the scene; [segmentSymbols] contains manually chosen room symbols keyed by segment ID.
         * Returns `null` for a map without pixels.
         */
        fun build(map: ValetudoMap, segmentSymbols: Map<String, String> = emptyMap()): MapScene? {
            var minX = Int.MAX_VALUE
            var minY = Int.MAX_VALUE
            var maxX = Int.MIN_VALUE
            var maxY = Int.MIN_VALUE
            for (layer in map.layers) {
                forEachRun(layer.compressedPixels) { startX, y, runLength ->
                    minX = minOf(minX, startX)
                    maxX = maxOf(maxX, startX + runLength - 1)
                    minY = minOf(minY, y)
                    maxY = maxOf(maxY, y)
                }
            }
            if (minX > maxX || minY > maxY) return null

            val width = maxX - minX + 1
            val height = maxY - minY + 1
            if (width.toLong() * height > 16_000_000) return null

            val cells = IntArray(width * height)
            val segments = mutableListOf<Segment>()

            val orderedLayers = map.layers.sortedBy { layerOrder(it.type) }
            for (layer in orderedLayers) {
                val cellValue = when (layer.type) {
                    "floor" -> FLOOR_CELL
                    "wall" -> WALL_CELL
                    "segment" -> {
                        val segmentID = layer.metaData.segmentId ?: continue
                        segments += Segment(
                            id = segmentID,
                            name = layer.metaData.name,
                            symbolName = SegmentSymbol.systemName(layer.metaData.name, segmentSymbols[segmentID]),
                            material = layer.metaData.material,
                            centroid = Offset.Zero,
                        )
                        FIRST_SEGMENT_CELL + segments.size - 1
                    }
                    else -> continue
                }

                val centroid = CentroidSum()
                forEachRun(layer.compressedPixels) { startX, y, runLength ->
                    val rowOffset = (y - minY) * width - minX
                    for (x in startX until startX + runLength) cells[rowOffset + x] = cellValue
                    centroid.add(startX, y, runLength)
                }

                val point = centroid.point
                if (cellValue >= FIRST_SEGMENT_CELL && point != null) {
                    segments[segments.lastIndex] = segments.last().copy(centroid = point)
                }
            }

            val pixelSize = if (map.pixelSize > 0) map.pixelSize else 5.0
            fun points(entity: MapEntity): List<Offset> =
                (0 until entity.points.size - 1 step 2).map {
                    Offset((entity.points[it] / pixelSize).toFloat(), (entity.points[it + 1] / pixelSize).toFloat())
                }

            val paths = mutableListOf<List<Offset>>()
            val predictedPaths = mutableListOf<List<Offset>>()
            val areas = mutableListOf<Area>()
            val lines = mutableListOf<Line>()
            val markers = mutableListOf<Marker>()
            val obstacles = mutableListOf<Obstacle>()
            var robot: Marker? = null
            var charger: Marker? = null

            for (entity in map.entities) {
                val entityPoints = points(entity)
                val angle = entity.metaData?.angle ?: 0.0
                when (entity.type) {
                    "path" -> paths += entityPoints
                    "predicted_path" -> predictedPaths += entityPoints
                    "robot_position" -> entityPoints.firstOrNull()?.let { robot = Marker(entity.type, it, angle) }
                    "charger_location" -> entityPoints.firstOrNull()?.let { charger = Marker(entity.type, it, angle) }
                    "no_go_area", "no_mop_area", "active_zone", "carpet", "ramp" ->
                        if (entityPoints.size >= 3) areas += Area(entity.type, entityPoints)
                    "virtual_wall", "threshold", "curtain" ->
                        if (entityPoints.size >= 2) lines += Line(entity.type, entityPoints)
                    "go_to_target" -> entityPoints.firstOrNull()?.let { markers += Marker(entity.type, it, 0.0) }
                    "obstacle" -> entityPoints.firstOrNull()?.let {
                        obstacles += Obstacle(
                            id = obstacles.size,
                            imageID = entity.metaData?.id,
                            label = entity.metaData?.label,
                            confidence = entity.metaData?.confidence,
                            position = it,
                        )
                    }
                }
            }

            return MapScene(
                key = renderKey(map),
                pixelSize = pixelSize,
                bounds = Rect(minX.toFloat(), minY.toFloat(), (minX + width).toFloat(), (minY + height).toFloat()),
                segments = segments,
                paths = paths,
                predictedPaths = predictedPaths,
                areas = areas,
                lines = lines,
                markers = markers,
                obstacles = obstacles,
                robot = robot,
                charger = charger,
                originX = minX,
                originY = minY,
                width = width,
                height = height,
                cells = cells,
            )
        }

        /** Drawing order of layer types: floor below segments, walls on top. */
        private fun layerOrder(type: String) = when (type) {
            "floor" -> 0
            "segment" -> 1
            "wall" -> 2
            else -> -1
        }
    }
}

/** Point-in-polygon test using ray casting. */
internal fun polygonContains(polygon: List<Offset>, point: Offset): Boolean {
    var inside = false
    var j = polygon.lastIndex
    for (i in polygon.indices) {
        val a = polygon[i]
        val b = polygon[j]
        if ((a.y > point.y) != (b.y > point.y) && point.x < (b.x - a.x) * (point.y - a.y) / (b.y - a.y) + a.x) {
            inside = !inside
        }
        j = i
    }
    return inside
}

/** Center of mass of a room's pixels. Sums are stored as Double so that many runs cannot overflow them. */
private class CentroidSum {
    private var sumX = 0.0
    private var sumY = 0.0
    private var count = 0.0

    fun add(startX: Int, y: Int, runLength: Int) {
        val length = runLength.toDouble()
        sumX += length * startX + length * (length - 1) / 2
        sumY += length * y
        count += length
    }

    val point: Offset?
        get() = if (count > 0) Offset((sumX / count + 0.5).toFloat(), (sumY / count + 0.5).toFloat()) else null
}
