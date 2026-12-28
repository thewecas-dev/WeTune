package com.wetune

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.wetune.ui2.kit.fieldValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** 2026-12-27, the user: after picking a suggestion, the search field's cursor was left mid-text. */
class FieldCursorTest {
    @Test fun aPickedSuggestionPutsTheCursorAtItsEnd() {
        val f = fieldValue(TextFieldValue("arij", TextRange(4), TextRange(0, 4)), "arijit singh")
        assertEquals("arijit singh", f.text)
        assertEquals(TextRange(12), f.selection)
        assertNull(f.composition)
    }

    @Test fun aReopenedFieldStartsAtTheEnd() = assertEquals(TextRange(12), fieldValue(null, "arijit singh").selection)

    @Test fun clearingPutsTheCursorAtTheStart() = assertEquals(TextRange(0), fieldValue(TextFieldValue("arij", TextRange(2)), "").selection)

    @Test fun typingKeepsTheCursorAndTheComposition() {
        val typed = TextFieldValue("नमस्ते दुनिया", TextRange(3), TextRange(0, 6))
        assertSame(typed, fieldValue(typed, "नमस्ते दुनिया"))
    }
}
