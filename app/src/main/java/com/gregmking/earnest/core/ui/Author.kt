package com.gregmking.earnest.core.ui

/** Who makes a show, unless that's only its [title] again, as many feeds have it. */
fun authorIfNotTitle(author: String?, title: String): String? = author?.takeIf { it.isNotBlank() && !it.trim().equals(title.trim(), ignoreCase = true) }
