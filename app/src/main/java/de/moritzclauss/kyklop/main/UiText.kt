// Text that is only resolved in the interface. This keeps the data layer free of a Context and still shows
// the right language after a language change. In iOS, String(localized:) returns the final text directly.
// Android only, no iOS counterpart.

package de.moritzclauss.kyklop.main

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.res.stringResource

/** Text for the interface, either final or a string resource resolved during composition. */
@Immutable
sealed interface UiText {
    /** Text that is already final, e.g. a message from Valetudo. */
    data class Raw(val value: String) : UiText

    /** Text from the string resources with optional format arguments. */
    class Resource(@StringRes val id: Int, vararg val args: Any) : UiText {
        // Format arguments are compared by content so equal texts do not trigger recomposition.
        override fun equals(other: Any?) = other is Resource && other.id == id && other.args.contentEquals(args)
        override fun hashCode() = 31 * id + args.contentHashCode()
    }
}

/** Resolves the text with the current resources. */
@Composable
fun UiText.asString(): String = when (this) {
    is UiText.Raw -> value
    is UiText.Resource -> stringResource(id, *args)
}
