// Map camera: zoom, rotation and view center as a single affine transform.
// iOS counterpart: Karte/MapCamera.swift.

package de.moritzclauss.kyklop.karte

import androidx.compose.animation.core.AnimationVector4D
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Describes which part of the map is visible and converts between map pixels and screen pixels. */
data class MapCamera(
    /** Screen pixels per map pixel. */
    val scale: Float = 1f,
    /** Rotation in radians, positive clockwise. */
    val rotation: Float = 0f,
    /** Map pixel at the center of the viewport. */
    val center: Offset = Offset.Zero,
) {
    /** Converts a map pixel to screen pixels of a viewport of the given [size]. */
    fun screenPoint(mapPoint: Offset, size: Size): Offset {
        val dx = (mapPoint.x - center.x) * scale
        val dy = (mapPoint.y - center.y) * scale
        val cosine = cos(rotation)
        val sine = sin(rotation)
        return Offset(size.width / 2 + dx * cosine - dy * sine, size.height / 2 + dx * sine + dy * cosine)
    }

    /** Converts screen pixels of a viewport of the given [size] to a map pixel. */
    fun mapPoint(screenPoint: Offset, size: Size): Offset {
        val vector = mapVector(Offset(screenPoint.x - size.width / 2, screenPoint.y - size.height / 2))
        return Offset(center.x + vector.x, center.y + vector.y)
    }

    /** Converts a translation in screen pixels to map pixels, taking the rotation into account. */
    fun mapVector(screenVector: Offset): Offset {
        val dx = screenVector.x / maxOf(scale, 0.0001f)
        val dy = screenVector.y / maxOf(scale, 0.0001f)
        val cosine = cos(-rotation)
        val sine = sin(-rotation)
        return Offset(dx * cosine - dy * sine, dx * sine + dy * cosine)
    }

    /** Moves the center so that [mapPoint] lands on [screenPoint]. */
    fun anchored(mapPoint: Offset, screenPoint: Offset, size: Size): MapCamera {
        val vector = mapVector(Offset(screenPoint.x - size.width / 2, screenPoint.y - size.height / 2))
        return copy(center = Offset(mapPoint.x - vector.x, mapPoint.y - vector.y))
    }

    /** Guards against NaN and infinity, which gestures occasionally produce. */
    val isValid: Boolean
        get() = scale.isFinite() && scale > 0 && rotation.isFinite() && center.x.isFinite() && center.y.isFinite()

    /** Moves the map on screen by [vector] pixels. */
    fun translated(vector: Offset): MapCamera {
        val delta = mapVector(vector)
        return copy(center = Offset(center.x - delta.x, center.y - delta.y))
    }

    /** Bounding rectangle of [bounds] on screen, also for a rotated map. */
    fun screenRect(bounds: Rect, size: Size): Rect {
        val corners = listOf(bounds.topLeft, bounds.topRight, bounds.bottomRight, bounds.bottomLeft).map { screenPoint(it, size) }
        return Rect(corners.minOf { it.x }, corners.minOf { it.y }, corners.maxOf { it.x }, corners.maxOf { it.y })
    }

    /**
     * How far [bounds] is moved on screen beyond the allowed position. Any position is allowed in which no
     * outer edge of [bounds] lies inside [frame]. If the map is smaller than [frame] along an axis, only the
     * centered position is allowed there.
     */
    fun overscroll(bounds: Rect, frame: Rect, size: Size): Offset {
        if (bounds.isEmpty) return Offset.Zero
        val onScreen = screenRect(bounds, size)
        // Overscroll along one axis: a map smaller than the frame must be centered, a larger one must cover
        // the frame.
        fun axis(minValue: Float, length: Float, frameMin: Float, frameLength: Float): Float {
            if (length < frameLength) return minValue - (frameMin + (frameLength - length) / 2)
            val lowest = frameMin + frameLength - length
            return minValue - minOf(maxOf(minValue, lowest), frameMin)
        }
        return Offset(
            axis(onScreen.left, onScreen.width, frame.left, frame.width),
            axis(onScreen.top, onScreen.height, frame.top, frame.height),
        )
    }

    /**
     * Whether both cameras show practically the same view: within 2 % zoom, 0.01 rad rotation and 2 screen
     * pixels of offset.
     */
    fun isClose(other: MapCamera): Boolean =
        abs(scale - other.scale) / maxOf(other.scale, 0.0001f) < 0.02f &&
            abs(normalizedRotation(rotation - other.rotation)) < 0.01f &&
            abs(center.x - other.center.x) * scale < 2 &&
            abs(center.y - other.center.y) * scale < 2

    companion object {
        /** Camera that fits [bounds] completely into the viewport with some margin. */
        fun fitting(bounds: Rect, size: Size, rotation: Float, margin: Float = 0.9f): MapCamera {
            val cosine = abs(cos(rotation))
            val sine = abs(sin(rotation))
            val rotatedWidth = maxOf(1f, bounds.width * cosine + bounds.height * sine)
            val rotatedHeight = maxOf(1f, bounds.width * sine + bounds.height * cosine)
            val scale = minOf(size.width / rotatedWidth, size.height / rotatedHeight) * margin
            return MapCamera(scale = maxOf(scale, 0.01f), rotation = rotation, center = bounds.center)
        }

        /** Normalizes a rotation to (-π, π]. */
        fun normalizedRotation(rotation: Float): Float {
            var value = rotation % (2 * PI.toFloat())
            if (value <= -PI.toFloat()) value += 2 * PI.toFloat()
            if (value > PI.toFloat()) value -= 2 * PI.toFloat()
            return value
        }

        /** Allows fitting and zooming to be animated smoothly. */
        val VectorConverter = TwoWayConverter<MapCamera, AnimationVector4D>(
            convertToVector = { AnimationVector4D(it.scale, it.rotation, it.center.x, it.center.y) },
            convertFromVector = { MapCamera(it.v1, it.v2, Offset(it.v3, it.v4)) },
        )
    }
}
