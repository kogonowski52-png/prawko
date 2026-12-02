package pl.prawko.app.data

import android.content.Context
import pl.prawko.app.data.local.PrawkoDatabase
import pl.prawko.app.data.media.LocalMediaRepository
import pl.prawko.app.data.media.MediaDownloader

@Suppress("UNUSED_PARAMETER")
internal fun createCatalogPreview(context: Context, database: () -> PrawkoDatabase): CatalogPreview? = null

@Suppress("UNUSED_PARAMETER")
internal fun createMediaDownloader(context: Context, media: LocalMediaRepository): MediaDownloader? = null
