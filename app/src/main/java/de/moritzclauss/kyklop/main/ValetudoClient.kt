// Data models and endpoints of the Valetudo API, credential storage and the shared connection state. The map
// endpoints live in karte/ValetudoMapStore.kt, as in iOS.
// iOS counterpart: Main/ValetudoClient.swift.

package de.moritzclauss.kyklop.main

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.moritzclauss.kyklop.R
import de.moritzclauss.kyklop.karte.MapSelectionMode
import de.moritzclauss.kyklop.karte.ValetudoMap
import de.moritzclauss.kyklop.karte.ValetudoMapAnnotation
import de.moritzclauss.kyklop.karte.ValetudoVirtualRestrictions
import de.moritzclauss.kyklop.karte.joinSegments
import de.moritzclauss.kyklop.karte.renameSegment
import de.moritzclauss.kyklop.karte.setMapAnnotations
import de.moritzclauss.kyklop.karte.setSegmentMaterial
import de.moritzclauss.kyklop.karte.setVirtualRestrictions
import de.moritzclauss.kyklop.karte.splitSegment
import java.io.InterruptedIOException
import java.net.SocketException
import java.net.UnknownHostException
import java.security.KeyStore
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray

/** Address and sign-in for one robot. */
data class RobotConfiguration(
    val address: String,
    val username: String,
    val password: String,
) {
    companion object
}

/** Current robot state assembled from the attributes of `/api/v2/robot/state/attributes`. */
data class RobotSnapshot(
    val batteryLevel: Int,
    val status: String,
    /** Additional status flag such as `resumable`. */
    val statusFlag: String?,
    val batteryState: String?,
    /** Selected preset values keyed by preset type, e.g. `fan_speed`. */
    val selectedPresets: Map<String, String>,
    val dockStatus: String?,
    val dockComponents: List<DockComponent>,
    val mopAttached: Boolean,
)

/** State of a dock component such as the dust bag or a water tank. */
data class DockComponent(val type: String, val value: String) {
    val id: String get() = type
}

/** Capabilities and preset values the robot offers. */
data class RobotControls(
    val capabilities: Set<String>,
    val operationModes: List<String>,
    val fanSpeeds: List<String>,
    val waterGrades: List<String>,
    /** Maximum number of passes for room and zone cleaning; 1 as long as Valetudo reports none. */
    val maxSegmentIterations: Int = 1,
    val maxZoneIterations: Int = 1,
) {
    companion object {
        val empty = RobotControls(emptySet(), emptyList(), emptyList(), emptyList())
    }
}

/** Allowed passes from the properties of `MapSegmentationCapability` and `ZoneCleaningCapability`. */
@Serializable
private data class CleaningIterationProperties(val iterationCount: Range) {
    @Serializable data class Range(val min: Int, val max: Int)
}

/** Do Not Disturb period as provided by `DoNotDisturbCapability`. Valetudo stores the times in UTC. */
@Serializable
data class DoNotDisturbConfiguration(val enabled: Boolean, val start: Time, val end: Time) {
    @Serializable data class Time(val hour: Int, val minute: Int)

    /** Converts the period from UTC to local time for display and editing. */
    fun convertedFromUTCToLocal(offsetMinutes: Int = currentUTCOffsetMinutes()) = shifted(offsetMinutes)
    /** Converts the period from local time back to UTC for Valetudo. */
    fun convertedFromLocalToUTC(offsetMinutes: Int = currentUTCOffsetMinutes()) = shifted(-offsetMinutes)

    /** A period spanning midnight is the normal case, not an input error. */
    val endsNextDay: Boolean
        get() = end.hour * 60 + end.minute <= start.hour * 60 + start.minute

    /** Shifts both times by the offset, wrapping around midnight. */
    private fun shifted(offsetMinutes: Int): DoNotDisturbConfiguration {
        fun shift(time: Time): Time {
            val minutes = Math.floorMod(time.hour * 60 + time.minute + offsetMinutes, 1_440)
            return Time(minutes / 60, minutes % 60)
        }
        return copy(start = shift(start), end = shift(end))
    }
}

/** Properties of selection options. Valetudo names the value list differently per capability. */
@Serializable
data class SelectionOptionProperties(
    val supportedModes: List<String>? = null,
    val supportedIntervals: List<String>? = null,
    val supportedRoutes: List<String>? = null,
    val supportedTemperatures: List<String>? = null,
    val supportedDurations: List<String>? = null,
) {
    val supportedValues: List<String>
        get() = supportedModes ?: supportedIntervals ?: supportedRoutes ?: supportedTemperatures ?: supportedDurations
            ?: emptyList()
}

/**
 * A value in a capability's state; Valetudo uses booleans, numbers or strings depending on the capability.
 */
@Serializable(with = RobotOptionValueSerializer::class)
sealed interface RobotOptionValue {
    data class BooleanValue(val value: Boolean) : RobotOptionValue
    data class NumberValue(val value: Double) : RobotOptionValue
    data class StringValue(val value: String) : RobotOptionValue

    val rawValue: String
        get() = when (this) {
            is BooleanValue -> if (value) "true" else "false"
            is NumberValue -> NumberFormat.getInstance().apply {
                minimumFractionDigits = 0
                maximumFractionDigits = 2
            }.format(value)
            is StringValue -> value
        }

    val doubleValue: Double?
        get() = when (this) {
            is NumberValue -> value
            is StringValue -> value.toDoubleOrNull()
            is BooleanValue -> null
        }
}

/** Reads booleans, numbers and strings in this order, like the Swift decoder. */
object RobotOptionValueSerializer : KSerializer<RobotOptionValue> {
    override val descriptor = PrimitiveSerialDescriptor("RobotOptionValue", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): RobotOptionValue {
        val element = (decoder as JsonDecoder).decodeJsonElement()
        val primitive = element as? JsonPrimitive ?: throw SerializationException("Unsupported option value")
        if (!primitive.isString) {
            primitive.booleanOrNull?.let { return RobotOptionValue.BooleanValue(it) }
            primitive.doubleOrNull?.let { return RobotOptionValue.NumberValue(it) }
        }
        return RobotOptionValue.StringValue(primitive.content)
    }

    override fun serialize(encoder: Encoder, value: RobotOptionValue) {
        encoder.encodeString(value.rawValue)
    }
}

/** Body of `SpeakerVolumeControlCapability`; the volume ranges from 0 to 100. */
@Serializable
private data class SpeakerVolumeRequest(val action: String = "set_volume", val value: Int)

/** Manufacturer and model from `/api/v2/robot`. */
@Serializable
data class RobotInfo(val manufacturer: String, val modelName: String)

/**
 * A total or current statistic; `type` is `count`, `time` (seconds) or `area` (square centimeters). Title and
 * formatted value come from [ValetudoDisplayText.statisticTitle] and [ValetudoDisplayText.statisticValue].
 */
@Serializable
data class RobotStatistic(val type: String, val value: Double) {
    val id: String get() = type
}

/** Answer to an event that asks for a decision, e.g. `PendingMapChangeValetudoEvent`. */
@Serializable
private data class EventInteractionRequest(val interaction: String)

/** Response of `/api/v2/valetudo/version`. */
@Serializable
private data class ValetudoVersion(val release: String)

/** State of Valetudo's updater; `kind` is the state class name from `__class`. */
@Serializable
data class ValetudoUpdaterState(
    @SerialName("__class") val kind: String,
    val busy: Boolean,
    val currentVersion: String? = null,
    val version: String? = null,
    val changelog: String? = null,
    val message: String? = null,
) {
    /** An update was found and waits for approval to download. */
    val updateAvailable: Boolean
        get() = kind == "ValetudoUpdaterApprovalPendingState" && version != null
}

/** Updater command such as `check`, `download` or `apply`. */
@Serializable
private data class ValetudoUpdaterAction(val action: String)

/** Errors of the update check via the robot's updater. */
private class ValetudoUpdaterCheckException(val text: UiText) : Exception()

/** A point on the map in centimeters, as used by the Valetudo API. */
@Serializable
data class MapCoordinate(val x: Double, val y: Double)

/** A rectangular cleaning zone. */
@Serializable
data class CleaningZone(val points: CleaningZonePoints)

/** The four corners of a rectangle, clockwise from the top left. */
@Serializable
data class CleaningZonePoints(
    val pA: MapCoordinate,
    val pB: MapCoordinate,
    val pC: MapCoordinate,
    val pD: MapCoordinate,
)

/** Room of the current map as provided by `MapSegmentationCapability`. */
@Serializable
data class RobotSegment(val id: String, val name: String? = null)

/** A Valetudo timer. Time and weekdays are in UTC as stored by Valetudo. */
@Serializable
data class RobotTimer(
    val id: String,
    val label: String? = null,
    val enabled: Boolean,
    /** Weekdays from 0 (Sunday) to 6 (Saturday). */
    val dow: List<Int>,
    val hour: Int,
    val minute: Int,
    val action: RobotTimerAction,
    @SerialName("pre_actions") val preActions: List<RobotTimerPreAction> = emptyList(),
) {
    companion object
}

/** What the timer runs: `full_cleanup` or `segment_cleanup`. */
@Serializable
data class RobotTimerAction(
    val type: String,
    val params: RobotTimerActionParameters,
)

/**
 * Parameters of a timer action. The preset fields are only used while editing and are sent to Valetudo as
 * pre-actions instead.
 */
@Serializable
data class RobotTimerActionParameters(
    @SerialName("segment_ids") val segmentIds: List<String>? = null,
    val iterations: Int? = null,
    @SerialName("custom_order") val customOrder: Boolean? = null,
    val operationMode: String? = null,
    val fanSpeed: String? = null,
    val waterGrade: String? = null,
)

/** A preset applied before the timer action runs, e.g. `fan_speed_control`. */
@Serializable
data class RobotTimerPreAction(
    val type: String,
    val params: RobotTimerPreActionParameters,
)

/** The preset value a pre-action applies. */
@Serializable
data class RobotTimerPreActionParameters(val value: String? = null)

/** Timer actions and pre-actions the robot supports. */
@Serializable
data class RobotTimerProperties(
    val supportedActions: List<String>,
    val supportedPreActions: List<String>,
)

/** A quirk; missing fields are filled with fallback values, as in iOS. */
data class RobotQuirk(
    val id: String,
    val title: String,
    val description: String,
    val value: String,
    val options: List<String>,
) {
    companion object {
        fun from(element: JsonObject): RobotQuirk {
            fun text(key: String) = (element[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
            val id = text("id") ?: UUID.randomUUID().toString()
            val options = runCatching {
                element["options"]?.jsonArray?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
            }.getOrNull()
            return RobotQuirk(
                id = id,
                title = text("title") ?: id,
                description = text("description") ?: "",
                value = text("value") ?: "",
                options = options ?: emptyList(),
            )
        }
    }
}

/** A consumable with its remaining life; `maxValue` comes from the capability properties. */
@Serializable
data class RobotConsumable(
    val type: String,
    val subType: String? = null,
    val remaining: ConsumableRemaining,
    val maxValue: Double? = null,
) {
    val id: String get() = "$type-${subType ?: ""}"
}

/** Remaining life in the unit Valetudo reports, e.g. `minutes`. */
@Serializable
data class ConsumableRemaining(val value: Double, val unit: String)

/** Properties of `ConsumableMonitoringCapability`. */
@Serializable
private data class ConsumableProperties(val availableConsumables: List<ConsumableMetadata>)

/** Maximum value of a consumable; matched to its state via type and subtype. */
@Serializable
private data class ConsumableMetadata(
    val type: String,
    val subType: String? = null,
    val maxValue: Double? = null,
) {
    val id: String get() = "$type-${subType ?: ""}"
}

/** A Valetudo event; `kind` is the event class name from `__class`. */
@Serializable
data class RobotEvent(
    val id: String,
    val timestamp: String,
    val type: String? = null,
    val subType: String? = null,
    @SerialName("__class") val kind: String,
    val message: String? = null,
    val description: String? = null,
    val reason: String? = null,
    val processed: Boolean,
    val previousVersion: String? = null,
    val newVersion: String? = null,
) {
    val date: Instant?
        get() = runCatching { Instant.parse(timestamp) }.getOrNull()
}

/** Depending on the version, Valetudo returns events as an object keyed by ID or as a list. */
private fun decodeEvents(text: String): List<RobotEvent> {
    val element = ValetudoHTTP.decode<JsonElement>(text)
    return try {
        when (element) {
            is JsonObject -> element.values.map { ValetudoHTTP.json.decodeFromJsonElement<RobotEvent>(it) }
            is JsonArray -> ValetudoHTTP.json.decodeFromJsonElement<List<RobotEvent>>(element)
            else -> throw ValetudoConnectionError.InvalidResponse()
        }
    } catch (error: IllegalArgumentException) {
        throw ValetudoConnectionError.InvalidResponse(error)
    }
}

/**
 * The robot was not reachable, e.g. because the device is not on the home network. Corresponds to the iOS
 * URLErrors notConnectedToInternet, networkConnectionLost, cannotFindHost, cannotConnectToHost,
 * dnsLookupFailed and timedOut.
 */
val Throwable.isValetudoConnectionFailure: Boolean
    get() = this is UnknownHostException || this is SocketException || this is InterruptedIOException

/**
 * Text for errors in the interface. For network problems the app cannot tell whether the device is outside the
 * home network or the robot itself is unreachable, so the hint names both.
 */
val Throwable.valetudoDisplayDescription: UiText
    get() = when {
        this is ValetudoConnectionError -> text
        isValetudoConnectionFailure -> UiText.Resource(R.string.error_connection_homeNetwork)
        else -> message?.let { UiText.Raw(it) } ?: UiText.Resource(R.string.error_connection_invalidResponse)
    }

/** Errors while talking to the Valetudo API. */
sealed class ValetudoConnectionError(val text: UiText, cause: Throwable? = null) : Exception(cause) {
    class InvalidAddress : ValetudoConnectionError(UiText.Resource(R.string.error_connection_invalidAddress))
    class InvalidResponse(cause: Throwable? = null) :
        ValetudoConnectionError(UiText.Resource(R.string.error_connection_invalidResponse), cause)
    class AuthenticationRequired : ValetudoConnectionError(UiText.Resource(R.string.error_connection_authentication))
    class ServerError(val statusCode: Int) :
        ValetudoConnectionError(UiText.Resource(R.string.error_connection_httpStatus, statusCode))
    class MissingBatteryState : ValetudoConnectionError(UiText.Resource(R.string.error_connection_missingBattery))
}

/** Endpoints of the Valetudo REST API (`/api/v2`). Requests go through [ValetudoHTTP]. */
class ValetudoClient {
    /**
     * Reads the state attributes with the short status timeout. Without a battery attribute the response does
     * not count as a valid robot state.
     */
    suspend fun fetchSnapshot(configuration: RobotConfiguration): RobotSnapshot {
        val attributes: List<StateAttribute> = get("api/v2/robot/state/attributes", configuration, ValetudoHTTP.statusTimeout)
        val battery = attributes.firstOrNull { it.kind == "BatteryStateAttribute" }
        val batteryLevel = battery?.level ?: throw ValetudoConnectionError.MissingBatteryState()
        val status = attributes.firstOrNull { it.kind == "StatusStateAttribute" }

        val presets = attributes.mapNotNull { attribute ->
            if (attribute.kind != "PresetSelectionStateAttribute") return@mapNotNull null
            val type = attribute.type ?: return@mapNotNull null
            val value = attribute.value ?: return@mapNotNull null
            type to value
        }.toMap()
        val components = attributes.mapNotNull { attribute ->
            if (attribute.kind != "DockComponentStateAttribute") return@mapNotNull null
            val type = attribute.type ?: return@mapNotNull null
            val value = attribute.value ?: return@mapNotNull null
            DockComponent(type, value)
        }
        return RobotSnapshot(
            batteryLevel = batteryLevel.coerceIn(0, 100),
            status = status?.value ?: "unknown",
            statusFlag = status?.flag,
            batteryState = battery.flag,
            selectedPresets = presets,
            dockStatus = attributes.firstOrNull { it.kind == "DockStatusStateAttribute" }?.value,
            dockComponents = components,
            mopAttached = attributes.firstOrNull { it.kind == "AttachmentStateAttribute" && it.type == "mop" }?.attached == true,
        )
    }

    /** Loads capabilities, then preset lists and pass limits of the supported capabilities in parallel. */
    suspend fun fetchControls(configuration: RobotConfiguration): RobotControls = coroutineScope {
        val capabilities = fetchCapabilities(configuration)
        val modes = async { fetchPresetsIfAvailable("OperationModeControlCapability", capabilities, configuration) }
        val fans = async { fetchPresetsIfAvailable("FanSpeedControlCapability", capabilities, configuration) }
        val water = async { fetchPresetsIfAvailable("WaterUsageControlCapability", capabilities, configuration) }
        val segmentIterations = async { fetchMaxIterationsIfAvailable("MapSegmentationCapability", capabilities, configuration) }
        val zoneIterations = async { fetchMaxIterationsIfAvailable("ZoneCleaningCapability", capabilities, configuration) }
        RobotControls(
            capabilities, modes.await(), fans.await(), water.await(),
            maxSegmentIterations = segmentIterations.await(),
            maxZoneIterations = zoneIterations.await(),
        )
    }

    /** Older Valetudo versions report no passes; the limit then stays at one. */
    private suspend fun fetchMaxIterationsIfAvailable(
        capability: String,
        capabilities: Set<String>,
        configuration: RobotConfiguration,
    ): Int {
        if (capability !in capabilities) return 1
        val properties = runCatchingNonCancellation {
            get<CleaningIterationProperties>("api/v2/robot/capabilities/$capability/properties", configuration)
        } ?: return 1
        return maxOf(properties.iterationCount.max, 1)
    }

    suspend fun fetchCapabilities(configuration: RobotConfiguration): Set<String> =
        get<List<String>>("api/v2/robot/capabilities", configuration).toSet()

    /** Rooms without the full map; sufficient for selection lists and full cleaning. */
    suspend fun fetchSegments(configuration: RobotConfiguration): List<RobotSegment> =
        get("api/v2/robot/capabilities/MapSegmentationCapability", configuration)

    suspend fun fetchRobotInfo(configuration: RobotConfiguration): RobotInfo =
        get("api/v2/robot", configuration)

    suspend fun fetchValetudoVersion(configuration: RobotConfiguration): String =
        get<ValetudoVersion>("api/v2/valetudo/version", configuration).release

    suspend fun fetchUpdaterState(configuration: RobotConfiguration): ValetudoUpdaterState =
        get("api/v2/updater/state", configuration)

    suspend fun performUpdaterAction(action: String, configuration: RobotConfiguration) =
        sendJSON("api/v2/updater", "PUT", ValetudoUpdaterAction(action), configuration)

    suspend fun fetchTotalStatistics(configuration: RobotConfiguration): List<RobotStatistic> =
        get("api/v2/robot/capabilities/TotalStatisticsCapability", configuration)

    /** Statistics of the running or most recently finished cleanup. */
    suspend fun fetchCurrentStatistics(configuration: RobotConfiguration): List<RobotStatistic> =
        get("api/v2/robot/capabilities/CurrentStatisticsCapability", configuration)

    /** Valetudo returns timers as an object keyed by ID. */
    suspend fun fetchTimers(configuration: RobotConfiguration): List<RobotTimer> =
        get<Map<String, RobotTimer>>("api/v2/timers", configuration).values
            .sortedWith(compareBy<RobotTimer>({ it.hour }, { it.minute }, { it.id }))

    suspend fun fetchTimerProperties(configuration: RobotConfiguration): RobotTimerProperties =
        get("api/v2/timers/properties", configuration)

    suspend fun fetchQuirks(configuration: RobotConfiguration): List<RobotQuirk> =
        get<List<JsonObject>>("api/v2/robot/capabilities/QuirksCapability", configuration).map(RobotQuirk::from)

    /** Current state of a capability, e.g. `enabled` or `mode`. */
    suspend fun fetchRobotOptionState(capability: String, configuration: RobotConfiguration): Map<String, RobotOptionValue> =
        get("api/v2/robot/capabilities/$capability", configuration)

    suspend fun fetchSelectionOptionValues(capability: String, configuration: RobotConfiguration): List<String> =
        get<SelectionOptionProperties>("api/v2/robot/capabilities/$capability/properties", configuration).supportedValues

    /**
     * Consumable states combined with the maximum values from the capability properties. The properties are
     * optional; without them, no percentage can be computed.
     */
    suspend fun fetchConsumables(configuration: RobotConfiguration): List<RobotConsumable> = coroutineScope {
        val consumables = async {
            get<List<RobotConsumable>>("api/v2/robot/capabilities/ConsumableMonitoringCapability", configuration)
        }
        val properties = async {
            runCatchingNonCancellation {
                get<ConsumableProperties>("api/v2/robot/capabilities/ConsumableMonitoringCapability/properties", configuration)
            }
        }
        val states = consumables.await()
        val maximumValues = properties.await()?.availableConsumables
            ?.mapNotNull { metadata -> metadata.maxValue?.let { metadata.id to it } }?.toMap() ?: emptyMap()
        states.map { it.copy(maxValue = maximumValues[it.id]) }
    }

    /** Events sorted newest first. */
    suspend fun fetchEvents(configuration: RobotConfiguration): List<RobotEvent> {
        val text = ValetudoHTTP.send(ValetudoHTTP.request("api/v2/events", configuration))
        return decodeEvents(text).sortedByDescending { it.timestamp }
    }

    /** Answers an event that asks for a decision; [interaction] is `yes` or `no`. */
    suspend fun interactWithEvent(id: String, interaction: String, configuration: RobotConfiguration) =
        sendJSON("api/v2/events/$id/interact", "PUT", EventInteractionRequest(interaction), configuration)

    suspend fun selectPreset(preset: String, capability: String, configuration: RobotConfiguration) =
        sendJSON("api/v2/robot/capabilities/$capability/preset", "PUT", mapOf("name" to preset), configuration)

    /** Sends an action such as `start` or `home` to a capability. */
    suspend fun perform(action: String, capability: String, configuration: RobotConfiguration) =
        sendJSON("api/v2/robot/capabilities/$capability", "PUT", mapOf("action" to action), configuration)

    /** Sets a single field of a capability, e.g. `mode` or `enabled`. */
    suspend fun setRobotOption(capability: String, field: String, value: String, configuration: RobotConfiguration) =
        sendJSON("api/v2/robot/capabilities/$capability", "PUT", mapOf(field to value), configuration)

    suspend fun setSpeakerVolume(value: Int, configuration: RobotConfiguration) =
        sendJSON("api/v2/robot/capabilities/SpeakerVolumeControlCapability", "PUT", SpeakerVolumeRequest(value = value), configuration)

    suspend fun fetchDoNotDisturb(configuration: RobotConfiguration): DoNotDisturbConfiguration =
        get("api/v2/robot/capabilities/DoNotDisturbCapability", configuration)

    /** Expects times in UTC; [RobotConnection.setDoNotDisturb] converts them. */
    suspend fun setDoNotDisturb(dnd: DoNotDisturbConfiguration, configuration: RobotConfiguration) =
        sendJSON("api/v2/robot/capabilities/DoNotDisturbCapability", "PUT", dnd, configuration)

    suspend fun cleanSegments(ids: List<String>, iterations: Int, configuration: RobotConfiguration) {
        val body = SegmentCleaningCommand(action = "start_segment_action", segmentIds = ids, iterations = iterations)
        sendJSON("api/v2/robot/capabilities/MapSegmentationCapability", "PUT", body, configuration)
    }

    suspend fun cleanZone(zone: CleaningZone, iterations: Int, configuration: RobotConfiguration) {
        val body = ZoneCleaningCommand(action = "start_zones_action", zones = listOf(zone), iterations = iterations)
        sendJSON("api/v2/robot/capabilities/ZoneCleaningCapability", "PUT", body, configuration)
    }

    suspend fun goTo(coordinate: MapCoordinate, configuration: RobotConfiguration) =
        sendJSON("api/v2/robot/capabilities/GoToLocationCapability", "PUT", GoToCommand("goto", coordinate), configuration)

    suspend fun setQuirk(id: String, value: String, configuration: RobotConfiguration) =
        sendJSON("api/v2/robot/capabilities/QuirksCapability", "PUT", mapOf("id" to id, "value" to value), configuration)

    /** Creates a timer with POST or updates an existing one with PUT. */
    suspend fun saveTimer(timer: RobotTimer, isNew: Boolean, configuration: RobotConfiguration) {
        val path = if (isNew) "api/v2/timers" else "api/v2/timers/${timer.id}"
        sendJSON(path, if (isNew) "POST" else "PUT", TimerWriteRequest.from(timer), configuration)
    }

    suspend fun deleteTimer(id: String, configuration: RobotConfiguration) {
        ValetudoHTTP.send(ValetudoHTTP.request("api/v2/timers/$id", configuration, method = "DELETE"))
    }

    suspend fun executeTimer(id: String, configuration: RobotConfiguration) =
        sendJSON("api/v2/timers/$id/action", "PUT", mapOf("action" to "execute_now"), configuration)

    /** The consumable is addressed by type and, if present, subtype in the path. */
    suspend fun resetConsumable(consumable: RobotConsumable, configuration: RobotConfiguration) {
        var path = "api/v2/robot/capabilities/ConsumableMonitoringCapability/${consumable.type}"
        consumable.subType?.let { path += "/$it" }
        sendJSON(path, "PUT", mapOf("action" to "reset"), configuration)
    }

    /** Preset list of a capability; empty if the robot does not support it. */
    private suspend fun fetchPresetsIfAvailable(
        capability: String,
        capabilities: Set<String>,
        configuration: RobotConfiguration,
    ): List<String> {
        if (capability !in capabilities) return emptyList()
        return get("api/v2/robot/capabilities/$capability/presets", configuration)
    }

    private suspend inline fun <reified T> get(
        path: String,
        configuration: RobotConfiguration,
        timeout: kotlin.time.Duration = ValetudoHTTP.defaultTimeout,
    ): T = ValetudoHTTP.get(path, configuration, timeout)

    private suspend inline fun <reified Body> sendJSON(
        path: String,
        method: String,
        body: Body,
        configuration: RobotConfiguration,
    ) = ValetudoHTTP.sendJSON(path, method, body, configuration)
}

/** A state attribute; `kind` is the attribute class name from `__class`. */
@Serializable
private data class StateAttribute(
    @SerialName("__class") val kind: String,
    val type: String? = null,
    val level: Int? = null,
    val value: String? = null,
    val flag: String? = null,
    val attached: Boolean? = null,
)

/** Body of `MapSegmentationCapability` for cleaning rooms. */
@Serializable
private data class SegmentCleaningCommand(
    val action: String,
    @SerialName("segment_ids") val segmentIds: List<String>,
    val iterations: Int,
)

/** Body of `ZoneCleaningCapability`. */
@Serializable
private data class ZoneCleaningCommand(val action: String, val zones: List<CleaningZone>, val iterations: Int)

/** Body of `GoToLocationCapability`. */
@Serializable
private data class GoToCommand(val action: String, val coordinates: MapCoordinate)

/**
 * Timer body for writing: without ID, and without parameters Valetudo does not accept for the respective
 * action.
 */
@Serializable
private data class TimerWriteRequest(
    val label: String?,
    val enabled: Boolean,
    /** Weekdays from 0 (Sunday) to 6 (Saturday). */
    val dow: List<Int>,
    val hour: Int,
    val minute: Int,
    val action: RobotTimerAction,
    @SerialName("pre_actions") val preActions: List<RobotTimerPreAction>,
) {
    companion object {
        fun from(timer: RobotTimer): TimerWriteRequest {
            var params = timer.action.params
            if (timer.action.type == "full_cleanup") {
                params = params.copy(segmentIds = null, iterations = null, customOrder = null)
            }
            params = params.copy(operationMode = null, fanSpeed = null, waterGrade = null)
            return TimerWriteRequest(
                label = timer.label,
                enabled = timer.enabled,
                dow = timer.dow,
                hour = timer.hour,
                minute = timer.minute,
                action = timer.action.copy(params = params),
                preActions = timer.preActions,
            )
        }
    }
}

/** Like `try?` in Swift, but lets coroutine cancellation through. */
internal suspend fun <T> runCatchingNonCancellation(block: suspend () -> T): T? = try {
    block()
} catch (error: CancellationException) {
    throw error
} catch (_: Exception) {
    null
}

/**
 * Shared connection state of a robot (counterpart of the `@Observable` class in iOS). Its properties are
 * Compose snapshot state, so the interface updates automatically. All functions run on the main thread in the
 * [scope] of the owning ViewModel.
 */
class RobotConnection(
    /** ID of the robot in the [RobotStore]; key for all robot-specific settings. */
    val robotID: UUID,
    val configuration: RobotConfiguration,
    private val defaults: AppDefaults,
    private val scope: CoroutineScope,
    private val client: ValetudoClient = ValetudoClient(),
) {

    var snapshot by mutableStateOf<RobotSnapshot?>(null); private set
    private var controlsState by mutableStateOf(
        // Last known capabilities, so dependent entries do not only appear after loading. The preset lists
        // follow with the next successful request.
        RobotControls.empty.copy(capabilities = defaults.stringSet(RobotDefaultsKey.Capabilities.key(robotID)) ?: emptySet()),
    )
    var controls: RobotControls
        get() = controlsState
        private set(value) {
            controlsState = value
            defaults.setStringSet(RobotDefaultsKey.Capabilities.key(robotID), value.capabilities)
        }

    /** Rooms of the robot. The full map is only loaded by the map store while it is displayed. */
    private var segmentsState by mutableStateOf<List<RobotSegment>>(emptyList())
    var segments: List<RobotSegment>
        get() = segmentsState
        internal set(value) {
            segmentsState = value
            removeStaleSelectedSegments()
        }
    var robotInfo by mutableStateOf<RobotInfo?>(null); private set
    var lastKnownModelName by mutableStateOf(defaults.string(RobotDefaultsKey.ModelName.key(robotID))); private set
    var valetudoVersion by mutableStateOf<String?>(null); private set
    var nextValetudoVersion by mutableStateOf(defaults.string(RobotDefaultsKey.NextValetudoVersion.key(robotID))); private set
    var nextValetudoChangelog by mutableStateOf(defaults.string(RobotDefaultsKey.NextValetudoChangelog.key(robotID))); private set
    var updaterState by mutableStateOf<ValetudoUpdaterState?>(null); private set
    var isCheckingForUpdate by mutableStateOf(false); private set
    var isInstallingUpdate by mutableStateOf(false); private set
    /**
     * Start of the running update; limits the wait for the restart. Earlier versions stored only `true` here;
     * without a timestamp, the wait counts as finished.
     */
    private var updateRestartPendingSince: Long? = defaults.long(RobotDefaultsKey.UpdateRestartPending.key(robotID))
    var isWaitingForUpdateRestart by mutableStateOf(updateRestartPendingSince != null); private set
    var updaterErrorMessage by mutableStateOf<UiText?>(null); private set
    private var updateStartingVersion: String? = defaults.string(RobotDefaultsKey.UpdateStartingVersion.key(robotID))

    init {
        if (!isWaitingForUpdateRestart) finishWaitingForUpdateRestart()
    }
    var timers by mutableStateOf<List<RobotTimer>>(emptyList()); private set
    var timerProperties by mutableStateOf<RobotTimerProperties?>(null); private set
    var quirks by mutableStateOf<List<RobotQuirk>>(emptyList()); private set
    var robotOptionStates by mutableStateOf<Map<String, Map<String, RobotOptionValue>>>(emptyMap()); private set
    /** Values of selection options supported by the robot, keyed by capability. */
    var selectionOptionValues by mutableStateOf<Map<String, List<String>>>(emptyMap()); private set
    var consumables by mutableStateOf<List<RobotConsumable>>(emptyList()); private set
    var events by mutableStateOf<List<RobotEvent>>(emptyList()); private set
    /** `null` as long as the statistics have never been loaded. */
    var totalStatistics by mutableStateOf<List<RobotStatistic>?>(null); private set
    /** Statistics of the running or last cleanup; `null` as long as they have never been loaded. */
    var currentStatistics by mutableStateOf<List<RobotStatistic>?>(null); private set
    var isRefreshing by mutableStateOf(false); private set
    private var isRefreshingDetails = false
    var isSendingCommand by mutableStateOf(false); private set
    var isLoadingTimers by mutableStateOf(false); private set
    var isLoadingQuirks by mutableStateOf(false); private set
    var isLoadingConsumables by mutableStateOf(false); private set
    var isLoadingEvents by mutableStateOf(false); private set
    var eventsErrorMessage by mutableStateOf<UiText?>(null); private set
    var resettingConsumableID by mutableStateOf<String?>(null); private set
    var errorMessage by mutableStateOf<UiText?>(null); private set
    var commandErrorMessage by mutableStateOf<UiText?>(null); private set
    private var selectedSegmentIDsState by mutableStateOf(defaults.stringSet(RobotDefaultsKey.SelectedSegments.key(robotID)) ?: emptySet())
    /** Selected rooms; persisted per robot across app launches. */
    var selectedSegmentIDs: Set<String>
        get() = selectedSegmentIDsState
        set(value) {
            selectedSegmentIDsState = value
            defaults.setStringSet(RobotDefaultsKey.SelectedSegments.key(robotID), value)
        }

    private var cleaningIterationsState by mutableIntStateOf(maxOf(defaults.int(RobotDefaultsKey.CleaningIterations.key(robotID)) ?: 1, 1))
    /** Desired passes; limited to the maximum of the mode when starting ([cleaningIterations]). */
    var cleaningIterations: Int
        get() = cleaningIterationsState
        set(value) {
            cleaningIterationsState = value
            defaults.setInt(RobotDefaultsKey.CleaningIterations.key(robotID), value)
        }

    /** `null` as long as the period has not been loaded. Times in local time. */
    var doNotDisturb by mutableStateOf<DoNotDisturbConfiguration?>(null); private set

    var hiddenSegmentIDs by mutableStateOf(defaults.stringSet(RobotDefaultsKey.HiddenSegments.key(robotID)) ?: emptySet())
        private set

    /** Manually chosen room symbols keyed by segment ID; they override the name rules. */
    var segmentSymbols by mutableStateOf(loadSegmentSymbols()); private set

    var cleaningSelectionMode by mutableStateOf(MapSelectionMode.Rooms)
    var selectedZoneStart by mutableStateOf<MapCoordinate?>(null)
    var selectedZoneEnd by mutableStateOf<MapCoordinate?>(null)
    var selectedTarget by mutableStateOf<MapCoordinate?>(null)

    private var automaticUpdateCheckState by mutableStateOf(defaults.bool(RobotDefaultsKey.AutomaticUpdateCheck.key(robotID)))
    /**
     * Allows the automatic update check via the robot. Off by default so the app never triggers a request that
     * the robot forwards to GitHub without consent.
     */
    var isAutomaticUpdateCheckEnabled: Boolean
        get() = automaticUpdateCheckState
        set(value) {
            automaticUpdateCheckState = value
            defaults.setBool(RobotDefaultsKey.AutomaticUpdateCheck.key(robotID), value)
        }

    private var customNameState by mutableStateOf(defaults.string(RobotDefaultsKey.CustomName.key(robotID)) ?: "")
    var customName: String
        get() = customNameState
        set(value) {
            customNameState = value
            defaults.setString(RobotDefaultsKey.CustomName.key(robotID), value)
        }

    /** Custom name, otherwise the current or last known model name. */
    val displayName: String?
        get() {
            customName.trim().takeIf { it.isNotEmpty() }?.let { return it }
            robotInfo?.modelName?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
            return lastKnownModelName?.trim()?.takeIf { it.isNotEmpty() }
        }

    /** Name for headings: custom name, otherwise model name, otherwise a generic placeholder. */
    val robotTitle: UiText
        get() = displayName?.let { UiText.Raw(it) } ?: UiText.Resource(R.string.robot_defaultName)

    val visibleSegments: List<RobotSegment>
        get() = segments.filter { it.id !in hiddenSegmentIDs }

    /** IDs of all rooms that are not hidden. */
    val visibleSegmentIDs: Set<String>
        get() = visibleSegments.map { it.id }.toSet()

    /** Hides a room in the app or shows it again; hidden rooms are removed from the selection. */
    fun setSegmentHidden(id: String, hidden: Boolean) {
        updateHiddenSegmentIDs(if (hidden) hiddenSegmentIDs + id else hiddenSegmentIDs - id)
    }

    /** Sets a room's symbol; `null` returns to the automatic name rules. */
    fun setSegmentSymbol(id: String, symbol: String?) {
        updateSegmentSymbols(if (symbol == null) segmentSymbols - id else segmentSymbols + (id to symbol))
    }

    /** Maximum passes in the given mode; below 2, the selection is not offered. */
    fun maxCleaningIterations(mode: MapSelectionMode): Int = when (mode) {
        MapSelectionMode.Rooms -> controls.maxSegmentIterations
        MapSelectionMode.Zone -> controls.maxZoneIterations
        MapSelectionMode.Point -> 1
    }

    /** Passes a cleaning in the given mode actually starts with. */
    fun cleaningIterations(mode: MapSelectionMode): Int = minOf(cleaningIterations, maxCleaningIterations(mode))

    /** The stored selection may contain rooms that no longer exist after joining or splitting. */
    private fun removeStaleSelectedSegments() {
        if (segments.isEmpty()) return
        val stale = selectedSegmentIDs - segments.map { it.id }.toSet()
        if (stale.isNotEmpty()) selectedSegmentIDs = selectedSegmentIDs - stale
    }

    /** Stores the hidden rooms per robot and removes them from the selection. */
    private fun updateHiddenSegmentIDs(value: Set<String>) {
        hiddenSegmentIDs = value
        defaults.setStringSet(RobotDefaultsKey.HiddenSegments.key(robotID), value)
        selectedSegmentIDs = selectedSegmentIDs - value
    }

    /** Stores the manually chosen room symbols per robot. */
    private fun updateSegmentSymbols(value: Map<String, String>) {
        segmentSymbols = value
        defaults.setString(RobotDefaultsKey.SegmentSymbols.key(robotID), ValetudoHTTP.json.encodeToString(value))
    }

    private fun loadSegmentSymbols(): Map<String, String> =
        defaults.string(RobotDefaultsKey.SegmentSymbols.key(robotID))
            ?.let { runCatching { ValetudoHTTP.json.decodeFromString<Map<String, String>>(it) }.getOrNull() }
            ?: emptyMap()

    /** Keeps the robot info and remembers the model name for the robot switcher. */
    private fun storeRobotInfo(info: RobotInfo) {
        robotInfo = info
        val modelName = info.modelName.trim()
        if (modelName.isEmpty()) return
        lastKnownModelName = modelName
        defaults.setString(RobotDefaultsKey.ModelName.key(robotID), modelName)
    }

    val isConnected: Boolean get() = snapshot != null && errorMessage == null
    val isRobotOperationActive: Boolean
        get() = (snapshot?.status?.lowercase() ?: "") in ACTIVE_ROBOT_STATUSES
    val isDocked: Boolean get() = snapshot?.status?.lowercase() == "docked"
    val isValetudoUpdateAvailable: Boolean get() = nextValetudoVersion != null
    /** Status is polled while the robot or the dock is busy. */
    val needsStatusPolling: Boolean
        get() = isRobotOperationActive || (snapshot?.dockStatus ?: "").lowercase() in ACTIVE_DOCK_STATUSES

    /** Loads the status and, in the background, the details. Errors only set `errorMessage`. */
    suspend fun refresh() {
        if (isRefreshing) return
        isRefreshing = true
        try {
            snapshot = client.fetchSnapshot(configuration)
            // Without the capability list (first launch, nothing cached) almost all controls are missing. If
            // fetching it fails, the robot therefore counts as unreachable.
            if (controls.capabilities.isEmpty()) controls = client.fetchControls(configuration)
            errorMessage = null
            scope.launch { refreshDetails() }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            errorMessage = error.valetudoDisplayDescription
        } finally {
            isRefreshing = false
        }
    }

    /** Lightweight status refresh used for polling. */
    suspend fun refreshStatus() {
        if (isRefreshing) return
        // While the capability list is still missing, a plain status request would hide the error from
        // refresh.
        if (controls.capabilities.isEmpty()) {
            refresh()
            return
        }
        try {
            snapshot = client.fetchSnapshot(configuration)
            errorMessage = null
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            errorMessage = error.valetudoDisplayDescription
        }
    }

    /**
     * Loads controls, rooms, robot info and version, finishes a pending update wait and runs the automatic
     * update check.
     */
    private suspend fun refreshDetails() = coroutineScope {
        if (isRefreshingDetails) return@coroutineScope
        isRefreshingDetails = true
        try {
            val controls = async { runCatchingNonCancellation { client.fetchControls(configuration) } }
            val info = async { runCatchingNonCancellation { client.fetchRobotInfo(configuration) } }
            val version = async { runCatchingNonCancellation { client.fetchValetudoVersion(configuration) } }

            controls.await()?.let { this@RobotConnection.controls = it }
            refreshSegments()
            info.await()?.let(::storeRobotInfo)
            version.await()?.let {
                valetudoVersion = it
                if (isWaitingForUpdateRestart && it != updateStartingVersion) finishWaitingForUpdateRestart()
            }
            // If the robot restarts with the old version after a failed update, the version never changes;
            // after the time limit, the wait counts as finished.
            val since = updateRestartPendingSince
            if (isWaitingForUpdateRestart && !isInstallingUpdate && since != null &&
                System.currentTimeMillis() - since > UPDATE_RESTART_TIMEOUT_MILLIS
            ) {
                finishWaitingForUpdateRestart()
            }
            if (!isWaitingForUpdateRestart) checkForValetudoUpdateIfNeeded()
        } finally {
            isRefreshingDetails = false
        }
    }

    /** Loads the rooms if the robot supports room cleaning. */
    suspend fun refreshSegments() {
        if ("MapSegmentationCapability" !in controls.capabilities) {
            segments = emptyList()
            return
        }
        runCatchingNonCancellation { client.fetchSegments(configuration) }?.let { segments = it }
    }

    /**
     * Takes the rooms from a freshly loaded map. Valetudo applies changes such as a rename with a slight
     * delay; the map receives them via live update, and this way the room list does too.
     */
    fun updateSegments(map: ValetudoMap) {
        segments = map.layers.mapNotNull { layer ->
            val id = layer.metaData.segmentId
            if (layer.type == "segment" && id != null) RobotSegment(id, layer.metaData.name) else null
        }
    }

    suspend fun refreshTimers() = load({ isLoadingTimers }, { isLoadingTimers = it }) {
        timers = client.fetchTimers(configuration)
        timerProperties = runCatchingNonCancellation { client.fetchTimerProperties(configuration) }
    }

    suspend fun refreshQuirks() = load({ isLoadingQuirks }, { isLoadingQuirks = it }) {
        quirks = client.fetchQuirks(configuration)
    }

    /** Loads the states of the given options in parallel; failed requests keep their previous state. */
    suspend fun refreshRobotOptions(capabilities: List<String>) {
        val states = coroutineScope {
            capabilities.map { capability ->
                async { capability to runCatchingNonCancellation { client.fetchRobotOptionState(capability, configuration) } }
            }.awaitAll()
        }
        robotOptionStates = robotOptionStates + states.mapNotNull { (capability, state) -> state?.let { capability to it } }
    }

    /**
     * Loads the value lists of selection options. Capabilities the robot lacks are skipped; on failure, the
     * previous list is kept.
     */
    suspend fun refreshSelectionOptionValues(capabilities: List<String>) {
        val supported = capabilities.filter { it in controls.capabilities }
        val values = coroutineScope {
            supported.map { capability ->
                async { capability to runCatchingNonCancellation { client.fetchSelectionOptionValues(capability, configuration) } }
            }.awaitAll()
        }
        selectionOptionValues = selectionOptionValues + values.mapNotNull { (capability, list) -> list?.let { capability to it } }
    }

    suspend fun refreshConsumables() {
        if ("ConsumableMonitoringCapability" !in controls.capabilities) {
            consumables = emptyList()
            return
        }
        load({ isLoadingConsumables }, { isLoadingConsumables = it }) {
            consumables = client.fetchConsumables(configuration)
        }
    }

    suspend fun refreshEvents() {
        if (isLoadingEvents) return
        isLoadingEvents = true
        eventsErrorMessage = null
        try {
            events = client.fetchEvents(configuration)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            eventsErrorMessage = error.valetudoDisplayDescription
        } finally {
            isLoadingEvents = false
        }
    }

    suspend fun refreshTotalStatistics() {
        if ("TotalStatisticsCapability" !in controls.capabilities) {
            totalStatistics = emptyList()
            return
        }
        // On failure the previous statistics remain; without any, they count as empty so no loading indicator
        // gets stuck.
        totalStatistics = runCatchingNonCancellation { client.fetchTotalStatistics(configuration) } ?: totalStatistics ?: emptyList()
    }

    suspend fun refreshCurrentStatistics() {
        if ("CurrentStatisticsCapability" !in controls.capabilities) {
            currentStatistics = emptyList()
            return
        }
        // Same error handling as the total statistics.
        currentStatistics = runCatchingNonCancellation { client.fetchCurrentStatistics(configuration) }
            ?: currentStatistics ?: emptyList()
    }

    /** Accepts or rejects a pending map change via its event. Rejecting discards the new map. */
    suspend fun answerPendingMapChange(eventID: String, accept: Boolean) {
        sendCommand { client.interactWithEvent(eventID, if (accept) "yes" else "no", configuration) }
        refreshEvents()
    }

    /**
     * Automatic update check, at most every seven days (after a failure once a day) and only if enabled for this
     * robot.
     */
    suspend fun checkForValetudoUpdateIfNeeded() {
        if (!isAutomaticUpdateCheckEnabled) return
        // Valetudo only checks while the robot is docked; otherwise the attempt follows on a later refresh.
        if (!isDocked) return
        fun isWithin(key: RobotDefaultsKey, days: Long): Boolean {
            val time = defaults.long(key.key(robotID)) ?: return false
            val next = ZonedDateTime.ofInstant(Instant.ofEpochMilli(time), ZoneId.systemDefault()).plusDays(days)
            return next.toInstant().isAfter(Instant.now())
        }
        if (isWithin(RobotDefaultsKey.LastUpdateCheck, days = 7)) return
        // A failed attempt is only repeated after a day, so that e.g. a disabled updater is not asked again on
        // every refresh.
        if (isWithin(RobotDefaultsKey.FailedUpdateCheck, days = 1)) return
        checkForValetudoUpdate()
        if (updaterErrorMessage != null) {
            defaults.setLong(RobotDefaultsKey.FailedUpdateCheck.key(robotID), System.currentTimeMillis())
        }
        // The automatic check runs in the background; its error should not show up later as a dialog in the
        // update view.
        updaterErrorMessage = null
    }

    /** Update check started by the user from the update view. */
    suspend fun checkForValetudoUpdate() {
        if (isCheckingForUpdate || isInstallingUpdate) return
        // Valetudo rejects the check outside the dock with an English message; the app does not ask at all
        // then and explains it itself.
        if (!isDocked) {
            updaterErrorMessage = UiText.Resource(R.string.updater_error_notDocked)
            return
        }
        isCheckingForUpdate = true
        updaterErrorMessage = null
        try {
            val state = runUpdaterCheck()
            nextValetudoVersion = if (state.updateAvailable) state.version else null
            nextValetudoChangelog = if (state.updateAvailable) state.changelog else null
            defaults.setString(RobotDefaultsKey.NextValetudoVersion.key(robotID), nextValetudoVersion)
            defaults.setString(RobotDefaultsKey.NextValetudoChangelog.key(robotID), nextValetudoChangelog)
            defaults.setLong(RobotDefaultsKey.LastUpdateCheck.key(robotID), System.currentTimeMillis())
            defaults.remove(RobotDefaultsKey.FailedUpdateCheck.key(robotID))
        } catch (error: CancellationException) {
            throw error
        } catch (error: ValetudoUpdaterCheckException) {
            updaterErrorMessage = error.text
        } catch (error: Exception) {
            updaterErrorMessage = error.valetudoDisplayDescription
        } finally {
            isCheckingForUpdate = false
        }
    }

    /**
     * Lets the robot's updater check for an update. The robot itself asks its update provider (releases or
     * nightly); the app only talks to the robot. Valetudo never checks on its own; an update already found
     * remains until the robot's next restart.
     */
    private suspend fun runUpdaterCheck(): ValetudoUpdaterState {
        var state = client.fetchUpdaterState(configuration)
        updaterState = state
        when (state.kind) {
            "ValetudoUpdaterApprovalPendingState" -> return state
            "ValetudoUpdaterDisabledState" -> throw ValetudoUpdaterCheckException(UiText.Resource(R.string.updater_error_disabled))
            "ValetudoUpdaterIdleState", "ValetudoUpdaterErrorState", "ValetudoUpdaterNoUpdateRequiredState" -> Unit
            // Download or installation is already running; a check is not possible then.
            else -> return state
        }

        // Valetudo responds immediately and keeps checking in the background.
        client.performUpdaterAction("check", configuration)
        repeat(30) {
            delay(500.milliseconds)
            state = client.fetchUpdaterState(configuration)
            updaterState = state
            if (state.busy) return@repeat
            when (state.kind) {
                "ValetudoUpdaterApprovalPendingState", "ValetudoUpdaterNoUpdateRequiredState" -> return state
                "ValetudoUpdaterErrorState" -> throw ValetudoUpdaterCheckException(
                    state.message?.let { UiText.Raw(it) } ?: UiText.Resource(R.string.updater_error_checkFailed),
                )
            }
        }
        throw ValetudoUpdaterCheckException(UiText.Resource(R.string.updater_error_checkTimeout))
    }

    /**
     * Re-checks, downloads and applies the update, then waits for the robot to restart with the new version.
     * The waiting state survives app restarts.
     */
    suspend fun installValetudoUpdate() {
        if (!isValetudoUpdateAvailable || isInstallingUpdate) return
        if (!isDocked) {
            updaterErrorMessage = UiText.Resource(R.string.updater_error_notDocked)
            return
        }
        isInstallingUpdate = true
        isWaitingForUpdateRestart = true
        updateStartingVersion = valetudoVersion
        updateRestartPendingSince = System.currentTimeMillis()
        updaterErrorMessage = null
        defaults.setLong(RobotDefaultsKey.UpdateRestartPending.key(robotID), updateRestartPendingSince)
        defaults.setString(RobotDefaultsKey.UpdateStartingVersion.key(robotID), updateStartingVersion)
        var updateWasHandedOff = false
        try {
            if (!runUpdaterCheck().updateAvailable) {
                // The robot no longer knows an update, e.g. because it has been installed in the meantime.
                nextValetudoVersion = null
                nextValetudoChangelog = null
                defaults.remove(RobotDefaultsKey.NextValetudoVersion.key(robotID))
                defaults.remove(RobotDefaultsKey.NextValetudoChangelog.key(robotID))
                updaterErrorMessage = UiText.Resource(R.string.updater_noneKnown_message)
                return
            }

            client.performUpdaterAction("download", configuration)

            for (attempt in 0 until 120) {
                delay(1.seconds)
                val current = client.fetchUpdaterState(configuration)
                updaterState = current

                if (current.kind == "ValetudoUpdaterErrorState") {
                    updaterErrorMessage = current.message?.let { UiText.Raw(it) }
                    return
                }
                if (current.kind == "ValetudoUpdaterApplyPendingState") {
                    client.performUpdaterAction("apply", configuration)
                    updateWasHandedOff = true
                    nextValetudoVersion = null
                    nextValetudoChangelog = null
                    defaults.remove(RobotDefaultsKey.NextValetudoVersion.key(robotID))
                    defaults.remove(RobotDefaultsKey.NextValetudoChangelog.key(robotID))
                    defaults.remove(RobotDefaultsKey.LastUpdateCheck.key(robotID))
                    return
                }
            }

            updaterErrorMessage = UiText.Resource(R.string.updater_error_downloadTimeout)
        } catch (error: CancellationException) {
            throw error
        } catch (error: ValetudoUpdaterCheckException) {
            updaterErrorMessage = error.text
        } catch (error: Exception) {
            updaterErrorMessage = error.valetudoDisplayDescription
        } finally {
            isInstallingUpdate = false
            if (!updateWasHandedOff) finishWaitingForUpdateRestart()
        }
    }

    /** Loads the period and converts it to local time. */
    suspend fun refreshDoNotDisturb() {
        runCatchingNonCancellation { client.fetchDoNotDisturb(configuration) }?.let { doNotDisturb = it.convertedFromUTCToLocal() }
    }

    /** Expects times in local time and sends them to Valetudo in UTC. */
    suspend fun setDoNotDisturb(dnd: DoNotDisturbConfiguration) {
        sendCommand { client.setDoNotDisturb(dnd.convertedFromLocalToUTC(), configuration) }
        if (commandErrorMessage != null) return
        refreshDoNotDisturb()
    }

    suspend fun selectPreset(preset: String, capability: String) =
        sendCommand { client.selectPreset(preset, capability, configuration) }

    suspend fun setRobotOption(capability: String, field: String, value: String) {
        sendCommand { client.setRobotOption(capability, field, value, configuration) }
        if (commandErrorMessage != null) return
        refreshRobotOptions(listOf(capability))
    }

    suspend fun setSpeakerVolume(value: Int) {
        sendCommand { client.setSpeakerVolume(value, configuration) }
        if (commandErrorMessage != null) return
        refreshRobotOptions(listOf("SpeakerVolumeControlCapability"))
    }

    /**
     * Sends a capability action. For actions that change the robot or dock status, the status is polled
     * briefly so the interface reflects the change right away.
     */
    suspend fun perform(action: String, capability: String) {
        val previousStatus = snapshot?.status
        val previousDockStatus = snapshot?.dockStatus
        sendCommand { client.perform(action, capability, configuration) }
        if (commandErrorMessage != null) return

        val basicActions = listOf("start", "pause", "stop", "home")
        val dockCapabilities = listOf(
            "AutoEmptyDockManualTriggerCapability",
            "MopDockCleanManualTriggerCapability",
            "MopDockDryManualTriggerCapability",
        )
        val changesRobotStatus = capability == "BasicControlCapability" && action in basicActions
        val changesDockStatus = capability in dockCapabilities
        if (!changesRobotStatus && !changesDockStatus) return

        waitForSnapshotChange(
            previousRobotStatus = previousStatus,
            previousDockStatus = previousDockStatus,
            checksRobotStatus = changesRobotStatus,
            checksDockStatus = changesDockStatus,
        )
    }

    /** Cleans the given rooms with the chosen number of passes. */
    suspend fun cleanSegments(ids: List<String>) {
        val previousStatus = snapshot?.status
        val iterations = cleaningIterations(MapSelectionMode.Rooms)
        sendCommand { client.cleanSegments(ids, iterations, configuration) }
        if (commandErrorMessage != null) return
        waitForRobotStatusChange(previousStatus)
    }

    suspend fun cleanZone(zone: CleaningZone) {
        val previousStatus = snapshot?.status
        val iterations = cleaningIterations(MapSelectionMode.Zone)
        sendCommand { client.cleanZone(zone, iterations, configuration) }
        if (commandErrorMessage != null) return
        waitForRobotStatusChange(previousStatus)
    }

    suspend fun goTo(coordinate: MapCoordinate) {
        val previousStatus = snapshot?.status
        sendCommand { client.goTo(coordinate, configuration) }
        if (commandErrorMessage != null) return
        waitForRobotStatusChange(previousStatus)
    }

    // Map editing always runs with an open ValetudoMapStore. Its map updates keep the room list current via
    // updateSegments; an immediate request here could still return the state before the change.

    suspend fun renameSegment(id: String, name: String) = sendCommand { client.renameSegment(id, name, configuration) }

    suspend fun joinSegments(firstID: String, secondID: String) =
        sendCommand { client.joinSegments(firstID, secondID, configuration) }

    suspend fun splitSegment(id: String, start: MapCoordinate, end: MapCoordinate) =
        sendCommand { client.splitSegment(id, start, end, configuration) }

    suspend fun setSegmentMaterial(id: String, material: String) =
        sendCommand { client.setSegmentMaterial(id, material, configuration) }

    suspend fun setVirtualRestrictions(restrictions: ValetudoVirtualRestrictions) =
        sendCommand { client.setVirtualRestrictions(restrictions, configuration) }

    suspend fun setMapAnnotations(annotations: List<ValetudoMapAnnotation>) =
        sendCommand { client.setMapAnnotations(annotations, configuration) }

    /**
     * Deletes the map. Segment IDs are reassigned afterwards, so hidden and selected rooms as well as chosen
     * symbols lose their meaning and are reset.
     */
    suspend fun resetMap() {
        sendCommand {
            client.perform("reset", "MapResetCapability", configuration)
            refreshSegments()
        }
        if (commandErrorMessage != null) return
        updateHiddenSegmentIDs(emptySet())
        updateSegmentSymbols(emptyMap())
        selectedSegmentIDs = emptySet()
    }

    /** Starts the cleaning configured under Area: all or selected rooms, a zone or a target. */
    suspend fun startConfiguredCleaning() {
        when (cleaningSelectionMode) {
            MapSelectionMode.Rooms ->
                if (selectedSegmentIDs.isEmpty()) startWholeApartmentCleaning() else startSelectedCleaning()
            MapSelectionMode.Zone -> {
                val start = selectedZoneStart ?: return
                val end = selectedZoneEnd ?: return
                val zone = CleaningZone(
                    CleaningZonePoints(
                        pA = start,
                        pB = MapCoordinate(end.x, start.y),
                        pC = end,
                        pD = MapCoordinate(start.x, end.y),
                    ),
                )
                cleanZone(zone)
            }
            MapSelectionMode.Point -> goTo(selectedTarget ?: return)
        }
    }

    suspend fun setQuirk(quirk: RobotQuirk, value: String) {
        sendCommand { client.setQuirk(quirk.id, value, configuration) }
        if (commandErrorMessage != null) return
        refreshQuirks()
    }

    suspend fun saveTimer(timer: RobotTimer, isNew: Boolean) = sendCommand {
        client.saveTimer(timer, isNew, configuration)
        refreshTimers()
    }

    suspend fun deleteTimer(id: String) = sendCommand {
        client.deleteTimer(id, configuration)
        refreshTimers()
    }

    suspend fun executeTimer(id: String) {
        val previousStatus = snapshot?.status
        sendCommand { client.executeTimer(id, configuration) }
        if (commandErrorMessage != null) return
        waitForRobotStatusChange(previousStatus, attempts = 4)
    }

    suspend fun resetConsumable(consumable: RobotConsumable) {
        resettingConsumableID = consumable.id
        try {
            sendCommand {
                client.resetConsumable(consumable, configuration)
                refreshConsumables()
            }
        } finally {
            resettingConsumableID = null
        }
    }

    /** Cleans the selected rooms, excluding hidden ones. */
    suspend fun startSelectedCleaning() {
        if (selectedSegmentIDs.isEmpty()) return
        cleanSegments((selectedSegmentIDs - hiddenSegmentIDs).toList())
    }

    /**
     * Full cleaning has no passes. If rooms are hidden or several passes are chosen, all visible rooms are
     * therefore started as a room cleaning.
     */
    suspend fun startWholeApartmentCleaning() {
        val segmentIDs = visibleSegmentIDs
        if (hiddenSegmentIDs.isEmpty() && (cleaningIterations(MapSelectionMode.Rooms) == 1 || segmentIDs.isEmpty())) {
            perform("start", "BasicControlCapability")
        } else {
            if (segmentIDs.isEmpty()) return
            cleanSegments(segmentIDs.toList())
        }
    }

    /** Ends the wait for the robot's restart after an update and clears the stored state. */
    private fun finishWaitingForUpdateRestart() {
        isWaitingForUpdateRestart = false
        updateStartingVersion = null
        updateRestartPendingSince = null
        defaults.remove(RobotDefaultsKey.UpdateRestartPending.key(robotID))
        defaults.remove(RobotDefaultsKey.UpdateStartingVersion.key(robotID))
    }

    private suspend fun waitForRobotStatusChange(previousStatus: String?, attempts: Int = 8) =
        waitForSnapshotChange(
            previousRobotStatus = previousStatus,
            previousDockStatus = null,
            checksRobotStatus = true,
            checksDockStatus = false,
            attempts = attempts,
        )

    /** Polls the status every 500 ms until the observed status changes or the attempts run out. */
    private suspend fun waitForSnapshotChange(
        previousRobotStatus: String?,
        previousDockStatus: String?,
        checksRobotStatus: Boolean,
        checksDockStatus: Boolean,
        attempts: Int = 8,
    ) = coroutineScope {
        repeat(attempts) {
            delay(500.milliseconds)
            if (!isActive) return@coroutineScope
            val refreshed = runCatchingNonCancellation { client.fetchSnapshot(configuration) } ?: return@repeat
            snapshot = refreshed
            if (checksRobotStatus && refreshed.status != previousRobotStatus) return@coroutineScope
            if (checksDockStatus && refreshed.dockStatus != previousDockStatus) return@coroutineScope
        }
    }

    /** Sets sample data for previews and screenshot tests, without network access. */
    @androidx.annotation.VisibleForTesting
    internal fun setPreviewState(
        snapshot: RobotSnapshot?,
        controls: RobotControls = RobotControls.empty,
        consumables: List<RobotConsumable> = emptyList(),
        events: List<RobotEvent> = emptyList(),
        segments: List<RobotSegment> = emptyList(),
        robotInfo: RobotInfo? = null,
        errorMessage: UiText? = null,
        currentStatistics: List<RobotStatistic>? = null,
    ) {
        this.snapshot = snapshot
        this.controls = controls
        this.consumables = consumables
        this.events = events
        this.segments = segments
        this.robotInfo = robotInfo
        this.errorMessage = errorMessage
        this.currentStatistics = currentStatistics
    }

    /** Sets sample routines for previews and screenshot tests, without network access. */
    @androidx.annotation.VisibleForTesting
    internal fun setPreviewTimers(timers: List<RobotTimer>) {
        this.timers = timers
    }

    /** Discards the last reported command error after the user acknowledged it. */
    fun dismissCommandError() {
        commandErrorMessage = null
    }

    /** Discards the last reported updater error after the user acknowledged it. */
    fun dismissUpdaterError() {
        updaterErrorMessage = null
    }

    /** Runs one command at a time, refreshes the status afterwards and reports errors as a command alert. */
    private suspend fun sendCommand(operation: suspend () -> Unit) {
        if (isSendingCommand) return
        isSendingCommand = true
        commandErrorMessage = null
        try {
            operation()
            snapshot = runCatchingNonCancellation { client.fetchSnapshot(configuration) }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            commandErrorMessage = error.valetudoDisplayDescription
            // Without a connection, the views switch to "Not Connected" immediately instead of showing the
            // last state until the next status request.
            if (error.isValetudoConnectionFailure) errorMessage = error.valetudoDisplayDescription
        } finally {
            isSendingCommand = false
        }
    }

    // Loading errors in the background intentionally do not trigger a command dialog; the affected lists stay
    // empty and the connection error is shown inline.
    private suspend fun load(isLoading: () -> Boolean, setLoading: (Boolean) -> Unit, operation: suspend () -> Unit) {
        if (isLoading()) return
        setLoading(true)
        try {
            runCatchingNonCancellation { operation() }
        } finally {
            setLoading(false)
        }
    }

    companion object {
        /** Maximum time to wait for the restart after an update was started. */
        private const val UPDATE_RESTART_TIMEOUT_MILLIS = 15 * 60 * 1000L

        private val ACTIVE_ROBOT_STATUSES = setOf(
            "cleaning",
            "segment_cleaning",
            "zone_cleaning",
            "spot_cleaning",
            "returning",
            "moving",
        )
        private val ACTIVE_DOCK_STATUSES = setOf("cleaning", "drying", "emptying", "pause")
    }
}

/** Encryption and decryption of passwords; replaceable so tests run without the Android Keystore. */
interface SecretCipher {
    fun encrypt(plain: ByteArray): ByteArray
    fun decrypt(encrypted: ByteArray): ByteArray
}

/** AES-GCM with a key in the Android Keystore. The key never leaves the device. */
class KeystoreCipher : SecretCipher {
    private val key: SecretKey by lazy {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getKey(ALIAS, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            generateKey()
        }
    }

    override fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key) }
        return cipher.iv + cipher.doFinal(plain)
    }

    override fun decrypt(encrypted: ByteArray): ByteArray {
        val iv = encrypted.copyOfRange(0, IV_LENGTH)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv)) }
        return cipher.doFinal(encrypted, IV_LENGTH, encrypted.size - IV_LENGTH)
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "kyklop.credentials"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_LENGTH = 12
    }
}

/**
 * Passwords per robot (counterpart of the keychain in iOS). They are stored encrypted in a separate DataStore
 * that is excluded from backups, because the Keystore key does not move to another device.
 */
class CredentialStore(private val storage: AppDefaults, private val cipher: SecretCipher) {
    private fun account(robotID: UUID) = "password.$robotID"

    fun savePassword(password: String, robotID: UUID) {
        if (password.isEmpty()) {
            storage.remove(account(robotID))
            return
        }
        val encrypted = runCatching { cipher.encrypt(password.toByteArray(Charsets.UTF_8)) }.getOrNull()
        storage.setString(account(robotID), encrypted?.let { Base64.getEncoder().encodeToString(it) })
    }

    fun loadPassword(robotID: UUID): String {
        val stored = storage.string(account(robotID)) ?: return ""
        return runCatching { String(cipher.decrypt(Base64.getDecoder().decode(stored)), Charsets.UTF_8) }.getOrDefault("")
    }

    fun deletePassword(robotID: UUID) = storage.remove(account(robotID))
}
