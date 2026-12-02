package inc.liga.matrixstudio;

import android.os.Handler;
import android.os.Looper;
import android.webkit.JavascriptInterface;

import java.util.Arrays;
import java.util.Base64;

public class MatrixFrameBridge {
    public interface Listener {
        void onFrameCaptured();
    }

    private final LibraryStore libraryStore;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private Listener listener;

    public MatrixFrameBridge(LibraryStore libraryStore) {
        this.libraryStore = libraryStore;
    }

    public void setListener(Listener value) {
        listener = value;
    }

    public static boolean isMatrixFrame(byte[] packet) {
        return packet != null
                && packet.length == 49155
                && (packet[0] & 0xFF) == 0x05
                && (packet[1] & 0xFF) == 128
                && (packet[2] & 0xFF) == 128;
    }

    public static byte[] extractRgbFrame(byte[] packet) {
        return Arrays.copyOfRange(packet, 3, packet.length);
    }

    @JavascriptInterface
    public void saveFrame(String encodedFrame) {
        try {
            byte[] packet = Base64.getDecoder().decode(encodedFrame);
            if (isMatrixFrame(packet)) {
                libraryStore.saveFrame(extractRgbFrame(packet));
                mainHandler.post(() -> {
                    if (listener != null) {
                        listener.onFrameCaptured();
                    }
                });
            }
        } catch (Exception ignored) {
        }
    }
}
