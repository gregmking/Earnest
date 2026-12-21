package com.gregmking.earnest.data.network

import android.content.Context
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.gregmking.earnest.BuildConfig
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

/** How Earnest names itself to feeds and Podcast Index: the app and version, nothing about you. */
val UserAgent = "Earnest/${BuildConfig.VERSION_NAME} (Android; +https://github.com/gregmking/Earnest)"

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    /** One client for feeds, search and artwork, sharing connections and an HTTP cache. */
    @Provides @Singleton
    fun okHttp(@ApplicationContext context: Context): OkHttpClient = OkHttpClient.Builder()
        .authenticator(FeedAuth(context))
        .addInterceptor(HttpsFirst())
        .cache(Cache(context.cacheDir.resolve("http"), 50L * 1024 * 1024))
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .addNetworkInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", UserAgent).build())
        }
        .build()

    /** [client] for audio and other big files, which are kept elsewhere: a copy in the HTTP cache would be a second one. */
    fun uncached(client: OkHttpClient): OkHttpClient = client.newBuilder().cache(null).build()

    /** Show artwork: fetched through the same client, kept on disk so the grid loads offline. */
    @Provides @Singleton
    fun imageLoader(@ApplicationContext context: Context, client: OkHttpClient): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { client })) }
            .diskCache {
                DiskCache.Builder().directory(context.cacheDir.resolve("artwork")).maxSizeBytes(150L * 1024 * 1024).build()
            }
            .crossfade(true)
            .build()
}
