package inc.liga.matrixstudio;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Prepares a library frame on a worker thread and pushes it to the matrix.
 */
final class MatrixSender {
    interface Callback {
        void onResult(boolean success, String error);
    }

    private final Context context;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    MatrixSender(Context context) {
        this.context = context.getApplicationContext();
    }

    void send(String address, LibraryImage image, Callback callback) {
        if (image == null) {
            callback.onResult(false, "Изображение не выбрано");
            return;
        }
        final String filePath = image.filePath;
        executor.execute(() -> {
            boolean success;
            String error = null;
            try {
                byte[] packet = MatrixFrameEncoder.createPacket(new File(filePath));
                MatrixWebSocketClient.sendFrame(context, address, packet);
                success = true;
            } catch (Exception | OutOfMemoryError exception) {
                success = false;
                String message = exception.getMessage();
                error = message == null || message.trim().isEmpty()
                        ? exception.getClass().getSimpleName() : message;
            }
            final boolean result = success;
            final String message = error;
            mainHandler.post(() -> callback.onResult(result, message));
        });
    }
}
