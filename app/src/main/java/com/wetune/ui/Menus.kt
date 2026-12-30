package com.wetune.ui

import com.wetune.sources.Track

/** Android's share sheet with the song: its YouTube Music link when it has one, else its title and artist. */
internal fun share(ctx: android.content.Context, t: Track) {
    val text = "${t.title} · ${t.artist}" + if (t.source == "yt") "\nhttps://music.youtube.com/watch?v=${t.ref}" else ""
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text)
    ctx.startActivity(android.content.Intent.createChooser(send, null).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
}

