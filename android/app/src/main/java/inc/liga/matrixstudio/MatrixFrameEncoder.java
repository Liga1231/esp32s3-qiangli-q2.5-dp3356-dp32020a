package inc.liga.matrixstudio;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.media.ExifInterface;

import java.io.File;
import java.io.IOException;

/**
 * Converts a library image into the exact 49 155-byte RGB888 packet expected by
 * the ESP32 firmware (0x05, 128, 128, 49 152 RGB bytes).
 */
final class MatrixFrameEncoder {
    static final int SIZE = 128;
    static final int PIXELS = SIZE * SIZE;
    static final int PACKET_BYTES = 3 + PIXELS * 3;

    private static final int MAX_DECODE_SIDE = 1024;
    private static final float DEFAULT_SHARPNESS = 0.30f;
    private static final float DEFAULT_SATURATION = 0.20f;

    private MatrixFrameEncoder() {
    }

    static byte[] createPacket(File file) throws IOException {
        if (file == null || !file.isFile()) {
            throw new IOException("Файл изображения не найден");
        }
        Bitmap bitmap = decode(file);
        try {
            bitmap = orient(bitmap, file);
            int width = bitmap.getWidth();
            int height = bitmap.getHeight();
            int[] pixels;
            if (width == SIZE && height == SIZE) {
                pixels = new int[PIXELS];
                bitmap.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE);
            } else {
                pixels = fitOnMatrix(bitmap);
                enhance(pixels);
            }
            return toPacket(pixels);
        } finally {
            if (!bitmap.isRecycled()) {
                bitmap.recycle();
            }
        }
    }

    private static Bitmap decode(File file) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new IOException("Не удалось прочитать изображение");
        }

        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        options.inScaled = false;
        options.inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight);

        Bitmap bitmap;
        try {
            bitmap = BitmapFactory.decodeFile(file.getAbsolutePath(), options);
        } catch (OutOfMemoryError error) {
            throw new IOException("Изображение слишком большое", error);
        }
        if (bitmap == null) {
            throw new IOException("Не удалось декодировать изображение");
        }
        return bitmap;
    }

    private static int sampleSize(int width, int height) {
        int maximum = Math.max(width, height);
        int sample = 1;
        while (maximum / sample > MAX_DECODE_SIDE) {
            sample *= 2;
        }
        return sample;
    }

    private static Bitmap orient(Bitmap bitmap, File file) {
        int orientation = ExifInterface.ORIENTATION_NORMAL;
        try {
            ExifInterface exif = new ExifInterface(file.getAbsolutePath());
            orientation = exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        } catch (Exception ignored) {
            return bitmap;
        }
        if (orientation == ExifInterface.ORIENTATION_NORMAL
                || orientation == ExifInterface.ORIENTATION_UNDEFINED) {
            return bitmap;
        }

        Matrix matrix = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                matrix.setScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_ROTATE_180:
                matrix.setRotate(180);
                break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                matrix.setScale(1, -1);
                break;
            case ExifInterface.ORIENTATION_TRANSPOSE:
                matrix.setRotate(90);
                matrix.postScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_ROTATE_90:
                matrix.setRotate(90);
                break;
            case ExifInterface.ORIENTATION_TRANSVERSE:
                matrix.setRotate(-90);
                matrix.postScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_ROTATE_270:
                matrix.setRotate(-90);
                break;
            default:
                return bitmap;
        }

        try {
            Bitmap rotated = Bitmap.createBitmap(
                    bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
            if (rotated != bitmap) {
                bitmap.recycle();
            }
            return rotated;
        } catch (Exception ignored) {
            return bitmap;
        }
    }

    private static int[] fitOnMatrix(Bitmap source) {
        Bitmap target = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(target);
        canvas.drawColor(Color.BLACK);

        float scale = Math.min(
                SIZE / (float) source.getWidth(), SIZE / (float) source.getHeight());
        float width = source.getWidth() * scale;
        float height = source.getHeight() * scale;
        float left = (SIZE - width) / 2f;
        float top = (SIZE - height) / 2f;
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        canvas.drawBitmap(source, null, new RectF(left, top, left + width, top + height), paint);

        int[] pixels = new int[PIXELS];
        target.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE);
        target.recycle();
        return pixels;
    }

    /**
     * Mirrors the web studio's default tone settings (sharpness 30%, saturation
     * +20%) so a photo sent from the library looks like one sent from the web UI.
     * Exact 128x128 matrix frames bypass this method and stay untouched.
     */
    private static void enhance(int[] pixels) {
        final int[] source = pixels.clone();
        final float amount = DEFAULT_SHARPNESS * 1.5f;
        for (int y = 1; y < SIZE - 1; y++) {
            int row = y * SIZE;
            for (int x = 1; x < SIZE - 1; x++) {
                int index = row + x;
                int center = source[index];
                int left = source[index - 1];
                int right = source[index + 1];
                int up = source[index - SIZE];
                int down = source[index + SIZE];
                pixels[index] = sharpen(center, left, right, up, down, amount);
            }
        }

        final float multiplier = 1f + DEFAULT_SATURATION;
        for (int i = 0; i < pixels.length; i++) {
            int color = pixels[i];
            float red = (color >>> 16) & 0xFF;
            float green = (color >>> 8) & 0xFF;
            float blue = color & 0xFF;
            float gray = 0.299f * red + 0.587f * green + 0.114f * blue;
            int outRed = clamp(gray + multiplier * (red - gray));
            int outGreen = clamp(gray + multiplier * (green - gray));
            int outBlue = clamp(gray + multiplier * (blue - gray));
            pixels[i] = 0xFF000000 | (outRed << 16) | (outGreen << 8) | outBlue;
        }
    }

    private static int sharpen(int center, int left, int right, int up, int down, float amount) {
        int red = sharpenChannel(
                (center >>> 16) & 0xFF, (left >>> 16) & 0xFF, (right >>> 16) & 0xFF,
                (up >>> 16) & 0xFF, (down >>> 16) & 0xFF, amount);
        int green = sharpenChannel(
                (center >>> 8) & 0xFF, (left >>> 8) & 0xFF, (right >>> 8) & 0xFF,
                (up >>> 8) & 0xFF, (down >>> 8) & 0xFF, amount);
        int blue = sharpenChannel(
                center & 0xFF, left & 0xFF, right & 0xFF, up & 0xFF, down & 0xFF, amount);
        return 0xFF000000 | (red << 16) | (green << 8) | blue;
    }

    private static int sharpenChannel(int center, int left, int right, int up, int down, float amount) {
        float average = (left + right + up + down) * 0.25f;
        return clamp(center + (center - average) * amount);
    }

    private static int clamp(float value) {
        if (value <= 0f) {
            return 0;
        }
        if (value >= 255f) {
            return 255;
        }
        return Math.round(value);
    }

    private static byte[] toPacket(int[] pixels) {
        byte[] packet = new byte[PACKET_BYTES];
        packet[0] = 0x05;
        packet[1] = (byte) SIZE;
        packet[2] = (byte) SIZE;
        int offset = 3;
        for (int pixel : pixels) {
            packet[offset++] = (byte) ((pixel >>> 16) & 0xFF);
            packet[offset++] = (byte) ((pixel >>> 8) & 0xFF);
            packet[offset++] = (byte) (pixel & 0xFF);
        }
        return packet;
    }
}
