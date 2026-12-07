// Manages the configured robots and remembers which one is active. The migration of the single-robot setup
// from iOS is not needed: this app never had such a version.
// iOS counterpart: Main/RobotStore.swift.

package de.moritzclauss.kyklop.main

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.moritzclauss.kyklop.R
import java.util.UUID
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** UUIDs are stored as text, as in iOS. */
object UUIDSerializer : KSerializer<UUID> {
    override val descriptor = PrimitiveSerialDescriptor("UUID", PrimitiveKind.STRING)
    override fun deserialize(decoder: Decoder): UUID = UUID.fromString(decoder.decodeString())
    override fun serialize(encoder: Encoder, value: UUID) = encoder.encodeString(value.toString().uppercase())
}

/**
 * A configured robot. The ID is stable and keys all robot-specific settings, so a changed address loses
 * nothing.
 */
@Serializable
data class RobotProfile(
    @Serializable(with = UUIDSerializer::class) val id: UUID,
    val address: String,
    /** User name for HTTP Basic Auth; the password is kept in the credential store. */
    val username: String,
    /**
     * System ID from Valetudo's mDNS announcement. Recognizes the robot in automatic discovery even after its
     * IP address has changed.
     */
    val valetudoID: String? = null,
)

/** Result of setting up a new robot. */
data class NewRobot(
    val configuration: RobotConfiguration,
    val customName: String,
    val valetudoID: String? = null,
)

/** Association of a discovered robot with an already configured one. */
data class KnownRobotMatch(
    val robot: RobotProfile,
    /**
     * `false` if the robot was recognized by its ID but is stored under a different address, e.g. after DHCP
     * assigned a new IP address.
     */
    val addressMatches: Boolean,
)

/** Keys for settings stored per robot. Names match iOS. */
enum class RobotDefaultsKey(val rawValue: String) {
    HiddenSegments("hiddenSegmentIDs"),
    SegmentSymbols("segmentSymbolNames"),
    CustomName("robotCustomName"),
    ModelName("robotModelName"),
    NextValetudoVersion("nextValetudoVersion"),
    NextValetudoChangelog("nextValetudoChangelog"),
    LastUpdateCheck("lastValetudoUpdateCheck"),
    FailedUpdateCheck("failedValetudoUpdateCheck"),
    AutomaticUpdateCheck("automaticValetudoUpdateCheck"),
    UpdateRestartPending("valetudoUpdateRestartPending"),
    UpdateStartingVersion("valetudoUpdateStartingVersion"),
    FavoriteQuirks("favoriteQuirkIDs"),
    FavoriteRobotOptions("favoriteRobotOptionIDs"),
    ReadEvents("readEventKeys"),
    DismissedEvents("dismissedEventKeys"),
    MapRotation("mapRotationDegrees"),
    Capabilities("robotCapabilities"),
    SelectedSegments("selectedSegmentIDs"),
    CleaningIterations("cleaningIterations"),
    ;

    /** Settings key of this value for the given robot. */
    fun key(robotID: UUID): String = "$rawValue.${robotID.toString().uppercase()}"

    /**
     * Key for the active robot. Views read it when they are created; since the main interface is rebuilt when
     * switching robots, it always matches.
     */
    fun keyForActiveRobot(defaults: AppDefaults): String {
        val id = defaults.string(RobotStore.SELECTED_ROBOT_ID_KEY)?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        return id?.let(::key) ?: rawValue
    }
}

/**
 * Configured robots and the active one, persisted in the settings; passwords live in the credential store.
 */
class RobotStore(
    private val defaults: AppDefaults,
    private val credentials: CredentialStore,
) {
    /** All configured robots in the order they were added. */
    var robots by mutableStateOf<List<RobotProfile>>(emptyList()); private set
    var selectedRobotID by mutableStateOf<UUID?>(null); private set

    /**
     * Increases with every change of connection settings so the main interface is rebuilt with the new
     * configuration.
     */
    var configurationRevision by mutableIntStateOf(0); private set
    /** Shows robot setup on top of the main interface. */
    var isAddingRobot by mutableStateOf(false)

    /**
     * Onboarding only appears for the very first setup; afterwards, having no robot opens robot setup
     * directly.
     */
    var hasCompletedOnboarding by mutableStateOf(false); private set

    /** The active robot, if any. */
    val selectedRobot: RobotProfile?
        get() = robots.firstOrNull { it.id == selectedRobotID }

    init {
        val stored = defaults.string(ROBOTS_KEY)
            ?.let { runCatching { ValetudoHTTP.json.decodeFromString<List<RobotProfile>>(it) }.getOrNull() }
            ?: emptyList()
        robots = stored
        selectedRobotID = defaults.string(SELECTED_ROBOT_ID_KEY)?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        // Installations that already had a robot before onboarding existed skip it.
        if (stored.isNotEmpty() && !defaults.bool(ONBOARDING_KEY)) {
            defaults.setBool(ONBOARDING_KEY, true)
        }
        hasCompletedOnboarding = defaults.bool(ONBOARDING_KEY)
        if (selectedRobot == null) select(stored.firstOrNull()?.id)
    }

    /** Connection settings of a robot including its stored password. */
    fun configuration(robot: RobotProfile) =
        RobotConfiguration(robot.address, robot.username, credentials.loadPassword(robot.id))

    /** Name for the robot switcher: custom name, otherwise the last known model name. */
    fun title(robot: RobotProfile): UiText {
        for (key in listOf(RobotDefaultsKey.CustomName, RobotDefaultsKey.ModelName)) {
            val name = defaults.string(key.key(robot.id))?.trim() ?: ""
            if (name.isNotEmpty()) return UiText.Raw(name)
        }
        return UiText.Resource(R.string.robot_defaultName)
    }

    /** Adds a new robot and makes it the active one. */
    fun addRobot(newRobot: NewRobot) {
        val configuration = newRobot.configuration
        val robot = RobotProfile(
            id = UUID.randomUUID(),
            address = configuration.address,
            username = configuration.username,
            valetudoID = newRobot.valetudoID,
        )
        credentials.savePassword(configuration.password, robot.id)
        defaults.setString(RobotDefaultsKey.CustomName.key(robot.id), newRobot.customName)
        robots = robots + robot
        saveRobots()
        completeOnboarding()
        select(robot.id)
    }

    /**
     * Finds the configured robot for a discovered one: first by Valetudo ID, otherwise by host and port of
     * the address.
     */
    fun match(discovered: DiscoveredRobot): KnownRobotMatch? {
        val discoveredEndpoint = discovered.address?.let(::endpoint)
        discovered.valetudoID?.let { valetudoID ->
            robots.firstOrNull { it.valetudoID == valetudoID }?.let { robot ->
                // While the address is still being resolved, it counts as unchanged.
                val matches = discoveredEndpoint == null || endpoint(robot.address) == discoveredEndpoint
                return KnownRobotMatch(robot, matches)
            }
        }
        if (discoveredEndpoint == null) return null
        val robot = robots.firstOrNull { endpoint(it.address) == discoveredEndpoint } ?: return null
        return KnownRobotMatch(robot, addressMatches = true)
    }

    /** Stores the Valetudo ID of a manually configured robot once discovery finds it at its address. */
    fun linkValetudoID(valetudoID: String, id: UUID) {
        val robot = robots.firstOrNull { it.id == id } ?: return
        if (robot.valetudoID != null) return
        robots = robots.map { if (it.id == id) it.copy(valetudoID = valetudoID) else it }
        saveRobots()
    }

    /** Marks onboarding as done so it is not shown again. */
    private fun completeOnboarding() {
        if (hasCompletedOnboarding) return
        hasCompletedOnboarding = true
        defaults.setBool(ONBOARDING_KEY, true)
    }

    /**
     * Changes a robot's connection settings. The ID stays the same so all robot-specific settings are kept.
     */
    fun updateRobot(id: UUID, configuration: RobotConfiguration) {
        if (robots.none { it.id == id }) return
        robots = robots.map {
            if (it.id == id) it.copy(address = configuration.address, username = configuration.username) else it
        }
        credentials.savePassword(configuration.password, id)
        saveRobots()
        configurationRevision += 1
    }

    /**
     * Removes a robot with its credentials and settings. If it was active, the next robot becomes active;
     * without robots, setup appears again.
     */
    fun removeRobot(id: UUID) {
        credentials.deletePassword(id)
        RobotDefaultsKey.entries.forEach { defaults.remove(it.key(id)) }
        robots = robots.filterNot { it.id == id }
        saveRobots()
        if (selectedRobotID == id) select(robots.firstOrNull()?.id)
    }

    /** Makes a robot the active one. */
    fun select(id: UUID?) {
        // Save first, then publish: the rebuilt interface reads the active robot for its settings keys
        // directly from the settings.
        defaults.setString(SELECTED_ROBOT_ID_KEY, id?.toString()?.uppercase())
        selectedRobotID = id
    }

    /** Persists the robot list. */
    private fun saveRobots() {
        defaults.setString(ROBOTS_KEY, ValetudoHTTP.json.encodeToString(robots))
    }

    companion object {
        const val SELECTED_ROBOT_ID_KEY = "selectedRobotID"
        private const val ROBOTS_KEY = "robotProfiles"
        private const val ONBOARDING_KEY = "hasCompletedOnboarding"

        /**
         * Lowercased host and port (default 80/443), so `http://Robot` and `http://robot:80/` count as the
         * same address.
         */
        internal fun endpoint(address: String): String? {
            val value = if (address.contains("://")) address else "http://$address"
            val url = value.toHttpUrlOrNull() ?: return null
            if (url.host.isEmpty()) return null
            // HttpUrl already fills in 80 or 443 for missing ports.
            return "${url.host.lowercase()}:${url.port}"
        }
    }
}
