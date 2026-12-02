package pl.prawko.app.data.media

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

/** Provides generated DEMO documents from the test APK only. */
class DemoMediaDocumentsProvider : ContentProvider() {
    private val folders = mutableMapOf<String, List<FixtureDocument>>()

    override fun onCreate() = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        val version = version(uri)
        val columns = requireNotNull(projection)
        val cursor = MatrixCursor(columns)
        if (uri.lastPathSegment == "children") {
            for (file in files(version)) {
                cursor.addRow(columns.map { column ->
                    when (column) {
                        Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME -> file.name
                        Document.COLUMN_SIZE -> file.file.length()
                        Document.COLUMN_MIME_TYPE -> file.mimeType
                        else -> null
                    }
                })
            }
        } else {
            cursor.addRow(columns.map { column -> if (column == Document.COLUMN_DISPLAY_NAME) "DEMO " + version else null })
        }
        return cursor
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("Read-only DEMO document")
        val id = DocumentsContract.getDocumentId(uri)
        val file = files(version(uri)).firstOrNull { it.name == id } ?: throw FileNotFoundException(id)
        return ParcelFileDescriptor.open(file.file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String =
        files(version(uri)).firstOrNull { it.name == uri.lastPathSegment }?.mimeType ?: Document.MIME_TYPE_DIR

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()

    private fun version(uri: Uri): String = DocumentsContract.getTreeDocumentId(uri).also {
        require(it.startsWith("DEMO-fixture-") && MediaVersionPattern.matches(it))
    }

    private fun files(version: String): List<FixtureDocument> = synchronized(folders) {
        folders.getOrPut(version) {
            val context = requireNotNull(context)
            val folder = File(context.cacheDir, version).apply { mkdirs() }
            val jpeg = ByteArrayOutputStream().use { output ->
                val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
                try {
                    bitmap.eraseColor(Color.BLUE)
                    check(bitmap.compress(Bitmap.CompressFormat.JPEG, 85, output))
                } finally {
                    bitmap.recycle()
                }
                output.toByteArray()
            }
            val clip = context.assets.open("demo-clip.mp4").use { it.readBytes() }
            val packs = listOf("pack-001" to ("jpg" to jpeg), "pack-002" to ("mp4" to clip)).map { (id, asset) ->
                val (extension, bytes) = asset
                val name = "$version-$id.zip"
                val target = File(folder, name)
                val path = "media/${fixtureHash(bytes)}.$extension"
                val entry = JSONObject().put("path", path).put("sizeBytes", bytes.size)
                val manifest = JSONObject().put("schemaVersion", 1).put("datasetVersion", version)
                    .put("packId", id).put("files", JSONArray().put(entry))
                ZipOutputStream(target.outputStream()).use { zip ->
                    for ((entryName, contents) in mapOf("manifest.json" to manifest.toString().toByteArray(), path to bytes)) {
                        zip.putNextEntry(ZipEntry(entryName))
                        zip.write(contents)
                        zip.closeEntry()
                    }
                }
                FixtureDocument(name, "application/zip", target)
            }
            val sums = File(folder, "SHA256SUMS")
            sums.writeText(packs.joinToString("\n") { "${fixtureHash(it.file.readBytes())}  ${it.name}" })
            listOf(FixtureDocument("SHA256SUMS", "text/plain", sums)) + packs
        }
    }

    private data class FixtureDocument(val name: String, val mimeType: String, val file: File)
}

private fun fixtureHash(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
