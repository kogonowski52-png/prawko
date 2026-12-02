package pl.prawko.app.data

import android.content.Context
import pl.prawko.app.data.media.LocalMediaRepository
import pl.prawko.app.data.media.MediaDownloader

internal fun createMediaRepository(context: Context): LocalMediaRepository = LocalMediaRepository(context)

@Suppress("UNUSED_PARAMETER")
internal fun createMediaDownloader(context: Context, media: LocalMediaRepository): MediaDownloader? = null
