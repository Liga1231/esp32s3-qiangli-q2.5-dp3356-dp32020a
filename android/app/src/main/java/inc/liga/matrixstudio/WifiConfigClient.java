package inc.liga.matrixstudio;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class WifiConfigClient {
    interface ConfigureCallback {
        void onResult(boolean ok, String error);
    }

    interface StatusCallback {
        void onResult(boolean ok, String error, WifiStatus status);
    }

    static final class WifiStatus {
        boolean configured;
        boolean connected;
        boolean connecting;
        boolean failed;
        String ssid = "";
        String ip = "";
        String apIp = "";
        int rssi;
    }

    private final Context context;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    WifiConfigClient(Context context) {
        this.context = context.getApplicationContext();
    }

    void configure(String address, String ssid, String password, ConfigureCallback callback) {
        executor.execute(() -> {
            boolean ok;
            String error = null;
            try {
                String body = "ssid=" + encode(ssid) + "&pass=" + encode(password);
                JSONObject json = post(address, "/wifi", body);
                ok = json.optBoolean("ok", false);
                if (!ok) {
                    error = json.optString("error", "request_failed");
                }
            } catch (Exception exception) {
                ok = false;
                error = exception.getMessage();
            }
            final boolean result = ok;
            final String message = error;
            mainHandler.post(() -> callback.onResult(result, message));
        });
    }

    void status(String address, StatusCallback callback) {
        executor.execute(() -> {
            boolean ok;
            String error = null;
            WifiStatus status = null;
            try {
                JSONObject json = get(address, "/status");
                ok = json.optBoolean("ok", false);
                if (ok) {
                    status = new WifiStatus();
                    status.configured = json.optBoolean("configured");
                    status.connected = json.optBoolean("connected");
                    status.connecting = json.optBoolean("connecting");
                    status.failed = json.optBoolean("failed");
                    status.ssid = json.optString("ssid", "");
                    status.ip = json.optString("ip", "");
                    status.apIp = json.optString("ap_ip", "");
                    status.rssi = json.optInt("rssi", 0);
                } else {
                    error = json.optString("error", "request_failed");
                }
            } catch (Exception exception) {
                ok = false;
                error = exception.getMessage();
            }
            final boolean result = ok;
            final String message = error;
            final WifiStatus value = status;
            mainHandler.post(() -> callback.onResult(result, message, value));
        });
    }

    private JSONObject post(String address, String path, String body) throws Exception {
        HttpURLConnection connection = open(address, path);
        connection.setRequestMethod("POST");
        connection.setDoOutput(true);
        connection.setRequestProperty("Content-Type",
                "application/x-www-form-urlencoded; charset=UTF-8");
        byte[] payload = body.getBytes(StandardCharsets.UTF_8);
        connection.setFixedLengthStreamingMode(payload.length);
        try (OutputStream output = connection.getOutputStream()) {
            output.write(payload);
        }
        return read(connection);
    }

    private JSONObject get(String address, String path) throws Exception {
        HttpURLConnection connection = open(address, path);
        connection.setRequestMethod("GET");
        connection.setRequestProperty("Cache-Control", "no-cache");
        return read(connection);
    }

    private HttpURLConnection open(String address, String path) throws Exception {
        String host = address == null ? "" : address.trim();
        if (host.isEmpty()) {
            throw new Exception("device_address_empty");
        }
        HttpURLConnection connection =
                ConnectionProbe.openHttpConnection(context, new URL("http://" + host + path));
        connection.setConnectTimeout(3000);
        connection.setReadTimeout(3500);
        connection.setUseCaches(false);
        connection.setRequestProperty("Accept", "application/json");
        return connection;
    }

    private JSONObject read(HttpURLConnection connection) throws Exception {
        try {
            int code = connection.getResponseCode();
            InputStream stream = code >= 400
                    ? connection.getErrorStream() : connection.getInputStream();
            String body = stream == null ? "" : readAll(stream);
            JSONObject json = body.isEmpty() ? new JSONObject() : new JSONObject(body);
            if (code < 200 || code >= 300) {
                json.put("ok", false);
                if (!json.has("error")) {
                    json.put("error", "http_" + code);
                }
            }
            return json;
        } finally {
            connection.disconnect();
        }
    }

    private static String readAll(InputStream input) throws Exception {
        StringBuilder result = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(input, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                result.append(line);
            }
        }
        return result.toString();
    }

    private static String encode(String value) throws Exception {
        return URLEncoder.encode(value == null ? "" : value, "UTF-8");
    }
}
