// Map endpoints, restrictions and annotations, plus the store that holds the complete map with live updates
// while it is displayed.
// iOS counterpart: Karte/ValetudoMapStore.swift.

package de.moritzclauss.kyklop.karte

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.moritzclauss.kyklop.main.CleaningZonePoints
import de.moritzclauss.kyklop.main.MapCoordinate
import de.moritzclauss.kyklop.main.RobotConfiguration
import de.moritzclauss.kyklop.main.UiText
import de.moritzclauss.kyklop.main.ValetudoClient
import de.moritzclauss.kyklop.main.ValetudoHTTP
import de.moritzclauss.kyklop.main.valetudoDisplayDescription
import java.net.SocketTimeoutException
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A virtual wall as used by `CombinedVirtualRestrictionsCapability`. */
@Serializable
data class ValetudoVirtualWall(val points: ValetudoLinePoints) {
    val id: String get() = "wall-${points.pA.x}-${points.pA.y}-${points.pB.x}-${points.pB.y}"
}

/** Start and end point of a line in centimeters. */
@Serializable
data class ValetudoLinePoints(val pA: MapCoordinate, val pB: MapCoordinate)

/** A rectangular restricted zone; `type` is e.g. `regular` or `mop`. */
@Serializable
data class ValetudoRestrictedZone(val points: CleaningZonePoints, val type: String) {
    val id: String get() = "$type-${points.pA.x}-${points.pA.y}-${points.pC.x}-${points.pC.y}"
}

/** All virtual walls and restricted zones; Valetudo replaces the complete set on every write. */
@Serializable
data class ValetudoVirtualRestrictions(
    val virtualWalls: List<ValetudoVirtualWall>,
    val restrictedZones: List<ValetudoRestrictedZone>,
)

/** A map annotation such as a carpet, threshold or ramp. */
@Serializable
data class ValetudoMapAnnotation(val type: String, val points: List<MapCoordinate>) {
    val id: String get() = "$type-${points.joinToString("-") { "${it.x},${it.y}" }}"
}

/** Restricted zone types the robot supports. */
@Serializable
data class VirtualRestrictionProperties(val supportedRestrictedZoneTypes: List<String>)

/** Annotation types the robot supports. */
@Serializable
data class MapAnnotationProperties(val supportedAnnotationTypes: List<String>)

/** Floor materials the robot supports for segments. */
@Serializable
data class SegmentMaterialProperties(val supportedMaterials: List<String>)

/** Body of `MapSegmentEditCapability` for joining two segments. */
@Serializable
private data class JoinSegmentsRequest(
    val action: String,
    @SerialName("segment_a_id") val segmentAId: String,
    @SerialName("segment_b_id") val segmentBId: String,
)

/** Body of `MapSegmentEditCapability` for splitting a segment along a line in centimeters. */
@Serializable
private data class SplitSegmentRequest(
    val action: String,
    @SerialName("segment_id") val segmentId: String,
    val pA: MapCoordinate,
    val pB: MapCoordinate,
)

/** Body of `MapSegmentRenameCapability`. */
@Serializable
private data class RenameSegmentRequest(
    val action: String,
    @SerialName("segment_id") val segmentId: String,
    val name: String,
)

/** Body of `MapSegmentMaterialControlCapability`. */
@Serializable
private data class SegmentMaterialRequest(
    val action: String,
    @SerialName("segment_id") val segmentId: String,
    val material: String,
)

// Map endpoints. Like all other requests, they go through ValetudoHTTP.

suspend fun ValetudoClient.fetchMap(configuration: RobotConfiguration): ValetudoMap {
    // The map can be several megabytes and needs more time than other responses.
    val text = ValetudoHTTP.send(ValetudoHTTP.request("api/v2/robot/state/map", configuration), timeout = 60.seconds)
    return withContext(Dispatchers.Default) { ValetudoMap.decode(text) }
}

/** Joins two neighboring segments into one; Valetudo assigns new segment IDs afterwards. */
suspend fun ValetudoClient.joinSegments(firstID: String, secondID: String, configuration: RobotConfiguration) =
    ValetudoHTTP.sendJSON(
        "api/v2/robot/capabilities/MapSegmentEditCapability",
        "PUT",
        JoinSegmentsRequest("join_segments", firstID, secondID),
        configuration,
    )

/** Splits a segment along the line from [start] to [end] in centimeters. */
suspend fun ValetudoClient.splitSegment(id: String, start: MapCoordinate, end: MapCoordinate, configuration: RobotConfiguration) =
    ValetudoHTTP.sendJSON(
        "api/v2/robot/capabilities/MapSegmentEditCapability",
        "PUT",
        SplitSegmentRequest("split_segment", id, start, end),
        configuration,
    )

/** Renames a segment. */
suspend fun ValetudoClient.renameSegment(id: String, name: String, configuration: RobotConfiguration) =
    ValetudoHTTP.sendJSON(
        "api/v2/robot/capabilities/MapSegmentRenameCapability",
        "PUT",
        RenameSegmentRequest("rename_segment", id, name),
        configuration,
    )

/** Sets a segment's floor material. */
suspend fun ValetudoClient.setSegmentMaterial(id: String, material: String, configuration: RobotConfiguration) =
    ValetudoHTTP.sendJSON(
        "api/v2/robot/capabilities/MapSegmentMaterialControlCapability",
        "PUT",
        SegmentMaterialRequest("set_material", id, material),
        configuration,
    )

/** Restricted zone types supported by the robot. */
suspend fun ValetudoClient.virtualRestrictionProperties(configuration: RobotConfiguration): VirtualRestrictionProperties =
    ValetudoHTTP.get("api/v2/robot/capabilities/CombinedVirtualRestrictionsCapability/properties", configuration)

/** Replaces all virtual walls and restricted zones at once. */
suspend fun ValetudoClient.setVirtualRestrictions(restrictions: ValetudoVirtualRestrictions, configuration: RobotConfiguration) =
    ValetudoHTTP.sendJSON("api/v2/robot/capabilities/CombinedVirtualRestrictionsCapability", "PUT", restrictions, configuration)

/** Replaces all map annotations at once. */
suspend fun ValetudoClient.setMapAnnotations(annotations: List<ValetudoMapAnnotation>, configuration: RobotConfiguration) =
    ValetudoHTTP.sendJSON("api/v2/robot/capabilities/MapAnnotationsCapability", "PUT", annotations, configuration)

/** Annotation types supported by the robot. */
suspend fun ValetudoClient.mapAnnotationProperties(configuration: RobotConfiguration): MapAnnotationProperties =
    ValetudoHTTP.get("api/v2/robot/capabilities/MapAnnotationsCapability/properties", configuration)

/** Floor materials supported by the robot. */
suspend fun ValetudoClient.segmentMaterialProperties(configuration: RobotConfiguration): SegmentMaterialProperties =
    ValetudoHTTP.get("api/v2/robot/capabilities/MapSegmentMaterialControlCapability/properties", configuration)

/** Photo of a detected obstacle as JPEG or PNG data. */
suspend fun ValetudoClient.obstacleImage(id: String, configuration: RobotConfiguration): ByteArray {
    val request = ValetudoHTTP.request("api/v2/robot/capabilities/ObstacleImagesCapability/img/$id", configuration)
    return ValetudoHTTP.stream(request, 60.seconds).use { response ->
        withContext(Dispatchers.IO) { response.body.bytes() }
    }
}

/**
 * Live map updates via server-sent events. The stream stays silent while the map does not change, e.g. while
 * docked; after 300 s without data it ends with a timeout.
 */
fun ValetudoClient.mapEvents(configuration: RobotConfiguration): Flow<ValetudoMap> = flow {
    val request = ValetudoHTTP.request("api/v2/robot/state/map/sse", configuration)
        .newBuilder().header("Accept", "text/event-stream").build()
    ValetudoHTTP.stream(request, 300.seconds).use { response ->
        val source = response.body.source()
        var event = ""
        val dataLines = mutableListOf<String>()
        while (true) {
            currentCoroutineContext().ensureActive()
            // readUtf8Line also returns empty lines, which mark the end of an event in SSE.
            val line = source.readUtf8Line() ?: break
            when {
                line.isEmpty() -> {
                    if (event == "MapUpdated") {
                        val map = runCatching { ValetudoMap.decode(dataLines.joinToString("\n")) }.getOrNull()
                        emit(map ?: fetchMap(configuration))
                    }
                    event = ""
                    dataLines.clear()
                }
                line.startsWith("event:") -> event = line.removePrefix("event:").trim()
                line.startsWith("data:") -> dataLines += line.removePrefix("data:").trim()
            }
        }
    }
}.flowOn(Dispatchers.IO)

/**
 * Holds the complete map including live updates, but only while it is displayed. [onMapChange] reports every
 * new map so derived data such as the room list stays in sync.
 */
class ValetudoMapStore(
    private val configuration: RobotConfiguration,
    private val onMapChange: (ValetudoMap) -> Unit = {},
) {
    /** Current map; `null` until it has been loaded. */
    var map by mutableStateOf<ValetudoMap?>(null); private set
    /** Capabilities of the robot, loaded together with the map. */
    var capabilities by mutableStateOf<Set<String>>(emptySet()); private set
    var isLoading by mutableStateOf(false); private set
    var errorMessage by mutableStateOf<UiText?>(null); private set

    private val client = ValetudoClient()

    /** Loads map and capabilities, then listens for updates until the coroutine is cancelled. */
    suspend fun start() {
        if (isLoading) return
        isLoading = true
        try {
            coroutineScope {
                val loadedMap = async { client.fetchMap(configuration) }
                val loadedCapabilities = async { client.fetchCapabilities(configuration) }
                capabilities = loadedCapabilities.await()
                apply(loadedMap.await())
            }
            errorMessage = null
            // As in iOS, isLoading stays set during live updates; this prevents a second start.
            listenForUpdates()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            errorMessage = error.valetudoDisplayDescription
        } finally {
            isLoading = false
        }
    }

    /** Reloads the map once, e.g. after an edit. */
    suspend fun refresh() {
        try {
            apply(client.fetchMap(configuration))
            errorMessage = null
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            errorMessage = error.valetudoDisplayDescription
        }
    }

    /** Follows the live updates and reconnects with increasing delay after errors. */
    private suspend fun listenForUpdates() {
        var retryDelay = 1.0
        while (currentCoroutineContext().isActive) {
            try {
                client.mapEvents(configuration).collect { updatedMap ->
                    apply(updatedMap)
                    errorMessage = null
                    retryDelay = 1.0
                }
                retryDelay = 1.0
            } catch (error: CancellationException) {
                throw error
            } catch (_: SocketTimeoutException) {
                // No update within the timeout: the map is idle, so reconnect immediately.
                continue
            } catch (error: Exception) {
                errorMessage = error.valetudoDisplayDescription
                delay(retryDelay.seconds)
                retryDelay = minOf(retryDelay * 2, 30.0)
            }
        }
    }

    /** Sets a map for previews and screenshot tests, without network access. */
    @androidx.annotation.VisibleForTesting
    internal fun setPreviewMap(map: ValetudoMap, capabilities: Set<String>) {
        this.capabilities = capabilities
        apply(map)
    }

    /** Stores a new map and reports it. */
    private fun apply(updatedMap: ValetudoMap) {
        map = updatedMap
        onMapChange(updatedMap)
    }
}
