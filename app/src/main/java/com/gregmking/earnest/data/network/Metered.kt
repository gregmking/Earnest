package com.gregmking.earnest.data.network

import android.content.Context
import android.net.ConnectivityManager

/** Online, over a connection that may cost money by the megabyte (mobile data, a hotspot). */
fun Context.onMeteredNetwork(): Boolean =
    getSystemService(ConnectivityManager::class.java)?.let { it.activeNetwork != null && it.isActiveNetworkMetered } == true
