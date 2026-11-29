// Unit tests for map decoding, scene building, camera math and the map editor drafts.
// Android only, no iOS counterpart.

package de.moritzclauss.kyklop.karte

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import de.moritzclauss.kyklop.main.MapCoordinate
import kotlin.math.PI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Small, intentionally asymmetric map as in the iOS preview: kitchen top left, hallway at the bottom,
 * bathroom top right, robot in the hallway, charger in the kitchen.
 */
internal fun previewMapJSON(): String {
    val kitchen = (10 until 30).flatMap { listOf(10, it, 25) }
    val hallway = (30 until 40).flatMap { listOf(10, it, 60) }
    val bath = (10 until 30).flatMap { listOf(36, it, 34) }
    val wall = listOf(10, 9, 60) + (10 until 40).flatMap { listOf(9, it, 1, 70, it, 1) } + listOf(10, 40, 60)
    return """
    {
      "size": {"x": 5000, "y": 5000},
      "pixelSize": 5,
      "layers": [
        {"type": "segment", "compressedPixels": $kitchen, "metaData": {"segmentId": "1", "name": "Küche", "material": "tile"}},
        {"type": "segment", "compressedPixels": $hallway, "metaData": {"segmentId": 2, "name": "Flur"}},
        {"type": "segment", "compressedPixels": $bath, "metaData": {"segmentId": "3", "name": "Bad"}},
        {"type": "wall", "compressedPixels": $wall, "metaData": {}}
      ],
      "entities": [
        {"__class": "PointMapEntity", "type": "robot_position", "points": [250, 175], "metaData": {"angle": 45}},
        {"__class": "PointMapEntity", "type": "charger_location", "points": [70, 70], "metaData": {"angle": 0}},
        {"__class": "PathMapEntity", "type": "path", "points": [70, 70, 100, 120, 160, 160, 250, 175]},
        {"__class": "PolygonMapEntity", "type": "no_go_area", "points": [200, 60, 260, 60, 260, 100, 200, 100]},
        {"__class": "LineMapEntity", "type": "virtual_wall", "points": [180, 50, 180, 145]},
        {"__class": "LineMapEntity", "type": "threshold", "points": [100, 150, 140, 150]},
        {"__class": "PointMapEntity", "type": "obstacle", "points": [120, 90], "metaData": {"label": "Socke", "id": "abc"}}
      ],
      "metaData": {"nonce": "preview"}
    }
    """
}

class MapTest {
    private val map = ValetudoMap.decode(previewMapJSON())

    @Test
    fun decodesMapTolerantly() {
        assertEquals(4, map.layers.size)
        // The ID arrives as a string or as a number.
        assertEquals("2", map.layers[1].metaData.segmentId)
        assertEquals("tile", map.layers[0].metaData.material)
        val broken = ValetudoMap.decode("""{"pixelSize": "x", "layers": [{"type": 5}], "entities": "nein"}""")
        assertEquals(5.0, broken.pixelSize, 0.0)
        assertEquals("unknown", broken.layers.single().type)
        assertTrue(broken.entities.isEmpty())
    }

    @Test
    fun buildsSceneWithSegmentsAndEntities() {
        val scene = MapScene.build(map)!!
        assertEquals(Rect(9f, 9f, 71f, 41f), scene.bounds)
        assertEquals(listOf("1", "2", "3"), scene.segments.map { it.id })
        assertEquals("cooktop.fill", scene.segments.first { it.id == "1" }.symbolName)
        assertEquals("bathtub.fill", scene.segments.first { it.id == "3" }.symbolName)
        assertEquals(Offset(50f, 35f), scene.robot!!.position)
        assertEquals("abc", scene.obstacles.single().imageID)
        assertEquals("1", scene.segmentID(Offset(15.5f, 15.5f)))
        assertEquals("3", scene.segmentID(Offset(50f, 20f)))
        assertNull(scene.segmentID(Offset(9.5f, 20f)))
        assertEquals(scene.width * scene.height, scene.makePixels(testPalette, setOf("1")).size)
    }

    @Test
    fun hidingSegmentsRemovesTheirLayers() {
        assertEquals(listOf("1", "3"), MapScene.build(map.hidingSegments(setOf("2")))!!.segments.map { it.id })
    }

    @Test
    fun cameraConvertsBothWays() {
        val size = Size(400f, 800f)
        val camera = MapCamera(scale = 3f, rotation = (PI / 2).toFloat(), center = Offset(40f, 25f))
        val point = Offset(12f, 33f)
        val back = camera.mapPoint(camera.screenPoint(point, size), size)
        assertEquals(point.x, back.x, 0.001f)
        assertEquals(point.y, back.y, 0.001f)
        val fitted = MapCamera.fitting(Rect(0f, 0f, 100f, 50f), size, 0f)
        assertEquals(Offset(50f, 25f), fitted.center)
        assertEquals(3.6f, fitted.scale, 0.001f)
    }

    @Test
    fun draftConvertsToValetudoCoordinates() {
        val restrictions = MapObjectDraft.from(MapEditingLayer.Restrictions, map, emptyList())
        assertEquals(listOf(MapObjectKind.NoGoArea, MapObjectKind.VirtualWall), restrictions.objects.map { it.kind })
        val payload = restrictions.virtualRestrictions(5.0)
        assertEquals(MapCoordinate(180.0, 50.0), payload.virtualWalls.single().points.pA)
        assertEquals("regular", payload.restrictedZones.single().type)
        assertEquals(MapCoordinate(260.0, 100.0), payload.restrictedZones.single().points.pC)

        val annotations = MapObjectDraft.from(MapEditingLayer.Annotations, map, listOf("threshold"))
        assertEquals(MapObjectKind.Threshold, annotations.objects.single().kind)
        val moved = annotations.copy(objects = annotations.objects.map { it.offsetBy(Offset(1f, 0f)) })
        assertTrue(moved.hasChanges)
        assertEquals(MapCoordinate(105.0, 150.0), moved.annotations(5.0).single().points.first())
        assertNotNull(moved.committed(5.0).takeIf { !it.hasChanges })
    }

    @Test
    fun overscrollMeasuresDistanceBeyondAllowedFrame() {
        val size = Size(400f, 400f)
        val bounds = Rect(0f, 0f, 100f, 100f)
        val fitted = MapCamera.fitting(bounds, size, 0f)
        val frame = fitted.screenRect(bounds, size)
        assertEquals(Offset.Zero, fitted.overscroll(bounds, frame, size))
        // Zoomed in twice, the map is 720 px wide and the frame 360 px: 180 px of offset are allowed.
        val zoomed = fitted.copy(scale = fitted.scale * 2)
        assertEquals(0f, zoomed.translated(Offset(180f, 0f)).overscroll(bounds, frame, size).x, 0.01f)
        // Moving further right pushes the left edge 20 px into the frame.
        assertEquals(20f, zoomed.translated(Offset(200f, 0f)).overscroll(bounds, frame, size).x, 0.01f)
        assertEquals(0f, zoomed.translated(Offset(200f, 0f)).overscroll(bounds, frame, size).y, 0.01f)
    }

    @Test
    fun rubberBandingDampsOverscrollAndZoom() {
        assertEquals(0f, rubberBanded(0f, 400f), 0f)
        val small = rubberBanded(20f, 400f)
        val large = rubberBanded(400f, 400f)
        assertTrue(small in 0f..20f)
        // The further it is dragged, the stronger the damping, but never beyond the viewport size.
        assertTrue(large < 400f && large / 400f < small / 20f)
        assertEquals(-small, rubberBanded(-20f, 400f), 0.001f)
        assertEquals(2f, rubberBandedScale(2f, 1f), 0f)
        assertTrue(rubberBandedScale(0.5f, 1f) in 0.5f..1f)
    }

    @Test
    fun polygonContainsPoint() {
        val square = listOf(Offset(0f, 0f), Offset(10f, 0f), Offset(10f, 10f), Offset(0f, 10f))
        assertTrue(polygonContains(square, Offset(5f, 5f)))
        assertTrue(!polygonContains(square, Offset(15f, 5f)))
    }
}

internal val testPalette = androidx.compose.ui.graphics.Color.Gray.let { gray ->
    MapPalette(gray, gray, gray, gray, gray, gray, gray, gray, gray, gray, gray, gray, gray, gray)
}
