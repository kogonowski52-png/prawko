package pl.prawko.app.data.media;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Serves synthetic media from the test APK's process using only platform classes. */
public final class DemoMediaDocumentsProvider extends ContentProvider {
    private static final Pattern DEMO_VERSION = Pattern.compile("DEMO-fixture-[A-Za-z0-9._-]{1,67}");
    private final Map<String, List<FixtureDocument>> folders = new HashMap<>();

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        String version = version(uri);
        MatrixCursor cursor = new MatrixCursor(projection);
        if ("children".equals(uri.getLastPathSegment())) {
            for (FixtureDocument document : files(version)) {
                cursor.newRow()
                        .add(Document.COLUMN_DOCUMENT_ID, document.file.getName())
                        .add(Document.COLUMN_DISPLAY_NAME, document.file.getName())
                        .add(Document.COLUMN_SIZE, document.file.length())
                        .add(Document.COLUMN_MIME_TYPE, document.mimeType);
            }
        } else {
            cursor.newRow().add(Document.COLUMN_DISPLAY_NAME, version);
        }
        return cursor;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) {
            throw new FileNotFoundException("Read-only DEMO document");
        }
        FixtureDocument document = findDocument(uri);
        if (document == null) {
            throw new FileNotFoundException(DocumentsContract.getDocumentId(uri));
        }
        return ParcelFileDescriptor.open(document.file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(Uri uri) {
        FixtureDocument document = findDocument(uri);
        return document == null ? Document.MIME_TYPE_DIR : document.mimeType;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }

    private FixtureDocument findDocument(Uri uri) {
        for (FixtureDocument document : files(version(uri))) {
            if (document.file.getName().equals(uri.getLastPathSegment())) {
                return document;
            }
        }
        return null;
    }

    private static String version(Uri uri) {
        String version = DocumentsContract.getTreeDocumentId(uri);
        if (!DEMO_VERSION.matcher(version).matches()) {
            throw new IllegalArgumentException("Expected a DEMO fixture folder");
        }
        return version;
    }

    private synchronized List<FixtureDocument> files(String version) {
        return folders.computeIfAbsent(version, this::createDocuments);
    }

    private List<FixtureDocument> createDocuments(String version) {
        Context context = Objects.requireNonNull(getContext());
        File folder = new File(context.getCacheDir(), version);
        try {
            Files.createDirectories(folder.toPath());
            List<FixtureDocument> documents = new ArrayList<>();
            documents.add(writePack(folder, version, "pack-001", "jpg", jpeg()));
            documents.add(writePack(folder, version, "pack-002", "mp4", clip(context)));
            StringBuilder checksums = new StringBuilder();
            for (FixtureDocument document : documents) {
                checksums.append(sha256(Files.readAllBytes(document.file.toPath())))
                        .append("  ").append(document.file.getName()).append('\n');
            }
            File sums = new File(folder, "SHA256SUMS");
            Files.write(sums.toPath(), checksums.toString().getBytes(StandardCharsets.UTF_8));
            documents.add(new FixtureDocument(sums, "text/plain"));
            return documents;
        } catch (IOException | JSONException error) {
            throw new IllegalStateException("Could not create synthetic media fixtures", error);
        }
    }

    private static byte[] jpeg() throws IOException {
        Bitmap bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
        try {
            bitmap.eraseColor(Color.BLUE);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 85, output)) {
                throw new IOException("Could not encode the fixture JPEG");
            }
            return output.toByteArray();
        } finally {
            bitmap.recycle();
        }
    }

    private static byte[] clip(Context context) throws IOException {
        try (InputStream input = context.getAssets().open("demo-clip.mp4")) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int count;
            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
            }
            return output.toByteArray();
        }
    }

    private static FixtureDocument writePack(File folder, String version, String id, String extension, byte[] asset)
            throws IOException, JSONException {
        File target = new File(folder, version + "-" + id + ".zip");
        String path = "media/" + sha256(asset) + "." + extension;
        JSONObject entry = new JSONObject().put("path", path).put("sizeBytes", asset.length);
        JSONObject manifest = new JSONObject().put("schemaVersion", 1).put("datasetVersion", version)
                .put("packId", id).put("files", new JSONArray().put(entry));
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(target.toPath()))) {
            writeEntry(zip, "manifest.json", manifest.toString().getBytes(StandardCharsets.UTF_8));
            writeEntry(zip, path, asset);
        }
        return new FixtureDocument(target, "application/zip");
    }

    private static void writeEntry(ZipOutputStream zip, String path, byte[] contents) throws IOException {
        zip.putNextEntry(new ZipEntry(path));
        zip.write(contents);
        zip.closeEntry();
    }

    private static String sha256(byte[] bytes) {
        try {
            StringBuilder hex = new StringBuilder(64);
            for (byte value : MessageDigest.getInstance("SHA-256").digest(bytes)) {
                hex.append(String.format(Locale.ROOT, "%02x", value));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException error) {
            throw new AssertionError(error);
        }
    }

    private static final class FixtureDocument {
        private final File file;
        private final String mimeType;

        FixtureDocument(File file, String mimeType) {
            this.file = file;
            this.mimeType = mimeType;
        }
    }
}
