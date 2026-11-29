// Unit tests for the Markdown rendering of the Valetudo changelog.
// Android only, no iOS counterpart.

package de.moritzclauss.kyklop.optionen

import androidx.compose.ui.text.LinkAnnotation
import org.junit.Assert.assertEquals
import org.junit.Test

class ChangelogTest {
    private fun links(text: String) =
        inlineMarkdown(text).getLinkAnnotations(0, Int.MAX_VALUE).map { (it.item as LinkAnnotation.Url).url }

    @Test
    fun onlyWebLinksBecomeClickable() {
        assertEquals(listOf("https://valetudo.cloud"), links("Siehe [Doku](https://valetudo.cloud)"))
        assertEquals(emptyList<String>(), links("[Klick](javascript:alert(1))"))
        assertEquals(emptyList<String>(), links("[App](intent://evil#Intent;end)"))
        // The link text is kept as plain text.
        assertEquals("Klick", inlineMarkdown("[Klick](tel:123)").text)
    }
}
