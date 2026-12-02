package pl.prawko.app.data.media

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.core.net.toUri
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import pl.prawko.app.data.prawkoPreferences

private const val MAX_FOLDER_CHILDREN = 1_024
private val FolderVersion = stringPreferencesKey("media_import_version")
private val FolderUri = stringPreferencesKey("media_import_uri")
private const val ReadPermission = Intent.FLAG_GRANT_READ_URI_PERMISSION

internal class MediaFolderImport(context: Context, private val media: LocalMediaRepository) {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver
    private val preferences = appContext.prawkoPreferences

    suspend fun rememberedFolder(version: String): Uri? {
        val saved = preferences.data.first()
        return saved[FolderUri]?.takeIf { saved[FolderVersion] == version }?.toUri()
    }

    /** Called only with the result of the user's document-tree selection. */
    suspend fun rememberSelection(version: String, uri: Uri): Boolean = withContext(Dispatchers.IO + NonCancellable) {
        requireTreeUri(uri)
        val previous = try {
            preferences.data.first()[FolderUri]
        } catch (_: IOException) {
            return@withContext false
        }
        try {
            resolver.takePersistableUriPermission(uri, ReadPermission)
        } catch (_: SecurityException) {
            return@withContext false
        }
        try {
            preferences.edit { saved ->
                saved[FolderVersion] = version
                saved[FolderUri] = uri.toString()
            }
        } catch (_: IOException) {
            if (previous != uri.toString()) releaseAccess(uri)
            return@withContext false
        }
        if (previous != null && previous != uri.toString()) releaseAccess(previous.toUri())
        true
    }

    suspend fun inspect(version: String, folder: Uri): MediaImportPlan = withContext(Dispatchers.IO) {
        media.recoverInterruptedInstallations(version)
        planMediaImport(version, readFolder(folder), media::availableSpace) { checksum ->
            media.verifiedInstallation(version, checksum)
        }
    }

    suspend fun install(plan: MediaImportPlan, onUpdate: (MediaImportPlan, String?) -> Unit): MediaImportPlan =
        withContext(Dispatchers.IO) {
            installMediaBatch(
                initialPlan = plan,
                freeSpace = media::availableSpace,
                install = { checksum, document ->
                    document.open().use { input ->
                        media.installPack(plan.datasetVersion, input, checksum.sha256, checksum.packId, document.sizeBytes)
                    }
                },
                onUpdate = onUpdate,
            )
        }

    private fun readFolder(folder: Uri): MediaFolderContents {
        requireTreeUri(folder)
        val documentId = DocumentsContract.getTreeDocumentId(folder)
        val document = DocumentsContract.buildDocumentUriUsingTree(folder, documentId)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(folder, documentId)
        val name = resolver.query(document, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0)?.take(120) else null
        }
        val projection = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE,
        )
        val cursor = resolver.query(children, projection, null, null, null)
            ?: throw IOException("Nie udało się odczytać folderu.")
        val files = cursor.use {
            val idColumn = it.getColumnIndexOrThrow(Document.COLUMN_DOCUMENT_ID)
            val nameColumn = it.getColumnIndexOrThrow(Document.COLUMN_DISPLAY_NAME)
            val typeColumn = it.getColumnIndexOrThrow(Document.COLUMN_MIME_TYPE)
            val sizeColumn = it.getColumnIndex(Document.COLUMN_SIZE)
            buildList {
                var inspected = 0
                while (it.moveToNext()) {
                    require(++inspected <= MAX_FOLDER_CHILDREN) { "Wybierz osobny podfolder z paczkami multimediów." }
                    if (it.getString(typeColumn) == Document.MIME_TYPE_DIR) continue
                    val fileName = it.getString(nameColumn) ?: continue
                    if (fileName != MEDIA_CHECKSUM_FILE && !fileName.endsWith(".zip", ignoreCase = true)) continue
                    require(fileName.length <= 120) { "Folder zawiera plik ZIP o nieprawidłowej nazwie." }
                    val uri = DocumentsContract.buildDocumentUriUsingTree(folder, it.getString(idColumn))
                    val size = if (sizeColumn < 0 || it.isNull(sizeColumn)) null else it.getLong(sizeColumn).takeIf { bytes -> bytes >= 0 }
                    add(MediaFolderDocument(fileName, size) {
                        resolver.openInputStream(uri) ?: throw IOException("Plik z folderu jest niedostępny.")
                    })
                }
            }
        }
        return MediaFolderContents(name?.takeIf(String::isNotBlank) ?: "Wybrany folder", files)
    }

    private fun requireTreeUri(uri: Uri) {
        require(uri.scheme == ContentResolver.SCHEME_CONTENT && DocumentsContract.isTreeUri(uri)) {
            "Wskaż folder w systemowym oknie wyboru plików."
        }
    }

    private fun releaseAccess(uri: Uri) {
        try {
            resolver.releasePersistableUriPermission(uri, ReadPermission)
        } catch (_: SecurityException) {
            // The provider may already have revoked this grant.
        }
    }
}
