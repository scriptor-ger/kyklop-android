// Draws the map into a Compose canvas, without any gestures. Areas and lines are drawn in map space (rotated
// and zoomed with the map); symbols, labels, handles, charger and robot in screen space so they stay upright
// and easy to grab.
// iOS counterpart: Karte/MapCanvas.swift.

package de.moritzclauss.kyklop.karte

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import de.moritzclauss.kyklop.R
import de.moritzclauss.kyklop.main.SegmentSymbol
import java.util.UUID
import kotlin.math.PI
import kotlin.math.floor

/** Symbols drawn on the map. Loaded once per composition. */
@Immutable
class MapCanvasIcons(
    /** Room symbols keyed by symbol name. */
    val segmentSymbols: Map<String, Painter>,
    val hidden: Painter,
    val bolt: Painter,
    val camera: Painter,
    val exclamation: Painter,
)

/** Loads the map symbols from the drawable resources. */
@Composable
fun rememberMapCanvasIcons(): MapCanvasIcons {
    val symbols = SegmentSymbol.choices.associateWith { painterResource(SegmentSymbol.drawable(it)) }
    return MapCanvasIcons(
        segmentSymbols = symbols,
        hidden = painterResource(R.drawable.ic_visibility_off),
        bolt = painterResource(R.drawable.ic_bolt_fill1),
        camera = painterResource(R.drawable.ic_photo_camera_fill1),
        exclamation = painterResource(R.drawable.ic_priority_high),
    )
}

/** Everything the map draws, without the camera. */
@Immutable
data class MapCanvasContent(
    /** Prepared scene with all drawable map elements. */
    val scene: MapScene,
    /** Map pixels (floor, walls, rooms) rasterized into a bitmap; `null` while it is still being built. */
    val image: ImageBitmap?,
    val palette: MapPalette,
    /** Rooms selected for cleaning; highlighted in the map image. */
    val selectedSegmentIDs: Set<String>,
    /** Rooms hidden in the app; dimmed and labeled with a hidden symbol. */
    val hiddenSegmentIDs: Set<String>,
    /** Draws the robot at twice its size. */
    val enlargesRobot: Boolean,
    val showsRoomSymbols: Boolean,
    val showsRoomNames: Boolean,
    /** Shows the cleaning path and obstacles. */
    val showsActivity: Boolean = true,
    /** Draft of a cleaning zone in map pixels, with handles at the corners. */
    val zone: Rect? = null,
    /** Draft of a target point in map pixels. */
    val target: Offset? = null,
    /** Draft of a dividing line in map pixels, with handles at the ends. */
    val splitLine: MapLine? = null,
    /** Editable restrictions or annotations; when drawing, they replace entities of the same kind. */
    val editableObjects: List<MapEditableObject> = emptyList(),
    /** Map entity types replaced by [editableObjects]. */
    val editedObjectTypes: Set<String> = emptySet(),
    /** ID of the selected editable object, drawn with a frame. */
    val selectedObjectID: UUID? = null,
)

/** Handle radius in dp. */
const val MAP_HANDLE_RADIUS = 9f

/** Radius of an obstacle marker in dp; also the basis for its hit area. */
const val MAP_OBSTACLE_RADIUS = 11f

/** From this on-screen size of one meter in dp, obstacles are drawn as badges. */
private const val OBSTACLE_BADGE_METER_SIZE = 80f

/**
 * Draws the complete map for the given camera: image and areas in map space, then all screen-space elements.
 */
fun DrawScope.drawMap(
    content: MapCanvasContent,
    camera: MapCamera,
    icons: MapCanvasIcons,
    textMeasurer: TextMeasurer,
) {
    val scene = content.scene
    // Line widths are specified in dp and converted to map pixels.
    val unit = density / maxOf(camera.scale, 0.0001f)

    withTransform({
        translate(size.width / 2, size.height / 2)
        rotate(camera.rotation * 180 / PI.toFloat(), pivot = Offset.Zero)
        scale(camera.scale, camera.scale, pivot = Offset.Zero)
        translate(-camera.center.x, -camera.center.y)
    }) {
        content.image?.let { image ->
            drawImage(
                image,
                dstOffset = IntOffset(scene.bounds.left.toInt(), scene.bounds.top.toInt()),
                dstSize = IntSize(scene.width, scene.height),
                filterQuality = FilterQuality.None,
            )
        }
        if (content.showsActivity) drawPaths(scene, content.palette, unit)
        for (area in scene.areas) {
            if (area.type !in content.editedObjectTypes) drawArea(area.type, area.points, content.palette, unit)
        }
        for (line in scene.lines) {
            if (line.type !in content.editedObjectTypes) drawMapLine(line.type, line.points, content.palette, unit)
        }
        drawEditableObjectShapes(content, unit)
        drawDraftShapes(content, unit)
    }

    // Converts a map point to the current screen position.
    fun screen(point: Offset) = camera.screenPoint(point, size)

    drawCharger(scene, camera, content.palette, icons, ::screen)
    drawMarkers(scene, content.palette, ::screen)
    if (content.showsActivity) drawObstacles(scene, camera, content.palette, icons, ::screen)
    drawHandlesAndTarget(content, ::screen)
    drawLabels(content, icons, textMeasurer, ::screen)
    // The robot is drawn on top of everything else.
    drawRobot(content, camera, ::screen)
}

/** Path through the given points, optionally closed. */
private fun polyline(points: List<Offset>, closed: Boolean = false): Path = Path().apply {
    val first = points.firstOrNull() ?: return@apply
    moveTo(first.x, first.y)
    points.drop(1).forEach { lineTo(it.x, it.y) }
    if (closed) close()
}

/** Dash pattern with the given on and off lengths. */
private fun dash(on: Float, off: Float) = PathEffect.dashPathEffect(floatArrayOf(on, off))

/** Cleaning path as a solid line and the predicted path as a dashed line. */
private fun DrawScope.drawPaths(scene: MapScene, palette: MapPalette, unit: Float) {
    for (points in scene.paths) {
        drawPath(polyline(points), palette.path, style = Stroke(1.2f * unit, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    for (points in scene.predictedPaths) {
        drawPath(
            polyline(points),
            palette.accent.copy(alpha = 0.8f),
            style = Stroke(1.5f * unit, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = dash(5 * unit, 4 * unit)),
        )
    }
}

/** Restrictions are red and hatched, active zones use the accent color, everything else is neutral gray. */
private fun DrawScope.drawArea(type: String, points: List<Offset>, palette: MapPalette, unit: Float) {
    val path = polyline(points, closed = true)
    when (type) {
        "no_go_area" -> {
            drawPath(path, palette.red.copy(alpha = 0.06f))
            hatch(path, points, palette.red.copy(alpha = 0.35f), 7 * unit, ascending = true, lineWidth = unit)
            drawPath(path, palette.red.copy(alpha = 0.75f), style = Stroke(1.5f * unit, join = StrokeJoin.Round))
        }
        "no_mop_area" -> {
            drawPath(path, palette.red.copy(alpha = 0.04f))
            hatch(path, points, palette.red.copy(alpha = 0.25f), 10 * unit, ascending = false, lineWidth = unit)
            drawPath(path, palette.red.copy(alpha = 0.6f), style = Stroke(1.5f * unit, join = StrokeJoin.Round, pathEffect = dash(4 * unit, 3 * unit)))
        }
        "active_zone" -> {
            drawPath(path, palette.accent.copy(alpha = 0.15f))
            drawPath(path, palette.accent.copy(alpha = 0.8f), style = Stroke(1.5f * unit, join = StrokeJoin.Round))
        }
        // Carpets are already rasterized opaquely into the map image.
        "carpet" -> Unit
        else -> {
            drawPath(path, palette.gray.copy(alpha = 0.08f))
            drawPath(path, palette.gray.copy(alpha = 0.6f), style = Stroke(1.5f * unit, join = StrokeJoin.Round, pathEffect = dash(4 * unit, 3 * unit)))
        }
    }
}

/**
 * Hatches an area with diagonal lines. The lines are aligned to absolute map coordinates so the pattern does
 * not jump when an area is moved.
 */
private fun DrawScope.hatch(
    path: Path,
    points: List<Offset>,
    color: Color,
    spacing: Float,
    ascending: Boolean,
    lineWidth: Float,
) {
    val rect = Rect(points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x }, points.maxOf { it.y })
    if (rect.isEmpty || spacing <= 0) return
    // Limits the number of lines at high zoom.
    val step = maxOf(spacing, (rect.width + rect.height) / 400)
    val lines = Path()
    var x = floor((rect.left - rect.height) / step) * step
    while (x <= rect.right) {
        if (ascending) {
            lines.moveTo(x, rect.bottom)
            lines.lineTo(x + rect.height, rect.top)
        } else {
            lines.moveTo(x, rect.top)
            lines.lineTo(x + rect.height, rect.bottom)
        }
        x += step
    }
    clipPath(path) { drawPath(lines, color, style = Stroke(lineWidth)) }
}

/** Virtual walls and annotation lines in the map's colors. */
private fun DrawScope.drawMapLine(type: String, points: List<Offset>, palette: MapPalette, unit: Float) {
    val (color, stroke) = when (type) {
        "virtual_wall" -> palette.red.copy(alpha = 0.8f) to Stroke(4 * unit, cap = StrokeCap.Round)
        "threshold" -> palette.gray.copy(alpha = 0.8f) to Stroke(4 * unit, cap = StrokeCap.Round)
        else -> palette.gray.copy(alpha = 0.8f) to Stroke(3 * unit, cap = StrokeCap.Round, pathEffect = dash(4 * unit, 4 * unit))
    }
    drawPath(polyline(points), color, style = stroke)
}

/** Draws the editable objects in the map's style; the selected one gets a frame. */
private fun DrawScope.drawEditableObjectShapes(content: MapCanvasContent, unit: Float) {
    for (item in content.editableObjects) {
        when (item.shape) {
            is MapEditableObject.Shape.Line -> drawMapLine(item.kind.rawValue, item.points, content.palette, unit)
            is MapEditableObject.Shape.Area -> drawArea(item.kind.rawValue, item.points, content.palette, unit)
        }
    }
    val selected = content.editableObjects.firstOrNull { it.id == content.selectedObjectID } ?: return
    if (selected.shape is MapEditableObject.Shape.Area) {
        drawPath(
            polyline(selected.points, closed = true),
            content.palette.accent.copy(alpha = 0.9f),
            style = Stroke(2 * unit, join = StrokeJoin.Round, pathEffect = dash(4 * unit, 3 * unit)),
        )
    }
}

/** Drafts for zone and split line in the accent color. */
private fun DrawScope.drawDraftShapes(content: MapCanvasContent, unit: Float) {
    content.zone?.let { zone ->
        val path = polyline(zone.corners(), closed = true)
        drawPath(path, content.palette.accent.copy(alpha = 0.18f))
        drawPath(path, content.palette.accent.copy(alpha = 0.9f), style = Stroke(2 * unit, join = StrokeJoin.Round, pathEffect = dash(4 * unit, 3 * unit)))
    }
    content.splitLine?.let { line ->
        drawPath(polyline(line.points), Color.White, style = Stroke(5 * unit, cap = StrokeCap.Round))
        drawPath(polyline(line.points), content.palette.accent, style = Stroke(2 * unit, cap = StrokeCap.Round, pathEffect = dash(4 * unit, 3 * unit)))
    }
}

/** Handles for zone, split line and the selected object, plus the target point, at screen size. */
private fun DrawScope.drawHandlesAndTarget(content: MapCanvasContent, screen: (Offset) -> Offset) {
    val handles = buildList {
        content.zone?.let { addAll(it.corners()) }
        content.splitLine?.let { addAll(it.points) }
        content.editableObjects.firstOrNull { it.id == content.selectedObjectID }?.let { addAll(it.points) }
    }
    val radius = MAP_HANDLE_RADIUS * density
    for (point in handles) {
        val center = screen(point)
        drawCircle(Color.White, radius, center)
        drawCircle(content.palette.accent, radius, center, style = Stroke(3 * density))
    }
    content.target?.let { target ->
        val center = screen(target)
        drawCircle(content.palette.target, 9 * density, center)
        drawCircle(Color.White, 9 * density, center, style = Stroke(2.5f * density))
    }
}

/** Go-to target and other markers at screen size. */
private fun DrawScope.drawMarkers(scene: MapScene, palette: MapPalette, screen: (Offset) -> Offset) {
    for (marker in scene.markers) {
        val isTarget = marker.type == "go_to_target"
        val radius = (if (isTarget) 8 else 6) * density
        val center = screen(marker.position)
        drawCircle(if (isTarget) palette.target else palette.gray, radius, center)
        drawCircle(Color.White, radius, center, style = Stroke(2 * density))
    }
}

/**
 * Obstacles keep their screen size. Zoomed out they are small orange dots; only when zoomed in does an orange
 * badge appear, with a camera symbol if a photo exists.
 */
private fun DrawScope.drawObstacles(
    scene: MapScene,
    camera: MapCamera,
    palette: MapPalette,
    icons: MapCanvasIcons,
    screen: (Offset) -> Offset,
) {
    val showsBadges = camera.scale * 100 / scene.pixelSize >= OBSTACLE_BADGE_METER_SIZE * density
    for (obstacle in scene.obstacles) {
        val center = screen(obstacle.position)
        if (!showsBadges) {
            drawCircle(palette.orange, 4 * density, center)
            drawCircle(Color.White, 4 * density, center, style = Stroke(1.5f * density))
            continue
        }
        val radius = MAP_OBSTACLE_RADIUS * density
        drawCircle(palette.orange, radius, center)
        drawCircle(Color.White, radius, center, style = Stroke(2 * density))
        drawIcon(if (obstacle.imageID == null) icons.exclamation else icons.camera, center, 12 * density, Color.White)
    }
}

/** Draws a symbol centered at [center] with the given side length and tint. */
private fun DrawScope.drawIcon(painter: Painter, center: Offset, side: Float, tint: Color) {
    translate(center.x - side / 2, center.y - side / 2) {
        with(painter) { draw(Size(side, side), colorFilter = ColorFilter.tint(tint)) }
    }
}

/** Actual robot radius in map pixels (21 cm). */
private fun actualRobotRadius(scene: MapScene) = (21 / scene.pixelSize).toFloat()

/**
 * The charger is an upright rounded square with a fixed map size, slightly larger than the robot at actual
 * size. The large robot symbol option does not change it.
 */
private fun DrawScope.drawCharger(
    scene: MapScene,
    camera: MapCamera,
    palette: MapPalette,
    icons: MapCanvasIcons,
    screen: (Offset) -> Offset,
) {
    val charger = scene.charger ?: return
    val center = screen(charger.position)
    // With its blue and white rings, the robot extends to 1.21 times its radius.
    val halfSide = actualRobotRadius(scene) * 1.3f * camera.scale
    val topLeft = Offset(center.x - halfSide, center.y - halfSide)
    val squareSize = Size(halfSide * 2, halfSide * 2)
    val corner = CornerRadius(halfSide * 0.35f)
    drawRoundRect(Color.Black.copy(alpha = 0.18f), topLeft + Offset(0f, density), squareSize, corner)
    drawRoundRect(palette.badge, topLeft, squareSize, corner)
    // Thin outline so the charger stays visible on a dark background.
    drawRoundRect(palette.gray.copy(alpha = 0.5f), topLeft, squareSize, corner, style = Stroke(0.5f * density))
    drawIcon(icons.bolt, center, halfSide * 1.3f, Color.White)
}

/** Robot with its rings and heading, at screen size relative to the camera's zoom. */
private fun DrawScope.drawRobot(content: MapCanvasContent, camera: MapCamera, screen: (Offset) -> Offset) {
    val robot = content.scene.robot ?: return
    // Displayed radius; the large robot option doubles it.
    val radius = actualRobotRadius(content.scene) * (if (content.enlargesRobot) 2 else 1) * camera.scale
    val center = screen(robot.position)
    val accent = content.palette.accent
    rotate((robot.angle + camera.rotation * 180 / PI).toFloat(), pivot = center) {
        drawCircle(Color.Black.copy(alpha = 0.2f), radius, center + Offset(0f, density))
        drawCircle(Color.White, radius, center)
        // A white border of the same width surrounds the blue ring.
        val ringWidth = radius * 0.14f
        drawCircle(Color.White, radius + ringWidth, center, style = Stroke(ringWidth))
        drawCircle(accent, radius, center, style = Stroke(ringWidth))
        // Robot heading: an arc at the front (negative y direction).
        val arcRadius = radius * 0.62f
        drawArc(
            accent,
            startAngle = -150f,
            sweepAngle = 120f,
            useCenter = false,
            topLeft = Offset(center.x - arcRadius, center.y - arcRadius),
            size = Size(arcRadius * 2, arcRadius * 2),
            style = Stroke(radius * 0.14f, cap = StrokeCap.Round),
        )
        drawCircle(accent, radius * 0.2f, center + Offset(0f, radius * 0.15f), style = Stroke(radius * 0.12f))
    }
}

/**
 * Room labels with symbol and/or name, kept upright and at constant screen size. Unselected rooms are dimmed
 * while a selection exists.
 */
private fun DrawScope.drawLabels(
    content: MapCanvasContent,
    icons: MapCanvasIcons,
    textMeasurer: TextMeasurer,
    screen: (Offset) -> Offset,
) {
    val hasSelection = content.selectedSegmentIDs.isNotEmpty()
    val nameStyle = TextStyle(color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    for (segment in content.scene.segments) {
        val isHidden = segment.id in content.hiddenSegmentIDs
        if (!(isHidden || content.showsRoomSymbols || (content.showsRoomNames && segment.name != null))) continue
        val isDimmed = isHidden || (hasSelection && segment.id !in content.selectedSegmentIDs)
        val alpha = if (isDimmed) 0.55f else 1f

        val symbol = if (isHidden) icons.hidden else if (content.showsRoomSymbols) icons.segmentSymbols[segment.symbolName] else null
        val symbolSide = if (symbol != null) 18 * density else 0f
        val name = if (!isHidden && content.showsRoomNames) segment.name else null
        val nameLayout = name?.let { textMeasurer.measure(it, nameStyle, maxLines = 1, constraints = androidx.compose.ui.unit.Constraints(maxWidth = (140 * density).toInt())) }
        val nameSize = nameLayout?.size ?: IntSize.Zero

        val padding = 6 * density
        val spacing = if (symbol != null && nameLayout != null) 2 * density else 0f
        val boxWidth = maxOf(symbolSide, nameSize.width.toFloat()) + padding * 2
        val boxHeight = symbolSide + spacing + nameSize.height + padding * 2
        val center = screen(segment.centroid)
        val box = Rect(center.x - boxWidth / 2, center.y - boxHeight / 2, center.x + boxWidth / 2, center.y + boxHeight / 2)
        drawRoundRect(Color.Black.copy(alpha = 0.58f * alpha), box.topLeft, box.size, CornerRadius(9 * density))

        var contentY = box.top + padding
        if (symbol != null) {
            drawIcon(symbol, Offset(center.x, contentY + symbolSide / 2), symbolSide, Color.White.copy(alpha = alpha))
            contentY += symbolSide + spacing
        }
        if (nameLayout != null) {
            drawText(nameLayout, topLeft = Offset(center.x - nameSize.width / 2f, contentY), alpha = alpha)
        }
    }
}
