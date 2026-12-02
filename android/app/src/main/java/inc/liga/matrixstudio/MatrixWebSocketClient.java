package inc.liga.matrixstudio;

import android.content.Context;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Minimal RFC 6455 WebSocket client used to push a single RGB888 frame to the
 * ESP32 matrix without opening the web interface.
 */
final class MatrixWebSocketClient {
    private static final int CONNECT_TIMEOUT_MS = 5000;
    private static final int READ_TIMEOUT_MS = 8000;
    private static final int CLOSE_TIMEOUT_MS = 1200;
    private static final String WEBSOCKET_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    private static final byte[] EMPTY = new byte[0];

    private MatrixWebSocketClient() {
    }

    static void sendFrame(Context context, String host, byte[] payload) throws IOException {
        sendFrame(context, host, 80, payload);
    }

    static void sendFrame(Context context, String host, int port, byte[] payload) throws IOException {
        if (host == null || host.trim().isEmpty()) {
            throw new IOException("Адрес матрицы не задан");
        }
        if (payload == null || payload.length == 0) {
            throw new IOException("Пустой кадр");
        }

        Socket socket = ConnectionProbe.createSocket(context);
        try {
            socket.connect(new InetSocketAddress(host.trim(), port), CONNECT_TIMEOUT_MS);
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(READ_TIMEOUT_MS);

            OutputStream output = socket.getOutputStream();
            InputStream input = new BufferedInputStream(socket.getInputStream());

            String key = createKey();
            String request = "GET /ws HTTP/1.1\r\n"
                    + "Host: " + host.trim() + "\r\n"
                    + "Upgrade: websocket\r\n"
                    + "Connection: Upgrade\r\n"
                    + "Sec-WebSocket-Key: " + key + "\r\n"
                    + "Sec-WebSocket-Version: 13\r\n"
                    + "Origin: http://" + host.trim() + "\r\n"
                    + "\r\n";
            output.write(request.getBytes(StandardCharsets.US_ASCII));
            output.flush();

            readHandshake(input, key);
            writeFrame(output, 0x2, payload);
            output.flush();
            awaitClose(socket, input, output);
        } finally {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    private static void readHandshake(InputStream input, String key) throws IOException {
        String status = readLine(input);
        if (status == null || !status.toUpperCase(Locale.ROOT).contains(" 101")) {
            throw new IOException("Матрица отклонила WebSocket: " + (status == null ? "нет ответа" : status));
        }

        String accept = null;
        int headerBytes = 0;
        String line;
        while ((line = readLine(input)) != null) {
            if (line.isEmpty()) {
                break;
            }
            headerBytes += line.length() + 2;
            if (headerBytes > 16 * 1024) {
                throw new IOException("Слишком большой ответ матрицы");
            }
            int colon = line.indexOf(':');
            if (colon <= 0) {
                continue;
            }
            String name = line.substring(0, colon).trim();
            String value = line.substring(colon + 1).trim();
            if ("Sec-WebSocket-Accept".equalsIgnoreCase(name)) {
                accept = value;
            }
        }
        if (accept != null && !accept.equals(expectedAccept(key))) {
            throw new IOException("Неверный ответ WebSocket от матрицы");
        }
    }

    private static void awaitClose(Socket socket, InputStream input, OutputStream output) {
        try {
            socket.setSoTimeout(CLOSE_TIMEOUT_MS);
            writeFrame(output, 0x8, EMPTY);
            output.flush();
            while (true) {
                int first = input.read();
                if (first < 0) {
                    return;
                }
                int second = input.read();
                if (second < 0) {
                    return;
                }
                int opcode = first & 0x0F;
                boolean masked = (second & 0x80) != 0;
                long length = second & 0x7F;
                if (length == 126) {
                    length = readUnsigned(input, 2);
                } else if (length == 127) {
                    length = readUnsigned(input, 8);
                }
                if (length < 0) {
                    return;
                }
                if (masked) {
                    skipFully(input, 4);
                }
                skipFully(input, length);
                if (opcode == 0x8) {
                    return;
                }
            }
        } catch (IOException ignored) {
            // The frame was already written; a missing close echo is harmless.
        }
    }

    private static void writeFrame(OutputStream output, int opcode, byte[] payload) throws IOException {
        int length = payload.length;
        int extended = length < 126 ? 0 : (length <= 0xFFFF ? 2 : 8);
        byte[] mask = new byte[4];
        ThreadLocalRandom.current().nextBytes(mask);

        ByteArrayOutputStream frame = new ByteArrayOutputStream(length + extended + 8);
        frame.write(0x80 | (opcode & 0x0F));
        if (extended == 0) {
            frame.write(0x80 | length);
        } else if (extended == 2) {
            frame.write(0x80 | 126);
            frame.write((length >>> 8) & 0xFF);
            frame.write(length & 0xFF);
        } else {
            frame.write(0x80 | 127);
            long value = length;
            for (int shift = 56; shift >= 0; shift -= 8) {
                frame.write((int) ((value >>> shift) & 0xFF));
            }
        }
        frame.write(mask, 0, mask.length);
        for (int i = 0; i < length; i++) {
            frame.write(payload[i] ^ mask[i & 3]);
        }
        output.write(frame.toByteArray());
    }

    private static String readLine(InputStream input) throws IOException {
        StringBuilder line = new StringBuilder();
        int previous = -1;
        while (true) {
            int value = input.read();
            if (value < 0) {
                if (line.length() == 0) {
                    return null;
                }
                throw new EOFException("Ответ матрицы оборвался");
            }
            if (value == '\n' && previous == '\r') {
                line.setLength(line.length() - 1);
                return line.toString();
            }
            line.append((char) value);
            previous = value;
            if (line.length() > 8192) {
                throw new IOException("Строка ответа матрицы слишком длинная");
            }
        }
    }

    private static long readUnsigned(InputStream input, int bytes) throws IOException {
        long value = 0;
        for (int i = 0; i < bytes; i++) {
            int next = input.read();
            if (next < 0) {
                throw new EOFException("Ответ матрицы оборвался");
            }
            value = (value << 8) | (next & 0xFF);
        }
        return value;
    }

    private static void skipFully(InputStream input, long count) throws IOException {
        long remaining = count;
        while (remaining > 0) {
            long skipped = input.skip(remaining);
            if (skipped <= 0) {
                if (input.read() < 0) {
                    throw new EOFException("Ответ матрицы оборвался");
                }
                skipped = 1;
            }
            remaining -= skipped;
        }
    }

    private static String createKey() {
        byte[] nonce = new byte[16];
        ThreadLocalRandom.current().nextBytes(nonce);
        return Base64.getEncoder().encodeToString(nonce);
    }

    private static String expectedAccept(String key) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            byte[] hash = digest.digest((key + WEBSOCKET_GUID).getBytes(StandardCharsets.US_ASCII));
            return Base64.getEncoder().encodeToString(hash);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-1 недоступен", exception);
        }
    }
}
