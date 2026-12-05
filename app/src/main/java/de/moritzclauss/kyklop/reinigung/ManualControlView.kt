// Manual control screen: live map in one half, joystick or direction pad in the other.
// iOS counterpart: Reinigung/ManualControlView.swift.

package de.moritzclauss.kyklop.reinigung

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import de.moritzclauss.kyklop.R
import de.moritzclauss.kyklop.karte.MapSceneView
import de.moritzclauss.kyklop.karte.ValetudoMapStore
import de.moritzclauss.kyklop.karte.rememberMapPalette
import de.moritzclauss.kyklop.main.ConnectionUnavailableView
import de.moritzclauss.kyklop.main.EmptyState
import de.moritzclauss.kyklop.main.KyklopScreen
import de.moritzclauss.kyklop.main.RobotConnection
import de.moritzclauss.kyklop.main.asString
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Drives the robot by hand. Manual control is only enabled once the user confirms it, and stopped and disabled
 * when the screen leaves the composition (back, tab change) or the app is no longer visible (ON_STOP);
 * afterwards it has to be confirmed again.
 */
@Composable
fun ManualControlView(connection: RobotConnection, kind: ManualControlSession.Kind, onBack: () -> Unit) {
    val session = remember(connection, kind) { ManualControlSession(kind, connection.configuration) }
    val store = remember(connection) { ValetudoMapStore(connection.configuration) }
    /** Whether the user has started manual control since the screen last appeared. */
    var isConfirmed by remember { mutableStateOf(false) }

    LaunchedEffect(store) { store.start() }
    // ON_PAUSE is skipped: it also occurs briefly, e.g. for the notification shade or multi-window focus.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        isConfirmed = false
        session.end()
    }
    // Covers going back as well as switching tabs. The session's own scope still sends the stop afterwards.
    DisposableEffect(session) {
        onDispose { session.close { connection.refresh() } }
    }

    KyklopScreen(title = stringResource(R.string.manualControl_title), onBack = onBack) { padding ->
        BoxWithConstraints(Modifier.padding(padding).fillMaxSize()) {
            val isLandscape = maxWidth > maxHeight
            val map: @Composable (Modifier) -> Unit = { ManualControlMap(connection, store, it) }
            val controls: @Composable (Modifier) -> Unit = {
                Box(it, contentAlignment = Alignment.Center) {
                    ManualControlArea(session, isConfirmed, onConfirm = {
                        isConfirmed = true
                        session.start()
                    })
                }
            }
            if (isLandscape) {
                Row(Modifier.fillMaxSize()) {
                    map(Modifier.weight(1f).fillMaxSize())
                    VerticalDivider()
                    controls(Modifier.weight(1f).fillMaxSize())
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    map(Modifier.weight(1f).fillMaxSize())
                    HorizontalDivider()
                    controls(Modifier.weight(1f).fillMaxSize())
                }
            }
        }
    }
}

/** Live map without interaction beyond zooming. */
@Composable
private fun ManualControlMap(connection: RobotConnection, store: ValetudoMapStore, modifier: Modifier) {
    Box(modifier.background(rememberMapPalette().background).clipToBounds()) {
        val map = store.map
        val errorMessage = store.errorMessage
        when {
            map != null -> MapSceneView(
                map = remember(map, connection.hiddenSegmentIDs) { map.hidingSegments(connection.hiddenSegmentIDs) },
                segmentSymbols = connection.segmentSymbols,
            )
            store.isLoading -> Column(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator()
                Text(stringResource(R.string.map_loading), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            errorMessage != null -> ConnectionUnavailableView(errorMessage)
            else -> EmptyState(stringResource(R.string.map_unavailable_title), R.drawable.ic_map)
        }
    }
}

/** Confirmation, error state or the controls with their hint. */
@Composable
internal fun ManualControlArea(session: ManualControlSession, isConfirmed: Boolean, onConfirm: () -> Unit) {
    val errorMessage = session.errorMessage
    when {
        !isConfirmed -> EmptyState(
            title = stringResource(R.string.manualControl_start_title),
            icon = R.drawable.ic_gamepad,
            message = stringResource(R.string.manualControl_start_message),
        ) {
            Button(onClick = onConfirm) { Text(stringResource(R.string.manualControl_start_button)) }
        }
        !session.isActive && !session.isStarting && errorMessage != null -> EmptyState(
            title = stringResource(R.string.manualControl_unavailable_title),
            icon = R.drawable.ic_warning,
            message = errorMessage.asString(),
        ) {
            OutlinedButton(onClick = session::start) { Text(stringResource(R.string.common_retry)) }
        }
        else -> Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (session.kind) {
                ManualControlSession.Kind.HighResolution ->
                    ManualControlJoystick(enabled = session.isActive, onChange = session::setVector)
                ManualControlSession.Kind.Steps ->
                    ManualControlPad(session.supportedCommands, enabled = session.isActive, onChange = session::setVector)
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val style = MaterialTheme.typography.bodySmall
                val color = MaterialTheme.colorScheme.onSurfaceVariant
                Text(
                    stringResource(
                        when (session.kind) {
                            ManualControlSession.Kind.HighResolution -> R.string.manualControl_hint_joystick
                            ManualControlSession.Kind.Steps -> R.string.manualControl_hint_pad
                        },
                    ),
                    style = style,
                    color = color,
                    textAlign = TextAlign.Center,
                )
                if (errorMessage != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(R.drawable.ic_warning), contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
                        Text(errorMessage.asString(), style = style, color = color, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

/** Moves the robot briefly in one direction. Used by the TalkBack actions, which cannot hold a control. */
private fun CoroutineScope.sendImpulse(vector: ManualMovementVector, onChange: (ManualMovementVector) -> Unit) {
    launch {
        onChange(vector)
        delay(600)
        onChange(ManualMovementVector.Zero)
    }
}

private val JOYSTICK_DIAMETER = 200.dp
private val KNOB_DIAMETER = 76.dp
private val PAD_BUTTON_SIZE = 72.dp

/**
 * Joystick for continuous control: up drives forward, sideways turns. Releasing the knob returns it to the
 * center and stops the robot, also when the system cancels the gesture.
 */
@Composable
internal fun ManualControlJoystick(enabled: Boolean, onChange: (ManualMovementVector) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val currentOnChange by rememberUpdatedState(onChange)
    val radius = with(LocalDensity.current) { ((JOYSTICK_DIAMETER - KNOB_DIAMETER) / 2).toPx() }
    val knobOffset = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val commandActions = ManualMovementCommand.entries.map { command ->
        CustomAccessibilityAction(stringResource(command.title)) {
            if (enabled) scope.sendImpulse(command.vector, currentOnChange)
            enabled
        }
    }
    val description = stringResource(R.string.manualControl_joystick)

    Box(
        Modifier
            .size(JOYSTICK_DIAMETER)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
            .semantics {
                contentDescription = description
                customActions = commandActions
                if (!enabled) disabled()
            }
            .pointerInput(enabled, radius) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    var isAtEdge = false
                    fun update(position: Offset) {
                        var offset = position - down.position
                        val length = hypot(offset.x, offset.y)
                        if (length > radius) offset *= radius / length
                        scope.launch { knobOffset.snapTo(offset) }
                        val atEdge = length >= radius
                        if (atEdge && !isAtEdge) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                        isAtEdge = atEdge
                        // 120 instead of the possible 180, as in Valetudo's web interface: turning faster is
                        // hard to control.
                        currentOnChange(ManualMovementVector(-offset.y / radius.toDouble(), offset.x / radius * 120.0))
                    }
                    try {
                        update(down.position)
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            change.consume()
                            update(change.position)
                        }
                    } finally {
                        scope.launch { knobOffset.animateTo(Offset.Zero, spring()) }
                        currentOnChange(ManualMovementVector.Zero)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .offset { IntOffset(knobOffset.value.x.roundToInt(), knobOffset.value.y.roundToInt()) }
                .size(KNOB_DIAMETER)
                .shadow(4.dp, CircleShape)
                .background(MaterialTheme.colorScheme.primary, CircleShape),
        )
    }
}

/**
 * Direction pad for step-wise control. Holding a direction repeats the step; directions the robot does not
 * support are disabled.
 */
@Composable
internal fun ManualControlPad(
    supportedCommands: Set<ManualMovementCommand>,
    enabled: Boolean,
    onChange: (ManualMovementVector) -> Unit,
) {
    @Composable
    fun button(command: ManualMovementCommand) =
        ManualControlPadButton(command, enabled = enabled && command in supportedCommands, onChange = onChange)

    Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        button(ManualMovementCommand.Forward)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            button(ManualMovementCommand.RotateCounterclockwise)
            Spacer(Modifier.size(PAD_BUTTON_SIZE))
            button(ManualMovementCommand.RotateClockwise)
        }
        button(ManualMovementCommand.Backward)
    }
}

/** Moves while pressed; lifting the finger or a cancelled touch stops the robot. */
@Composable
private fun ManualControlPadButton(command: ManualMovementCommand, enabled: Boolean, onChange: (ManualMovementVector) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val currentOnChange by rememberUpdatedState(onChange)
    var isPressed by remember { mutableStateOf(false) }
    val title = stringResource(command.title)

    Surface(
        shape = CircleShape,
        color = if (isPressed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = if (isPressed) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .size(PAD_BUTTON_SIZE)
            .alpha(if (enabled) 1f else 0.4f)
            .semantics {
                contentDescription = title
                role = Role.Button
                if (enabled) {
                    onClick {
                        scope.sendImpulse(command.vector, currentOnChange)
                        true
                    }
                } else {
                    disabled()
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown().consume()
                    isPressed = true
                    haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
                    currentOnChange(command.vector)
                    try {
                        waitForUpOrCancellation()?.consume()
                    } finally {
                        isPressed = false
                        currentOnChange(ManualMovementVector.Zero)
                    }
                }
            },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(painterResource(command.icon), contentDescription = null, modifier = Modifier.size(32.dp))
        }
    }
}
