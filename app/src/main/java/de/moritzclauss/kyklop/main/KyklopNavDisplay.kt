// Central navigation with transitions as in Google apps. iOS pushes new views with NavigationStack; Android
// uses the Material "shared axis X" pattern for this.
// Android only, no iOS counterpart.

package de.moritzclauss.kyklop.main

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.scene.Scene
import androidx.navigation3.ui.NavDisplay

/** Duration of a page transition; Material recommends 300–500 ms for transitions between screens. */
private const val TRANSITION_MILLIS = 400

/** How far the covered view moves along (fraction of the width), as in the system transitions. */
private const val PARALLAX_FRACTION = 4

/**
 * NavDisplay with the app's transitions: a new view slides in from the right, the old one moves a bit to the
 * left and fades out; back and the predictive back gesture run mirrored. All navigation stacks in the app use
 * this function.
 */
@Composable
fun <T : Any> KyklopNavDisplay(
    backStack: List<T>,
    onBack: () -> Unit,
    entryProvider: (T) -> NavEntry<T>,
) {
    NavDisplay(
        backStack = backStack,
        onBack = onBack,
        transitionSpec = { forward() },
        popTransitionSpec = { backward() },
        predictivePopTransitionSpec = { _ -> backward() },
        entryProvider = entryProvider,
    )
}

/** Transition when navigating forward. */
private fun <T : Any> AnimatedContentTransitionScope<Scene<T>>.forward(): ContentTransform =
    slideInHorizontally(tween(TRANSITION_MILLIS, easing = FastOutSlowInEasing)) { it } togetherWith
        (slideOutHorizontally(tween(TRANSITION_MILLIS, easing = FastOutSlowInEasing)) { -it / PARALLAX_FRACTION } + fadeOut(tween(TRANSITION_MILLIS)))

/** Transition when navigating back, including the predictive back gesture. */
private fun <T : Any> AnimatedContentTransitionScope<Scene<T>>.backward(): ContentTransform =
    ((slideInHorizontally(tween(TRANSITION_MILLIS, easing = FastOutSlowInEasing)) { -it / PARALLAX_FRACTION } + fadeIn(tween(TRANSITION_MILLIS))) togetherWith
        slideOutHorizontally(tween(TRANSITION_MILLIS, easing = FastOutSlowInEasing)) { it })
        // The returning view lies below the one sliding out to the right.
        .apply { targetContentZIndex = -1f }
