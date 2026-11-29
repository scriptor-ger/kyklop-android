// Interactive map with gestures: drag, pinch zoom, double-tap zoom, tap selection and handles for zone,
// target, split line and editable objects.
// iOS counterpart: Karte/InteractiveMapView.swift.

package de.moritzclauss.kyklop.karte

import android.graphics.Bitmap
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import de.moritzclauss.kyklop.R
import de.moritzclauss.kyklop.main.LocalAppDefaults
import de.moritzclauss.kyklop.main.RobotDefaultsKey
import de.moritzclauss.kyklop.ui.theme.LocalStatusColors
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Selection kind for cleaning. Kept in the connection state. */
enum class MapSelectionMode(@StringRes val title: Int) {
    Rooms(R.string.rooms_title),
    Zone(R.string.cleaning_zones),
    Point(R.string.cleaning_target),
}

/** Settings keys for the map display, shared with iOS. */
object MapDisplayKeys {
    /** For all robots: draws the robot at twice its size. */
    const val ENLARGES_ROBOT = "mapEnlargesRobot"

    /** For all robots: rooms show symbols (`true`) or names (`false`). */
    const val SHOWS_ROOM_SYMBOLS = "mapShowsRoomSymbols"
}

/** Viewport margins in pixels that stay free when fitting the map, e.g. below a panel. */
@Immutable
data class MapInsets(val left: Float = 0f, val top: Float = 0f, val right: Float = 0f, val bottom: Float = 0f)

/** Editable objects with their selection; `null` while no restrictions or annotations are being edited. */
class MapObjectEditing(
    /** Objects of the edited layer. */
    val objects: List<MapEditableObject>,
    val onObjectsChange: (List<MapEditableObject>) -> Unit,
    /** Valetudo entity types that belong to the edited layer. */
    val editedObjectTypes: Set<String>,
    /** ID of the selected object, or `null`. */
    val selectedObjectID: UUID?,
    val onSelectObject: (UUID?) -> Unit,
    /** Requests a new object in the center of the viewport; cleared once it was inserted. */
    val insertionRequest: MapObjectKind?,
    /** Called once a requested object was inserted. */
    val onInsertionHandled: () -> Unit,
)

/**
 * Builds the scene and the rasterized image from the map and passes both to the interactive map, so the scene
 * is only recomputed on map updates, not on every gesture.
 */
@Composable
fun MapSceneView(
    map: ValetudoMap,
    modifier: Modifier = Modifier,
    selectedSegmentIDs: Set<String> = emptySet(),
    hiddenSegmentIDs: Set<String> = emptySet(),
    /** Manually chosen room symbols keyed by segment ID. */
    segmentSymbols: Map<String, String> = emptyMap(),
    mode: MapSelectionMode = MapSelectionMode.Rooms,
    zone: Rect? = null,
    onZoneChange: (Rect?) -> Unit = {},
    target: Offset? = null,
    onTargetChange: (Offset?) -> Unit = {},
    splitLine: MapLine? = null,
    onSplitLineChange: (MapLine?) -> Unit = {},
    objectEditing: MapObjectEditing? = null,
    onSegmentTapped: (String) -> Unit = {},
    /** Makes obstacles tappable; `null` keeps them display-only. */
    onObstacleTapped: ((MapScene.Obstacle) -> Unit)? = null,
    /** Shows the cleaning path and obstacles; hidden in editing mode. */
    showsActivity: Boolean = true,
    fitInsets: MapInsets = MapInsets(),
    /**
     * Control at the bottom right, e.g. the iteration picker; the fit button always sits at the bottom left.
     */
    endControl: (@Composable () -> Unit)? = null,
) {
    val defaults = LocalAppDefaults.current
    val palette = rememberMapPalette()
    val renderKey = MapScene.renderKey(map)

    // Scene and image are built in the background so large maps do not block the UI. Previews render a single
    // frame and cannot wait for it, so they compute directly.
    val isPreview = LocalInspectionMode.current
    fun buildImage(scene: MapScene): ImageBitmap {
        val pixels = scene.makePixels(palette, selectedSegmentIDs, hiddenSegmentIDs)
        return Bitmap.createBitmap(pixels, scene.width, scene.height, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    val asyncScene by produceState<MapScene?>(null, renderKey, segmentSymbols) {
        if (!isPreview) value = withContext(Dispatchers.Default) { MapScene.build(map, segmentSymbols) }
    }
    val scene = if (isPreview) remember(renderKey, segmentSymbols) { MapScene.build(map, segmentSymbols) } else asyncScene
    val asyncImage by produceState<ImageBitmap?>(null, scene, palette, selectedSegmentIDs, hiddenSegmentIDs) {
        val current = scene ?: return@produceState
        if (!isPreview) value = withContext(Dispatchers.Default) { buildImage(current) }
    }
    val image = if (isPreview) remember(scene, palette, selectedSegmentIDs, hiddenSegmentIDs) { scene?.let(::buildImage) } else asyncImage

    val current = scene
    if (current == null) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val showsRoomSymbols = defaults.bool(MapDisplayKeys.SHOWS_ROOM_SYMBOLS, default = true)
    InteractiveMapView(
        content = MapCanvasContent(
            scene = current,
            image = image,
            palette = palette,
            selectedSegmentIDs = selectedSegmentIDs,
            hiddenSegmentIDs = hiddenSegmentIDs,
            enlargesRobot = defaults.bool(MapDisplayKeys.ENLARGES_ROBOT),
            showsRoomSymbols = showsRoomSymbols,
            showsRoomNames = !showsRoomSymbols,
            showsActivity = showsActivity,
            zone = if (mode == MapSelectionMode.Zone) zone else null,
            target = if (mode == MapSelectionMode.Point) target else null,
            splitLine = splitLine,
            editableObjects = objectEditing?.objects.orEmpty(),
            editedObjectTypes = objectEditing?.editedObjectTypes.orEmpty(),
            selectedObjectID = objectEditing?.selectedObjectID,
        ),
        mode = mode,
        onZoneChange = onZoneChange,
        onTargetChange = onTargetChange,
        onSplitLineChange = onSplitLineChange,
        objectEditing = objectEditing,
        onSegmentTapped = onSegmentTapped,
        onObstacleTapped = onObstacleTapped,
        fitInsets = fitInsets,
        endControl = endControl,
        modifier = modifier,
    )
}

/**
 * Round button floating above the map (fit, iterations). Material pattern for controls on top of content, as
 * in Google Maps: a neutral surface with a shadow instead of the room color. In dark mode the shadow is
 * barely visible, so a ring in the background color additionally separates the button from the map.
 */
@Composable
fun MapControlButton(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val isDark = colors.surface.luminance() < 0.5f
    // Surface instead of SmallFloatingActionButton, because only Surface draws a border along the visible
    // shape; a border via modifier would surround the larger, invisible minimum touch target (48 dp) and
    // leave a gap.
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (isDark) colors.surfaceContainerHighest else colors.surfaceContainerLowest,
        contentColor = colors.onSurfaceVariant,
        shadowElevation = 6.dp,
        border = if (isDark) BorderStroke(2.dp, colors.surfaceContainer) else null,
        modifier = modifier.size(40.dp),
    ) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}

/** Map palette derived from the current Material color scheme. */
@Composable
fun rememberMapPalette(): MapPalette {
    val colors = MaterialTheme.colorScheme
    val statusColors = LocalStatusColors.current
    return remember(colors, statusColors) { MapPalette.from(colors, statusColors, colors.surface.luminance() < 0.5f) }
}

/** Ongoing edit of a draft; while it is active, the drag gesture does not move the map. */
private sealed interface EditDrag {
    /** Moves the whole zone. */
    data class MoveZone(val start: Rect) : EditDrag
    /** Drags one corner of the zone (0–3). */
    data class ResizeZone(val start: Rect, val corner: Int) : EditDrag
    /** Moves the target marker. */
    data class MoveTarget(val start: Offset) : EditDrag
    /** Moves the split line as a whole. */
    data class MoveSplitLine(val start: MapLine) : EditDrag
    /** Drags one end of the split line. */
    data class MoveSplitHandle(val start: MapLine, val isEnd: Boolean) : EditDrag
    /** Moves an editable object as a whole. */
    data class MoveObject(val start: MapEditableObject) : EditDrag
    /** Drags one corner of an editable area. */
    data class ResizeObject(val id: UUID, val start: Rect, val corner: Int) : EditDrag
    /** Drags one end of an editable line. */
    data class MoveObjectHandle(val id: UUID, val start: MapLine, val isEnd: Boolean) : EditDrag
}

/** Distance of the map controls from the edge of the map in dp. */
private const val CONTROL_PADDING_DP = 12f

/** Until then the map is fitted without animation while the panel and controls report their sizes. */
private const val INITIAL_LAYOUT_MILLIS = 400L

/** Minimum edge length of a zone in map pixels. */
private const val MINIMUM_ZONE_SIDE = 4f

/** Hit radius for handles and markers in dp. */
private const val HIT_RADIUS = 24f
/** Maximum zoom in screen pixels per map pixel, relative to the display density. */
private const val MAXIMUM_SCALE_PER_DP = 60f

/** How strongly the map gives way when dragged beyond its bounds, like a scroll view. */
private const val RUBBER_BAND_COEFFICIENT = 0.55f

/** Damping when zooming out below the fitted size; smaller means stiffer. */
private const val RUBBER_BAND_SCALE_EXPONENT = 0.3

/** Damped overscroll: grows ever more slowly the further it is dragged beyond the bounds. */
internal fun rubberBanded(offset: Float, dimension: Float): Float {
    if (dimension <= 0 || offset == 0f) return 0f
    val damped = (1 - 1 / (abs(offset) * RUBBER_BAND_COEFFICIENT / dimension + 1)) * dimension
    return if (offset < 0) -damped else damped
}

/** Below the fitted size, zoom only gives way stiffly. */
internal fun rubberBandedScale(scale: Float, minimum: Float): Float {
    if (scale >= minimum || minimum <= 0) return scale
    return (minimum * Math.pow((maxOf(scale, 0f) / minimum).toDouble(), RUBBER_BAND_SCALE_EXPONENT)).toFloat()
}

/** Shows a prepared map scene and handles camera gestures, selection and editing. */
@Composable
private fun InteractiveMapView(
    content: MapCanvasContent,
    mode: MapSelectionMode,
    onZoneChange: (Rect?) -> Unit,
    onTargetChange: (Offset?) -> Unit,
    onSplitLineChange: (MapLine?) -> Unit,
    objectEditing: MapObjectEditing?,
    onSegmentTapped: (String) -> Unit,
    onObstacleTapped: ((MapScene.Obstacle) -> Unit)?,
    fitInsets: MapInsets,
    endControl: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier,
) {
    // The size comes from the layout so that even the first frame is drawn fitted.
    BoxWithConstraints(modifier.fillMaxSize()) {
        InteractiveMapContent(
            content, mode, onZoneChange, onTargetChange, onSplitLineChange, objectEditing,
            onSegmentTapped, onObstacleTapped, fitInsets, endControl,
            viewport = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()),
        )
    }
}

/** Content of the interactive map for a known viewport size; holds the camera and all gesture state. */
@Composable
private fun InteractiveMapContent(
    content: MapCanvasContent,
    mode: MapSelectionMode,
    onZoneChange: (Rect?) -> Unit,
    onTargetChange: (Offset?) -> Unit,
    onSplitLineChange: (MapLine?) -> Unit,
    objectEditing: MapObjectEditing?,
    onSegmentTapped: (String) -> Unit,
    onObstacleTapped: ((MapScene.Obstacle) -> Unit)?,
    fitInsets: MapInsets,
    endControl: (@Composable () -> Unit)?,
    viewport: Size,
) {
    val defaults = LocalAppDefaults.current
    val density = LocalDensity.current.density
    val haptics = LocalHapticFeedback.current
    val resources = LocalResources.current
    val icons = rememberMapCanvasIcons()
    val textMeasurer = rememberTextMeasurer()
    val scope = rememberCoroutineScope()
    // The gesture handlers outlive map updates, so they always read the current scene, insets and rotation.
    val scene by rememberUpdatedState(content.scene)
    /** Height of the control at the bottom right (iteration picker or its placeholder) in pixels. */
    var controlRowHeight by remember { mutableFloatStateOf(0f) }
    // If the controls sit above a bottom panel (area screen in portrait), the map is fitted above them, i.e.
    // between the top edge and the iteration picker, as in iOS.
    val controlRow = if (endControl != null && fitInsets.bottom > 0 && controlRowHeight > 0) {
        controlRowHeight + CONTROL_PADDING_DP * LocalDensity.current.density
    } else {
        0f
    }
    val effectiveInsets = fitInsets.copy(bottom = fitInsets.bottom + controlRow)
    val currentInsets by rememberUpdatedState(effectiveInsets)
    /**
     * Until then, sizes of the panel and controls are still arriving; the map is then refitted without
     * animation so it does not slide into place when opened.
     */
    var isInitialLayoutDone by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(INITIAL_LAYOUT_MILLIS)
        isInitialLayoutDone = true
    }

    /** Clockwise map rotation in degrees, chosen under Options › Map. */
    val rotationDegrees = defaults.int(RobotDefaultsKey.MapRotation.keyForActiveRobot(defaults)) ?: 0
    val settingRotationValue = MapCamera.normalizedRotation(((rotationDegrees / 90.0).roundToInt() * PI / 2).toFloat())
    val settingRotation by rememberUpdatedState(settingRotationValue)

    val viewportSize by rememberUpdatedState(viewport)
    var camera by remember { mutableStateOf(MapCamera()) }
    var hasFitted by remember { mutableStateOf(false) }
    /** Set once the camera was moved by the user; the map then no longer refits automatically. */
    var isUserAdjusted by remember { mutableStateOf(false) }
    var animationJob by remember { mutableStateOf<Job?>(null) }
    var isGesturing by remember { mutableStateOf(false) }

    val hitRadius = HIT_RADIUS * density
    val maximumScale = MAXIMUM_SCALE_PER_DP * density

    /** Fits the map into the part of the viewport left free after subtracting the insets. */
    fun fittingCamera(rotation: Float): MapCamera {
        val area = Size(
            maxOf(1f, viewportSize.width - currentInsets.left - currentInsets.right),
            maxOf(1f, viewportSize.height - currentInsets.top - currentInsets.bottom),
        )
        val fitted = MapCamera.fitting(scene.bounds, area, rotation)
        val areaCenter = Offset(currentInsets.left + area.width / 2, currentInsets.top + area.height / 2)
        return fitted.anchored(scene.bounds.center, areaCenter, viewportSize)
    }

    /** Animates the camera to the target with a spring, cancelling any running animation. */
    fun animateTo(target: MapCamera) {
        animationJob?.cancel()
        animationJob = scope.launch {
            animate(MapCamera.VectorConverter, camera, target, animationSpec = spring(stiffness = 600f)) { value, _ -> camera = value }
        }
    }

    /** Frame of the fitted map on screen. No outer edge of the map may move into it. */
    fun fittedFrame(fitted: MapCamera): Rect = fitted.screenRect(scene.bounds, viewportSize)

    /**
     * Moves a camera into the allowed position without springing: at least the fitted size and no outer edge
     * of the map inside the fitted frame.
     */
    fun clamped(candidate: MapCamera): MapCamera {
        val fitted = fittingCamera(candidate.rotation)
        if (candidate.scale <= fitted.scale) return fitted
        val overscroll = candidate.overscroll(scene.bounds, fittedFrame(fitted), viewportSize)
        return candidate.translated(Offset(-overscroll.x, -overscroll.y))
    }

    /** Returns to the fitted view, e.g. via the fit button. */
    fun fit() {
        isUserAdjusted = false
        animateTo(fittingCamera(camera.rotation))
    }

    /**
     * Springs back into the allowed position. If the map practically lands on the fitted view, it counts as
     * fitted again and follows future viewport changes.
     */
    fun settle() {
        if (viewportSize.width <= 0 || viewportSize.height <= 0) return
        val target = clamped(camera)
        if (!target.isValid) return
        if (target.isClose(fittingCamera(camera.rotation))) fit() else if (target != camera) animateTo(target)
    }

    // Fits the map as long as the user has not moved it, i.e. on first appearance and when the viewport
    // changes (e.g. because of the panel). Otherwise only the bounds for the new viewport or the new map are
    // enforced again.
    LaunchedEffect(viewportSize, scene.bounds, effectiveInsets) {
        if (viewportSize.width <= 0 || viewportSize.height <= 0) return@LaunchedEffect
        if (hasFitted && isUserAdjusted) {
            if (!isGesturing) settle()
            return@LaunchedEffect
        }
        val target = fittingCamera(settingRotation)
        if (hasFitted && isInitialLayoutDone) {
            animateTo(target)
        } else {
            animationJob?.cancel()
            camera = target
        }
        hasFitted = true
    }

    // Applies a changed rotation: refits if the map is still fitted, otherwise rotates around the view
    // center.
    LaunchedEffect(settingRotation) {
        if (!hasFitted || viewportSize.width <= 0) return@LaunchedEffect
        val next = if (isUserAdjusted) {
            clamped(camera.copy(rotation = settingRotation))
        } else {
            fittingCamera(settingRotation)
        }
        if (next.isValid) camera = next
    }

    // New object in the center of the viewport, sized to be easy to grab on screen.
    LaunchedEffect(objectEditing?.insertionRequest) {
        val editing = objectEditing ?: return@LaunchedEffect
        val kind = editing.insertionRequest ?: return@LaunchedEffect
        editing.onInsertionHandled()
        if (viewportSize.width <= 0) return@LaunchedEffect
        val center = camera.mapPoint(Offset(viewportSize.width / 2, viewportSize.height / 2), viewportSize)
        val newObject = if (kind.isLine) {
            // Horizontal on screen, regardless of the map rotation.
            val half = camera.mapVector(Offset(70 * density, 0f))
            MapEditableObject(kind, MapEditableObject.Shape.Line(MapLine(center - half, center + half)))
        } else {
            val side = maxOf(120 * density / maxOf(camera.scale, 0.0001f), MINIMUM_ZONE_SIDE)
            MapEditableObject(kind, MapEditableObject.Shape.Area(Rect(center, side / 2)))
        }
        editing.onObjectsChange(editing.objects + newObject)
        editing.onSelectObject(newObject.id)
    }

    val currentContent by rememberUpdatedState(content)
    val currentMode by rememberUpdatedState(mode)
    val currentEditing by rememberUpdatedState(objectEditing)
    val currentOnSegmentTapped by rememberUpdatedState(onSegmentTapped)
    val currentOnObstacleTapped by rememberUpdatedState(onObstacleTapped)
    val currentOnZoneChange by rememberUpdatedState(onZoneChange)
    val currentOnTargetChange by rememberUpdatedState(onTargetChange)
    val currentOnSplitLineChange by rememberUpdatedState(onSplitLineChange)

    /** Whether a screen point lies within the hit radius of a map point. */
    fun hits(mapPoint: Offset, screenPoint: Offset): Boolean {
        val onScreen = camera.screenPoint(mapPoint, viewportSize)
        return hypot(onScreen.x - screenPoint.x, onScreen.y - screenPoint.y) <= hitRadius
    }

    /** Distance of a screen point from a line, measured in screen pixels. */
    fun distance(screenPoint: Offset, line: MapLine): Float {
        val a = camera.screenPoint(line.start, viewportSize)
        val b = camera.screenPoint(line.end, viewportSize)
        val dx = b.x - a.x
        val dy = b.y - a.y
        val lengthSquared = dx * dx + dy * dy
        val t = if (lengthSquared > 0) (((screenPoint.x - a.x) * dx + (screenPoint.y - a.y) * dy) / lengthSquared).coerceIn(0f, 1f) else 0f
        return hypot(screenPoint.x - (a.x + t * dx), screenPoint.y - (a.y + t * dy))
    }

    /**
     * Topmost object under a screen point. The selected object takes precedence so overlapping objects do not
     * take over the selection unintentionally.
     */
    fun objectAt(screenPoint: Offset): MapEditableObject? {
        val editing = currentEditing ?: return null
        val mapPoint = camera.mapPoint(screenPoint, viewportSize)
        fun contains(item: MapEditableObject): Boolean = when (val shape = item.shape) {
            is MapEditableObject.Shape.Line -> distance(screenPoint, shape.line) <= hitRadius
            is MapEditableObject.Shape.Area -> {
                // Small areas stay tappable thanks to a minimum hit area.
                val rect = shape.rect
                val growX = maxOf(0f, hitRadius / camera.scale - rect.width / 2)
                val growY = maxOf(0f, hitRadius / camera.scale - rect.height / 2)
                Rect(rect.left - growX, rect.top - growY, rect.right + growX, rect.bottom + growY).contains(mapPoint)
            }
        }
        editing.objects.firstOrNull { it.id == editing.selectedObjectID }?.takeIf(::contains)?.let { return it }
        // Lines lie above areas and are checked first; within a kind, the last drawn one wins.
        val candidates = editing.objects.reversed()
        return candidates.firstOrNull { it.kind.isLine && contains(it) } ?: candidates.firstOrNull(::contains)
    }

    /** Obstacle closest to a screen point within the hit radius. */
    fun obstacleAt(screenPoint: Offset): MapScene.Obstacle? = scene.obstacles
        .map { it to camera.screenPoint(it.position, viewportSize).let { p -> hypot(p.x - screenPoint.x, p.y - screenPoint.y) } }
        .filter { it.second <= maxOf(hitRadius, MAP_OBSTACLE_RADIUS * density) }
        .minByOrNull { it.second }?.first

    /**
     * What a drag starting at the screen point edits: handles first, then the shape itself; `null` means the
     * drag moves the map.
     */
    fun editDragTarget(screenPoint: Offset): EditDrag? {
        val editing = currentEditing
        if (editing != null) {
            editing.objects.firstOrNull { it.id == editing.selectedObjectID }?.let { selected ->
                when (val shape = selected.shape) {
                    is MapEditableObject.Shape.Line -> {
                        if (hits(shape.line.end, screenPoint)) return EditDrag.MoveObjectHandle(selected.id, shape.line, true)
                        if (hits(shape.line.start, screenPoint)) return EditDrag.MoveObjectHandle(selected.id, shape.line, false)
                    }
                    is MapEditableObject.Shape.Area -> shape.rect.corners().forEachIndexed { index, corner ->
                        if (hits(corner, screenPoint)) return EditDrag.ResizeObject(selected.id, shape.rect, index)
                    }
                }
            }
            // An object can be dragged directly; it becomes selected.
            val item = objectAt(screenPoint) ?: return null
            editing.onSelectObject(item.id)
            return EditDrag.MoveObject(item)
        }
        currentContent.splitLine?.let { line ->
            if (hits(line.end, screenPoint)) return EditDrag.MoveSplitHandle(line, true)
            if (hits(line.start, screenPoint)) return EditDrag.MoveSplitHandle(line, false)
            if (distance(screenPoint, line) <= hitRadius) return EditDrag.MoveSplitLine(line)
        }
        return when (currentMode) {
            MapSelectionMode.Zone -> {
                val zone = currentContent.zone ?: return null
                zone.corners().forEachIndexed { index, corner -> if (hits(corner, screenPoint)) return EditDrag.ResizeZone(zone, index) }
                if (zone.contains(camera.mapPoint(screenPoint, viewportSize))) EditDrag.MoveZone(zone) else null
            }
            MapSelectionMode.Point -> currentContent.target?.takeIf { hits(it, screenPoint) }?.let { EditDrag.MoveTarget(it) }
            MapSelectionMode.Rooms -> null
        }
    }

    /** Replaces one editable object with its changed version. */
    fun updateObject(id: UUID, change: (MapEditableObject) -> MapEditableObject) {
        val editing = currentEditing ?: return
        editing.onObjectsChange(editing.objects.map { if (it.id == id) change(it) else it })
    }

    /** Applies the drag translation to the draft relative to its state at drag start. */
    fun applyEditDrag(drag: EditDrag, translation: Offset) {
        val delta = camera.mapVector(translation)
        when (drag) {
            is EditDrag.MoveZone -> currentOnZoneChange(drag.start.translate(delta))
            is EditDrag.ResizeZone -> currentOnZoneChange(resized(drag.start, drag.corner, delta))
            is EditDrag.MoveTarget -> currentOnTargetChange(drag.start + delta)
            is EditDrag.MoveSplitLine -> currentOnSplitLineChange(drag.start.offsetBy(delta))
            is EditDrag.MoveSplitHandle -> currentOnSplitLineChange(
                if (drag.isEnd) drag.start.copy(end = drag.start.end + delta) else drag.start.copy(start = drag.start.start + delta),
            )
            is EditDrag.MoveObject -> updateObject(drag.start.id) { drag.start.offsetBy(delta) }
            is EditDrag.ResizeObject -> updateObject(drag.id) {
                it.copy(shape = MapEditableObject.Shape.Area(resized(drag.start, drag.corner, delta)))
            }
            is EditDrag.MoveObjectHandle -> updateObject(drag.id) {
                val line = if (drag.isEnd) drag.start.copy(end = drag.start.end + delta) else drag.start.copy(start = drag.start.start + delta)
                it.copy(shape = MapEditableObject.Shape.Line(line))
            }
        }
    }

    /** Single tap: selects objects, opens obstacles, toggles rooms, or places a zone or target. */
    fun handleTap(location: Offset) {
        val mapPoint = camera.mapPoint(location, viewportSize)
        if (!mapPoint.x.isFinite() || !mapPoint.y.isFinite()) return
        // While editing objects, a tap selects an object or clears the selection.
        currentEditing?.let { editing ->
            val id = objectAt(location)?.id
            if (id != null && id != editing.selectedObjectID) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            editing.onSelectObject(id)
            return
        }
        // Obstacles lie above everything else and take precedence over room selection, zone and target.
        val obstacleHandler = currentOnObstacleTapped
        if (obstacleHandler != null && currentContent.showsActivity) {
            obstacleAt(location)?.let { obstacleHandler(it); return }
        }
        when (currentMode) {
            MapSelectionMode.Rooms -> scene.segmentID(mapPoint)?.let { currentOnSegmentTapped(it) }
            MapSelectionMode.Zone -> {
                // An existing zone is changed via its handles; a tap only creates a new one.
                if (currentContent.zone != null) return
                val side = (100 / scene.pixelSize).toFloat()
                currentOnZoneChange(Rect(mapPoint, side / 2))
            }
            MapSelectionMode.Point -> currentOnTargetChange(mapPoint)
        }
    }

    /** Zooms around a screen point, e.g. on double tap. */
    fun zoom(factor: Float, location: Offset) {
        val mapPoint = camera.mapPoint(location, viewportSize)
        val next = clamped(
            camera.copy(scale = minOf(camera.scale * factor, maximumScale)).anchored(mapPoint, location, viewportSize),
        )
        if (!next.isValid) return
        isUserAdjusted = true
        animateTo(next)
    }

    // Accessibility: editable objects, or obstacles and rooms, are offered as custom actions because they
    // cannot be reached by touch exploration.
    val obstacleTitle = stringResource(R.string.map_obstacle_title)
    val accessibilityActions = if (objectEditing != null) {
        objectEditing.objects.map { item ->
            CustomAccessibilityAction(resources.getString(item.kind.title)) { objectEditing.onSelectObject(item.id); true }
        }
    } else {
        val obstacleActions = if (onObstacleTapped != null && content.showsActivity) {
            scene.obstacles.map { obstacle -> CustomAccessibilityAction(obstacle.label ?: obstacleTitle) { onObstacleTapped(obstacle); true } }
        } else {
            emptyList()
        }
        obstacleActions + scene.segments.map { segment ->
            CustomAccessibilityAction(segment.name ?: resources.getString(R.string.rooms_unnamed, segment.id)) {
                onSegmentTapped(segment.id)
                true
            }
        }
    }

    // Until the first fit, the fitted camera is used directly for drawing.
    val displayedCamera = if (hasFitted || viewportSize.width <= 0) camera else fittingCamera(settingRotation)

    Box(Modifier.fillMaxSize()) {
        Canvas(
            Modifier
                .fillMaxSize()
                .semantics { customActions = accessibilityActions }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = { zoom(2f, it) },
                        onTap = { handleTap(it) },
                    )
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var pastSlop = false
                        var decided = false
                        var editDrag: EditDrag? = null
                        var accumulatedPan = Offset.Zero
                        var accumulatedZoom = 1f
                        // As in iOS, the camera is computed from its state at gesture start plus the total
                        // translation and magnification; only this way can the overscroll be damped.
                        var gestureStart: MapCamera? = null
                        var gestureAnchor = Offset.Zero
                        // Cancelled gestures (e.g. by the system) end without leaving the loop. Without
                        // cleanup the gesture would stay open: the map would not spring back and would no
                        // longer adapt to viewport changes.
                        try {
                            do {
                                val event = awaitPointerEvent()
                                if (event.changes.any { it.isConsumed }) break
                                val zoomChange = event.calculateZoom()
                                val panChange = event.calculatePan()
                                if (!pastSlop) {
                                    accumulatedPan += panChange
                                    accumulatedZoom *= zoomChange
                                    val zoomMotion = abs(1 - accumulatedZoom) * event.calculateCentroid(useCurrent = false).getDistance().coerceAtLeast(1f)
                                    if (accumulatedPan.getDistance() > viewConfiguration.touchSlop || zoomMotion > viewConfiguration.touchSlop) {
                                        pastSlop = true
                                    }
                                }
                                if (pastSlop) {
                                    val pointerCount = event.changes.count { it.pressed }
                                    // On the first event, decide whether a draft was hit or the map is being
                                    // moved.
                                    if (!decided) {
                                        decided = true
                                        animationJob?.cancel()
                                        if (pointerCount == 1) editDrag = editDragTarget(down.position)
                                    }
                                    val drag = editDrag
                                    if (drag != null) {
                                        event.changes.firstOrNull { it.id == down.id }?.let { applyEditDrag(drag, it.position - down.position) }
                                    } else {
                                        val centroid = event.calculateCentroid(useCurrent = false)
                                        if (gestureStart == null && centroid.isSpecified()) {
                                            // Movement accumulated before the touch slop was exceeded still
                                            // counts.
                                            gestureStart = camera
                                            gestureAnchor = centroid - accumulatedPan
                                            isGesturing = true
                                        } else {
                                            accumulatedPan += panChange
                                            // Clamped so the magnification cannot multiply up without limit.
                                            accumulatedZoom = (accumulatedZoom * zoomChange).coerceIn(0.05f, 20f)
                                        }
                                        val start = gestureStart
                                        if (start != null) {
                                            // The map point under the anchor stays fixed; the zoom pivots
                                            // around it.
                                            val mapAnchor = start.mapPoint(gestureAnchor, viewportSize)
                                            val fitted = fittingCamera(start.rotation)
                                            var next = start
                                                .copy(scale = minOf(rubberBandedScale(start.scale * accumulatedZoom, fitted.scale), maximumScale))
                                                .anchored(mapAnchor, gestureAnchor + accumulatedPan, viewportSize)
                                            // Beyond the bounds, the map follows the finger only damped and
                                            // springs back on release.
                                            val overscroll = next.overscroll(scene.bounds, fittedFrame(fitted), viewportSize)
                                            next = next.translated(
                                                Offset(
                                                    rubberBanded(overscroll.x, viewportSize.width) - overscroll.x,
                                                    rubberBanded(overscroll.y, viewportSize.height) - overscroll.y,
                                                ),
                                            )
                                            if (next.isValid) {
                                                camera = next
                                                isUserAdjusted = true
                                            }
                                        }
                                    }
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                }
                            } while (event.changes.any { it.pressed })
                        } finally {
                            if (gestureStart != null) {
                                isGesturing = false
                                if (camera.isValid) settle() else fit()
                            }
                        }
                    }
                },
        ) {
            drawMap(content, displayedCamera, icons, textMeasurer)
        }

        // Only when zoomed in; otherwise the map springs back to the fitted position anyway.
        val showsFit = isUserAdjusted && viewportSize.width > 0 && camera.scale > fittingCamera(camera.rotation).scale * 1.02f
        // The controls sit at the bottom of the map, in portrait above the panel. In landscape a panel lies
        // on the right side of the map; the controls move in front of it.
        val endInset = with(LocalDensity.current) { fitInsets.right.toDp() }
        val bottomInset = with(LocalDensity.current) { fitInsets.bottom.toDp() }
        AnimatedVisibility(
            visible = showsFit,
            enter = scaleIn() + fadeIn(),
            exit = scaleOut() + fadeOut(),
            // Always at the bottom left, even without the iteration picker and in the map editor.
            modifier = Modifier.align(Alignment.BottomStart).padding(CONTROL_PADDING_DP.dp).padding(bottom = bottomInset),
        ) {
            MapControlButton(onClick = ::fit) {
                Icon(painterResource(R.drawable.ic_fit_screen), contentDescription = stringResource(R.string.map_fit))
            }
        }
        if (endControl != null) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(CONTROL_PADDING_DP.dp)
                    .padding(end = endInset, bottom = bottomInset)
                    .onSizeChanged { controlRowHeight = it.height.toFloat() },
            ) { endControl() }
        }
    }
}

private fun Offset.isSpecified() = x.isFinite() && y.isFinite()

/**
 * Moves one corner of a rectangle; the opposite corner stays fixed. The rectangle may not become smaller than
 * the minimum size or flip over the fixed corner.
 */
private fun resized(rect: Rect, corner: Int, delta: Offset): Rect {
    val corners = rect.corners()
    val fixed = corners[(corner + 2) % 4]
    var movedX = corners[corner].x + delta.x
    var movedY = corners[corner].y + delta.y
    if (abs(movedX - fixed.x) < MINIMUM_ZONE_SIDE) {
        movedX = fixed.x + if (corners[corner].x >= fixed.x) MINIMUM_ZONE_SIDE else -MINIMUM_ZONE_SIDE
    }
    if (abs(movedY - fixed.y) < MINIMUM_ZONE_SIDE) {
        movedY = fixed.y + if (corners[corner].y >= fixed.y) MINIMUM_ZONE_SIDE else -MINIMUM_ZONE_SIDE
    }
    return Rect(minOf(fixed.x, movedX), minOf(fixed.y, movedY), maxOf(fixed.x, movedX), maxOf(fixed.y, movedY))
}
