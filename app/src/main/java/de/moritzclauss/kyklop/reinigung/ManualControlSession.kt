// Manual control: Valetudo endpoints and the session that drives the robot while the control screen is open.
// Sending follows Valetudo's web interface: while the control is held, the current movement is repeated every
// 250 ms, and releasing it sends a stop.
// iOS counterpart: Reinigung/ManualControlSession.swift.

package de.moritzclauss.kyklop.reinigung

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.moritzclauss.kyklop.R
import de.moritzclauss.kyklop.main.RobotConfiguration
import de.moritzclauss.kyklop.main.UiText
import de.moritzclauss.kyklop.main.ValetudoHTTP
import de.moritzclauss.kyklop.main.valetudoDisplayDescription
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/**
 * Movement as `HighResolutionManualControlCapability` expects it: [velocity] from -1 (backward) to 1
 * (forward), [angle] from -180 to 180 as turning rate, positive turning clockwise. Values are clamped to the
 * range Valetudo accepts; it rejects values outside with an error.
 */
class ManualMovementVector(velocity: Double, angle: Double) {
    val velocity = (velocity.coerceIn(-1.0, 1.0) * 100).roundToInt() / 100.0
    // + 0.0 turns a negative zero into zero so a centered joystick compares equal to Zero.
    val angle = angle.coerceIn(-180.0, 180.0).roundToInt().toDouble() + 0.0

    val isZero: Boolean get() = velocity == 0.0 && angle == 0.0

    override fun equals(other: Any?) = other is ManualMovementVector && other.velocity == velocity && other.angle == angle
    override fun hashCode() = 31 * velocity.hashCode() + angle.hashCode()

    companion object {
        val Zero = ManualMovementVector(0.0, 0.0)
    }
}

/** Discrete steps of `ManualControlCapability`. */
enum class ManualMovementCommand(
    val value: String,
    @StringRes val title: Int,
    @DrawableRes val icon: Int,
) {
    Forward("forward", R.string.manualControl_forward, R.drawable.ic_arrow_upward),
    Backward("backward", R.string.manualControl_backward, R.drawable.ic_arrow_downward),
    RotateCounterclockwise("rotate_counterclockwise", R.string.manualControl_turnLeft, R.drawable.ic_rotate_left),
    RotateClockwise("rotate_clockwise", R.string.manualControl_turnRight, R.drawable.ic_rotate_right),
    ;

    /** The same direction as a vector; turning uses 120 like Valetudo's web interface. */
    val vector: ManualMovementVector
        get() = when (this) {
            Forward -> ManualMovementVector(1.0, 0.0)
            Backward -> ManualMovementVector(-1.0, 0.0)
            RotateCounterclockwise -> ManualMovementVector(0.0, -120.0)
            RotateClockwise -> ManualMovementVector(0.0, 120.0)
        }

    companion object {
        fun fromValue(value: String) = entries.firstOrNull { it.value == value }

        /**
         * Step for a vector. Driving takes precedence over turning, with the same thresholds as Valetudo's web
         * interface; `null` if the direction is not supported.
         */
        fun fromVector(vector: ManualMovementVector, supported: Set<ManualMovementCommand>): ManualMovementCommand? {
            val candidate = when {
                vector.velocity > 0.3 -> Forward
                vector.velocity < -0.3 -> Backward
                vector.angle > 30 -> RotateClockwise
                vector.angle < -30 -> RotateCounterclockwise
                else -> null
            }
            return candidate?.takeIf { it in supported }
        }
    }
}

/** Directions a robot with `ManualControlCapability` supports. */
@Serializable
private data class ManualControlProperties(val supportedMovementCommands: List<String> = emptyList())

@Serializable
private data class ManualControlActionRequest(val action: String)

@Serializable
private data class ManualVectorMoveRequest(val vector: Vector, val action: String = "move") {
    @Serializable
    data class Vector(val velocity: Double, val angle: Double)

    constructor(vector: ManualMovementVector) : this(Vector(vector.velocity, vector.angle))
}

@Serializable
private data class ManualCommandMoveRequest(val movementCommand: String, val action: String = "move")

/** Manual control endpoints. Requests go through [ValetudoHTTP] like all others. */
private object ManualControlAPI {
    private fun path(capability: String) = "api/v2/robot/capabilities/$capability"

    suspend fun setEnabled(enabled: Boolean, capability: String, configuration: RobotConfiguration) =
        ValetudoHTTP.sendJSON(path(capability), "PUT", ManualControlActionRequest(if (enabled) "enable" else "disable"), configuration)

    // A hanging move would hold back the following ones, including the stop; hence the short timeout.
    suspend fun move(vector: ManualMovementVector, configuration: RobotConfiguration) = ValetudoHTTP.sendJSON(
        path(ManualControlSession.Kind.HighResolution.capability),
        "PUT",
        ManualVectorMoveRequest(vector),
        configuration,
        ValetudoHTTP.statusTimeout,
    )

    suspend fun move(command: ManualMovementCommand, configuration: RobotConfiguration) = ValetudoHTTP.sendJSON(
        path(ManualControlSession.Kind.Steps.capability),
        "PUT",
        ManualCommandMoveRequest(command.value),
        configuration,
        ValetudoHTTP.statusTimeout,
    )

    suspend fun properties(configuration: RobotConfiguration): ManualControlProperties =
        ValetudoHTTP.get("${path(ManualControlSession.Kind.Steps.capability)}/properties", configuration)
}

/**
 * Enables manual control, repeats the current movement while a control is held and stops and disables it
 * again. Requests run strictly one after another, so a stop can never overtake a move that is still on its
 * way. The session owns its coroutine scope so the final stop is still sent after the screen has left the
 * composition; [close] releases it.
 */
class ManualControlSession(val kind: Kind, private val configuration: RobotConfiguration) {
    enum class Kind(val capability: String) {
        /** Continuous driving with a joystick. */
        HighResolution("HighResolutionManualControlCapability"),

        /** Single steps with a direction pad. */
        Steps("ManualControlCapability"),
        ;

        companion object {
            /** The robot's kind of manual control; continuous wins if both are reported. */
            fun from(capabilities: Set<String>): Kind? = when {
                HighResolution.capability in capabilities -> HighResolution
                Steps.capability in capabilities -> Steps
                else -> null
            }
        }
    }

    var isActive by mutableStateOf(false); private set
    var isStarting by mutableStateOf(false); private set
    /** Error of enabling or of the last move; cleared by the next successful request. */
    var errorMessage by mutableStateOf<UiText?>(null); private set
    var supportedCommands by mutableStateOf(ManualMovementCommand.entries.toSet()); private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val requests = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private var vector = ManualMovementVector.Zero
    /** Whether the screen wants manual control; leaving during [start] disables it again. */
    private var wantsActive = false
    /**
     * Whether the robot may have manual control enabled. Also true after a failed enable request, as the robot
     * can have received it without the answer arriving.
     */
    private var mayBeEnabled = false
    private var startup: Job? = null
    private var repeater: Job? = null

    init {
        // Single worker: requests run in the order they were queued.
        scope.launch { for (request in requests) request() }
    }

    /** Enables manual control; for steps, loads the supported directions first. */
    fun start() {
        wantsActive = true
        if (isActive || isStarting) return
        isStarting = true
        errorMessage = null
        startup = scope.launch {
            // A disable request from leaving the screen before must not overtake the enable request.
            awaitQueued()
            errorMessage = null
            try {
                if (kind == Kind.Steps) {
                    supportedCommands = ManualControlAPI.properties(configuration).supportedMovementCommands
                        .mapNotNull(ManualMovementCommand::fromValue).toSet()
                }
                if (wantsActive) {
                    mayBeEnabled = true
                    ManualControlAPI.setEnabled(true, kind.capability, configuration)
                    this@ManualControlSession.isActive = wantsActive
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                errorMessage = error.valetudoDisplayDescription
            }
            isStarting = false
            if (!wantsActive) disable()
        }
    }

    /** Sets the movement of the control; a zero vector stops the robot. */
    fun setVector(newVector: ManualMovementVector) {
        if (!isActive) return
        vector = newVector
        if (newVector.isZero) {
            if (repeater != null) stopRepeating()
        } else if (repeater == null) {
            repeater = scope.launch {
                // Ends through cancellation in stopRepeating.
                while (true) {
                    enqueueMove(vector).await()
                    delay(REPEAT_INTERVAL)
                }
            }
        }
    }

    /** Stops the robot and disables manual control, then calls [onEnded]. Safe to call repeatedly. */
    fun end(onEnded: suspend () -> Unit = {}) {
        wantsActive = false
        vector = ManualMovementVector.Zero
        // While starting, [start] disables manual control again once its request has finished.
        if (!isStarting && mayBeEnabled) {
            isActive = false
            stopRepeating()
            disable()
        }
        val startup = startup
        scope.launch {
            startup?.join()
            awaitQueued()
            onEnded()
        }
    }

    /** Ends the session for good: stops the robot, then releases the scope. */
    fun close(onEnded: suspend () -> Unit = {}) {
        end {
            onEnded()
            requests.close()
            scope.cancel()
        }
    }

    /** Ends the repetition; continuous control also needs an explicit stop. */
    private fun stopRepeating() {
        repeater?.cancel()
        repeater = null
        if (kind == Kind.HighResolution) enqueue { ManualControlAPI.move(ManualMovementVector.Zero, configuration) }
    }

    /** Queues disabling. Retries on failure, as the robot would otherwise stay in manual control. */
    private fun disable() {
        if (!mayBeEnabled) return
        mayBeEnabled = false
        enqueue {
            repeat(DISABLE_ATTEMPTS - 1) {
                try {
                    ManualControlAPI.setEnabled(false, kind.capability, configuration)
                    return@enqueue
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    delay(DISABLE_RETRY_DELAY)
                }
            }
            ManualControlAPI.setEnabled(false, kind.capability, configuration)
        }
    }

    /** Waits until all requests queued so far have finished. */
    private suspend fun awaitQueued() {
        val done = CompletableDeferred<Unit>()
        if (requests.trySend { done.complete(Unit) }.isSuccess) done.await()
    }

    private fun enqueueMove(vector: ManualMovementVector): CompletableDeferred<Unit> = when (kind) {
        Kind.HighResolution -> enqueue { ManualControlAPI.move(vector, configuration) }
        Kind.Steps -> ManualMovementCommand.fromVector(vector, supportedCommands)
            ?.let { command -> enqueue { ManualControlAPI.move(command, configuration) } }
            ?: CompletableDeferred(Unit)
    }

    /** Runs the request after all previously queued ones; the result completes once it has finished. */
    private fun enqueue(operation: suspend () -> Unit): CompletableDeferred<Unit> {
        val done = CompletableDeferred<Unit>()
        val queued = requests.trySend {
            try {
                operation()
                errorMessage = null
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                errorMessage = error.valetudoDisplayDescription
            } finally {
                done.complete(Unit)
            }
        }
        if (queued.isFailure) done.complete(Unit)
        return done
    }

    private companion object {
        val REPEAT_INTERVAL = 250.milliseconds
        const val DISABLE_ATTEMPTS = 3
        val DISABLE_RETRY_DELAY = 1.seconds
    }
}
