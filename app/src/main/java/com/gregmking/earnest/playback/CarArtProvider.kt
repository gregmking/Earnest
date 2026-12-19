package com.gregmking.earnest.playback

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.ParcelFileDescriptor
import androidx.core.net.toUri
import com.gregmking.earnest.data.PodcastRepository
import com.gregmking.earnest.data.art.CoverFiles
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.io.FileNotFoundException

/**
 * Artwork for Android Auto's lists, which can't load pictures from the web. Read-only, by show or
 * episode, and only for Auto (checked: see [Car.isCar]).
 */
class CarArtProvider : ContentProvider() {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Needs {
        fun repository(): PodcastRepository
        fun covers(): CoverFiles
    }

    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val context = context?.applicationContext ?: throw FileNotFoundException()
        if (mode != "r") throw SecurityException("Read-only")
        val caller = callingPackage
        if (caller != context.packageName && !Car.isCar(context, caller, Binder.getCallingUid())) throw SecurityException("Not for $caller")
        val (kind, name) = uri.pathSegments.takeIf { it.size == 2 } ?: throw FileNotFoundException()
        val id = name.toLongOrNull() ?: throw FileNotFoundException()
        val needs = EntryPointAccessors.fromApplication(context, Needs::class.java)
        // Called on a binder thread, which is meant to wait.
        val file = runBlocking {
            withTimeoutOrNull(TIMEOUT_MS) {
                needs.covers().file(
                    when (kind) {
                        SHOW -> needs.repository().show(id).first()?.imageUrl
                        EPISODE -> needs.repository().episodeWithShow(id).first()?.imageUrl
                        else -> null
                    },
                )
            }
        } ?: throw FileNotFoundException()
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri) = "image/jpeg"
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        private const val SHOW = "show"
        private const val EPISODE = "episode"
        private const val TIMEOUT_MS = 10_000L

        fun show(context: Context, id: Long): Uri = "content://${context.packageName}.art/$SHOW/$id".toUri()
        fun episode(context: Context, id: Long): Uri = "content://${context.packageName}.art/$EPISODE/$id".toUri()
    }
}
