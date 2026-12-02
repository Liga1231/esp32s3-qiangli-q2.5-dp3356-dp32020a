package inc.liga.matrixstudio;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class LibraryStore {
    public static final long MAX_BYTES = 20L * 1024L * 1024L;
    private static final String PREFS = "matrix_studio";
    private static final String KEY = "matrix-studio-library-v1";
    private static final int MATRIX_WIDTH = 128;
    private static final int MATRIX_HEIGHT = 128;
    private static final Map<String, String> EXTENSIONS = createExtensions();

    private final Context context;
    private final SharedPreferences preferences;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public LibraryStore(Context context) {
        this.context = context.getApplicationContext();
        this.preferences = this.context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public interface AddCallback {
        void onSuccess(LibraryImage image);
        void onError(String message);
    }

    public interface ListCallback {
        void onResult(List<LibraryImage> images);
    }

    public void load(final ListCallback callback) {
        executor.execute(() -> {
            List<LibraryImage> images = loadBlocking();
            mainHandler.post(() -> callback.onResult(images));
        });
    }

    public List<LibraryImage> loadBlocking() {
        List<LibraryImage> images = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(preferences.getString(KEY, "[]"));
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.getJSONObject(i);
                String filePath = item.optString("filePath");
                File file = new File(filePath);
                if (!file.isFile()) {
                    continue;
                }
                LibraryImage image = new LibraryImage();
                image.clientId = item.optString("clientId");
                image.fileName = item.optString("fileName", "image");
                image.mimeType = item.optString("mimeType");
                image.uriString = item.optString("uriString");
                image.filePath = file.getAbsolutePath();
                image.thumbnailPath = emptyToNull(item.optString("thumbnailPath"));
                image.hash = emptyToNull(item.optString("hash"));
                image.createdAt = item.optLong("createdAt");
                image.sizeBytes = item.optLong("sizeBytes", file.length());
                image.width = item.optInt("width");
                image.height = item.optInt("height");
                images.add(image);
            }
        } catch (Exception ignored) {
        }
        Collections.sort(images, (left, right) -> Long.compare(right.createdAt, left.createdAt));
        return images;
    }

    public void add(Uri uri, AddCallback callback) {
        executor.execute(() -> {
            try {
                LibraryImage image = addBlocking(uri);
                mainHandler.post(() -> callback.onSuccess(image));
            } catch (Exception exception) {
                String rawMessage = exception.getMessage();
                final String message = rawMessage == null
                        ? context.getString(R.string.library_failed) : rawMessage;
                mainHandler.post(() -> callback.onError(message));
            }
        });
    }

    public void saveFrame(byte[] rgbFrame) {
        executor.execute(() -> {
            try {
                saveFrameBlocking(rgbFrame);
            } catch (Exception ignored) {
            }
        });
    }

    public boolean delete(String clientId) {
        List<LibraryImage> images = loadBlocking();
        LibraryImage removed = null;
        for (LibraryImage image : images) {
            if (image.clientId.equals(clientId)) {
                removed = image;
                break;
            }
        }
        if (removed == null) {
            return false;
        }
        images.remove(removed);
        new File(removed.filePath).delete();
        if (removed.thumbnailPath != null) {
            new File(removed.thumbnailPath).delete();
        }
        return save(images);
    }

    private LibraryImage addBlocking(Uri uri) throws Exception {
        String mimeType = context.getContentResolver().getType(uri);
        if (mimeType == null || !EXTENSIONS.containsKey(mimeType)) {
            throw new Exception(context.getString(R.string.library_unsupported));
        }

        long declaredSize = -1;
        String fileName = "image";
        try (android.database.Cursor cursor = context.getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                int sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (nameIndex >= 0) {
                    fileName = cursor.getString(nameIndex);
                }
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                    declaredSize = cursor.getLong(sizeIndex);
                }
            }
        }

        File imagesDirectory = new File(context.getFilesDir(), "matrix-library/images");
        if (!imagesDirectory.isDirectory() && !imagesDirectory.mkdirs()) {
            throw new Exception(context.getString(R.string.library_failed));
        }
        String clientId = UUID.randomUUID().toString();
        File destination = new File(imagesDirectory, clientId + "." + EXTENSIONS.get(mimeType));
        long copiedSize = copy(uri, destination);
        if (copiedSize > MAX_BYTES || (declaredSize > MAX_BYTES && copiedSize == 0)) {
            destination.delete();
            throw new Exception(context.getString(R.string.library_too_large));
        }

        int[] dimensions = readDimensions(destination);
        File thumbnail = createThumbnail(destination, clientId);

        LibraryImage image = new LibraryImage();
        image.clientId = clientId;
        image.fileName = fileName == null || fileName.trim().isEmpty() ? "image" : fileName;
        image.mimeType = mimeType;
        image.uriString = uri.toString();
        image.filePath = destination.getAbsolutePath();
        image.thumbnailPath = thumbnail == null ? null : thumbnail.getAbsolutePath();
        image.createdAt = System.currentTimeMillis();
        image.sizeBytes = copiedSize;
        image.width = dimensions[0];
        image.height = dimensions[1];

        List<LibraryImage> images = loadBlocking();
        images.add(0, image);
        if (!save(images)) {
            throw new Exception(context.getString(R.string.library_failed));
        }
        return image;
    }

    private LibraryImage saveFrameBlocking(byte[] rgbFrame) throws Exception {
        if (rgbFrame == null || rgbFrame.length != MATRIX_WIDTH * MATRIX_HEIGHT * 3) {
            throw new Exception("Invalid matrix frame");
        }

        String hash = sha256(rgbFrame);
        List<LibraryImage> images = loadBlocking();
        LibraryImage target = null;
        for (LibraryImage image : images) {
            if (hash.equals(image.hash)) {
                target = image;
                break;
            }
        }

        File imagesDirectory = new File(context.getFilesDir(), "matrix-library/images");
        if (!imagesDirectory.isDirectory() && !imagesDirectory.mkdirs()) {
            throw new Exception("Cannot create library directory");
        }

        if (target == null) {
            String clientId = UUID.randomUUID().toString();
            String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
            File destination = new File(imagesDirectory, "matrix_" + timestamp + "_" + hash.substring(0, 8) + ".png");
            target = new LibraryImage();
            target.clientId = clientId;
            target.fileName = destination.getName();
            target.mimeType = "image/png";
            target.uriString = "";
            target.filePath = destination.getAbsolutePath();
            target.thumbnailPath = new File(context.getFilesDir(), "matrix-library/thumbs/" + clientId + ".webp")
                    .getAbsolutePath();
            target.hash = hash;
            target.createdAt = System.currentTimeMillis();
            target.width = MATRIX_WIDTH;
            target.height = MATRIX_HEIGHT;
            images.add(0, target);
        } else {
            File oldFile = new File(target.filePath);
            File oldThumbnail = target.thumbnailPath == null ? null : new File(target.thumbnailPath);
            target.fileName = "matrix_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
                    .format(new Date()) + "_" + hash.substring(0, 8) + ".png";
            target.filePath = new File(imagesDirectory, target.fileName).getAbsolutePath();
            target.mimeType = "image/png";
            target.width = MATRIX_WIDTH;
            target.height = MATRIX_HEIGHT;
            target.createdAt = System.currentTimeMillis();
            oldFile.delete();
            if (oldThumbnail != null) {
                oldThumbnail.delete();
            }
        }

        Bitmap bitmap = rgbToBitmap(rgbFrame);
        try {
            writeBitmap(bitmap, new File(target.filePath));
            target.sizeBytes = new File(target.filePath).length();
            File thumbnail = createThumbnailFromBitmap(bitmap, target.clientId);
            target.thumbnailPath = thumbnail == null ? null : thumbnail.getAbsolutePath();
        } finally {
            bitmap.recycle();
        }

        if (!save(images)) {
            throw new Exception("Cannot save library metadata");
        }
        return target;
    }

    private long copy(Uri uri, File destination) throws Exception {
        long copied = 0;
        try (InputStream input = context.getContentResolver().openInputStream(uri);
             OutputStream output = new FileOutputStream(destination)) {
            if (input == null) {
                throw new Exception(context.getString(R.string.library_failed));
            }
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
                copied += read;
                if (copied > MAX_BYTES) {
                    throw new Exception(context.getString(R.string.library_too_large));
                }
            }
        }
        return copied;
    }

    private int[] readDimensions(File file) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), options);
        return new int[]{Math.max(0, options.outWidth), Math.max(0, options.outHeight)};
    }

    private File createThumbnail(File source, String clientId) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(source.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return null;
        }

        BitmapFactory.Options decode = new BitmapFactory.Options();
        decode.inSampleSize = calculateSampleSize(bounds.outWidth, bounds.outHeight, 320);
        Bitmap bitmap = BitmapFactory.decodeFile(source.getAbsolutePath(), decode);
        if (bitmap == null) {
            return null;
        }
        File result = createThumbnailFromBitmap(bitmap, clientId);
        bitmap.recycle();
        return result;
    }

    private File createThumbnailFromBitmap(Bitmap source, String clientId) {
        File thumbsDirectory = new File(context.getFilesDir(), "matrix-library/thumbs");
        if (!thumbsDirectory.isDirectory() && !thumbsDirectory.mkdirs()) {
            return null;
        }
        int maximum = 320;
        int sample = calculateSampleSize(source.getWidth(), source.getHeight(), maximum);
        int width = Math.max(1, source.getWidth() / sample);
        int height = Math.max(1, source.getHeight() / sample);
        Bitmap thumbnail = Bitmap.createScaledBitmap(source, width, height, true);
        File destination = new File(thumbsDirectory, clientId + ".webp");
        try (OutputStream output = new FileOutputStream(destination)) {
            if (!thumbnail.compress(Bitmap.CompressFormat.WEBP_LOSSY, 75, output)) {
                destination.delete();
                return null;
            }
        } catch (Exception exception) {
            destination.delete();
            return null;
        } finally {
            if (thumbnail != source) {
                thumbnail.recycle();
            }
        }
        return destination;
    }

    private void writeBitmap(Bitmap bitmap, File destination) throws Exception {
        File parent = destination.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new Exception("Cannot create library directory");
        }
        try (OutputStream output = new FileOutputStream(destination)) {
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                throw new Exception("Cannot write matrix frame");
            }
        }
    }

    private static Bitmap rgbToBitmap(byte[] rgb) {
        int[] pixels = new int[MATRIX_WIDTH * MATRIX_HEIGHT];
        for (int i = 0; i < pixels.length; i++) {
            int offset = i * 3;
            int red = rgb[offset] & 0xFF;
            int green = rgb[offset + 1] & 0xFF;
            int blue = rgb[offset + 2] & 0xFF;
            pixels[i] = 0xFF000000 | (red << 16) | (green << 8) | blue;
        }
        return Bitmap.createBitmap(pixels, MATRIX_WIDTH, MATRIX_HEIGHT, Bitmap.Config.ARGB_8888);
    }

    private static String sha256(byte[] value) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(value);
        StringBuilder result = new StringBuilder(hash.length * 2);
        for (byte item : hash) {
            result.append(String.format("%02x", item & 0xFF));
        }
        return result.toString();
    }

    private static int calculateSampleSize(int width, int height, int maximum) {
        int sample = 1;
        while (width / sample > maximum * 2 && height / sample > maximum * 2) {
            sample *= 2;
        }
        return sample;
    }

    private boolean save(List<LibraryImage> images) {
        try {
            JSONArray array = new JSONArray();
            for (LibraryImage image : images) {
                JSONObject item = new JSONObject();
                item.put("clientId", image.clientId);
                item.put("fileName", image.fileName);
                item.put("mimeType", image.mimeType);
                item.put("uriString", image.uriString);
                item.put("filePath", image.filePath);
                item.put("thumbnailPath", image.thumbnailPath == null ? "" : image.thumbnailPath);
                item.put("hash", image.hash == null ? "" : image.hash);
                item.put("createdAt", image.createdAt);
                item.put("sizeBytes", image.sizeBytes);
                item.put("width", image.width);
                item.put("height", image.height);
                array.put(item);
            }
            preferences.edit().putString(KEY, array.toString()).apply();
            return true;
        } catch (Exception exception) {
            return false;
        }
    }

    private static String emptyToNull(String value) {
        return value == null || value.isEmpty() ? null : value;
    }

    private static Map<String, String> createExtensions() {
        Map<String, String> values = new HashMap<>();
        values.put("image/png", "png");
        values.put("image/jpeg", "jpg");
        values.put("image/jpg", "jpg");
        values.put("image/webp", "webp");
        values.put("image/gif", "gif");
        values.put("image/bmp", "bmp");
        values.put("image/heic", "heic");
        values.put("image/heif", "heif");
        return Collections.unmodifiableMap(values);
    }
}
