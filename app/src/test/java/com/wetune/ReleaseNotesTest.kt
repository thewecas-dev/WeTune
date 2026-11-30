package com.wetune

import com.wetune.Updates.Kind
import org.junit.Assert.assertEquals
import org.junit.Test

class ReleaseNotesTest {
    @Test fun markdownBecomesPlainLines() = assertEquals(
        listOf(
            Kind.Heading to "What's new",
            Kind.Bullet to "Crossfade when you switch songs",
            Kind.Bullet to "Best part on the seek bar (see docs)",
            Kind.Bullet to "Fixed seeking",
            Kind.Text to "Thanks for listening.",
        ),
        Updates.noteLines("## What's new\n\n- **Crossfade** when you switch songs\n* Best part on the `seek bar` ([see docs](https://x.y))\n1. Fixed seeking\n---\nThanks for listening."),
    )
}
