package pl.prawko.app.data.media

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec

@OptIn(UnstableApi::class)
internal class StreamingMediaDataSource(private val store: OnlineMediaStore) : BaseDataSource(true) {
    private var response: MediaAssetRead? = null
    private var uri: Uri? = null

    override fun open(dataSpec: DataSpec): Long {
        val path = "media/${dataSpec.uri.lastPathSegment}"
        require(hostedAssetUrl(path).toString() == dataSpec.uri.toString())
        transferInitializing(dataSpec)
        val opened = store.openVideo(path, dataSpec.position, dataSpec.length.takeUnless { it == C.LENGTH_UNSET.toLong() })
        response = opened
        uri = dataSpec.uri
        transferStarted(dataSpec)
        return opened.length
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val count = checkNotNull(response).read(buffer, offset, length)
        if (count > 0) bytesTransferred(count)
        return count
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        val opened = response ?: return
        response = null
        uri = null
        try {
            opened.close()
        } finally {
            transferEnded()
        }
    }
}
