package com.gregmking.earnest.feature.episodes

import android.content.Intent
import com.gregmking.earnest.data.db.EpisodeWithShow

/** The system's share sheet for an episode: its title, show and page. */
fun shareIntent(e: EpisodeWithShow): Intent = Intent.createChooser(
    Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, e.episode.title)
        putExtra(Intent.EXTRA_TEXT, "${e.episode.title} (${e.showTitle})\n${e.episode.link ?: e.episode.audioUrl}")
    },
    null,
)
