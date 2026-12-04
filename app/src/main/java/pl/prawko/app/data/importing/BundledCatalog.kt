package pl.prawko.app.data.importing

import android.content.res.AssetManager
import android.database.sqlite.SQLiteException
import android.os.SystemClock
import android.util.Log
import java.io.FileNotFoundException
import java.io.IOException
import kotlinx.coroutines.CancellationException
import pl.prawko.app.data.local.PrawkoDatabase
import pl.prawko.app.data.local.DatasetSource
import pl.prawko.app.data.local.installCatalog
import pl.prawko.app.data.media.HostedMediaVersion

internal const val CatalogAssetPath = "catalog/questions.json"
private const val CatalogLogTag = "PrawkoCatalog"

internal suspend fun installBundledCatalog(assets: AssetManager, database: PrawkoDatabase, playCatalogSha: String? = null) {
    val started = SystemClock.elapsedRealtime()
    try {
        if (playCatalogSha != null) {
            val installed = database.questionDao().dataset(HostedMediaVersion)
            // Room installs the complete catalog and its checksum in a single transaction.
            if (installed?.payloadSha256 == playCatalogSha && installed.source == DatasetSource.VERIFIED_OFFICIAL) return
        }
        val input = try {
            assets.open(CatalogAssetPath, AssetManager.ACCESS_STREAMING)
        } catch (_: FileNotFoundException) {
            return
        }
        val parsed = if (playCatalogSha == null) parseCatalog(input) else readPlayCatalog(input, playCatalogSha)
        val parsedAt = SystemClock.elapsedRealtime()
        val (bundle, payloadSha256) = parsed
        if (database.installCatalog(bundle, payloadSha256)) {
            Log.i(
                CatalogLogTag,
                "Zainstalowano katalog ${bundle.datasetVersion} ${bundle.source}, " +
                    "kategoria ${bundle.category}, pytania: ${bundle.questions.size}, " +
                    "weryfikacja ${parsedAt - started} ms, zapis ${SystemClock.elapsedRealtime() - parsedAt} ms",
            )
        }
    } catch (failure: Exception) {
        when (failure) {
            is CancellationException -> throw failure
            is IOException, is SQLiteException, is IllegalArgumentException, is IllegalStateException ->
                Log.e(CatalogLogTag, "Nie udało się zainstalować katalogu pytań.", failure)
            else -> throw failure
        }
    }
}
