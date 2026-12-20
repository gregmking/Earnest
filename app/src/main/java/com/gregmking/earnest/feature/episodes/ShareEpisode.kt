package com.gregmking.earnest.feature.episodes

import android.content.Intent
import com.gregmking.earnest.data.db.EpisodeWithShow

/** The system's share sheet for an episode: its title, show and page. */
fun shareIntent(e: EpisodeWithShow, at: Long? = null, quote: String? = null): Intent = Intent.createChooser(
    Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, e.episode.title)
        putExtra(Intent.EXTRA_TEXT, buildString {
            if (quote != null) appendLine("“$quote”")
            append("${e.episode.title} (${e.showTitle})")
            if (at != null) append(" · ${com.gregmking.earnest.core.ui.clockTime(at)}")
            appendLine()
            val link = e.episode.link ?: e.episode.audioUrl
            append(link)
            if (at != null && '#' !in link) append("#t=${at / 1000}")
        })
    },
    null,
)
