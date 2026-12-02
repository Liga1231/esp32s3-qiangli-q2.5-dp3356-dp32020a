package inc.liga.matrixstudio;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Handler;
import android.os.Looper;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.Socket;
import java.net.URL;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ConnectionProbe {
    private static final CopyOnWriteArraySet<Network> WIFI_NETWORKS = new CopyOnWriteArraySet<>();
    private static volatile boolean wifiTrackerRegistered;
    public enum Status {
        IDLE,
        CHECKING,
        ONLINE,
        OFFLINE,
        NO_NETWORK,
        INVALID,
        PERMISSION
    }

    public static class Result {
        public final Status status;
        public final long checkedAt;

        public Result(Status status, long checkedAt) {
            this.status = status;
            this.checkedAt = checkedAt;
        }
    }

    public interface Callback {
        void onResult(Result result);
    }

    private final Context context;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public ConnectionProbe(Context context) {
        this.context = context.getApplicationContext();
        ensureWifiTracker(this.context);
    }

    public static void ensureWifiTracker(Context context) {
        if (wifiTrackerRegistered || context == null) {
            return;
        }
        synchronized (ConnectionProbe.class) {
            if (wifiTrackerRegistered) {
                return;
            }
            ConnectivityManager manager = (ConnectivityManager) context.getApplicationContext()
                    .getSystemService(Context.CONNECTIVITY_SERVICE);
            if (manager == null) {
                return;
            }
            try {
                NetworkRequest request = new NetworkRequest.Builder()
                        .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                        .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        .removeCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                        .build();
                manager.registerNetworkCallback(request, new ConnectivityManager.NetworkCallback() {
                    @Override
                    public void onAvailable(Network network) {
                        WIFI_NETWORKS.add(network);
                    }

                    @Override
                    public void onLost(Network network) {
                        WIFI_NETWORKS.remove(network);
                    }
                });
                wifiTrackerRegistered = true;
            } catch (Exception ignored) {
            }
        }
    }

    public void check(String address, boolean permissionGranted, Callback callback) {
        executor.execute(() -> {
            Result result = checkBlocking(address, permissionGranted);
            mainHandler.post(() -> callback.onResult(result));
        });
    }

    public Result checkBlocking(String address, boolean permissionGranted) {
        long checkedAt = System.currentTimeMillis();
        if (!DeviceStore.isValidAddress(address)) {
            return new Result(Status.INVALID, checkedAt);
        }
        if (!permissionGranted) {
            return new Result(Status.PERMISSION, checkedAt);
        }
        if (!hasWifi(context)) {
            return new Result(Status.NO_NETWORK, checkedAt);
        }

        HttpURLConnection connection = null;
        try {
            connection = openHttpConnection(context, new URL("http://" + address + "/"));
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(4000);
            connection.setReadTimeout(5000);
            connection.setInstanceFollowRedirects(true);
            int code = connection.getResponseCode();
            return new Result(code > 0 ? Status.ONLINE : Status.OFFLINE, checkedAt);
        } catch (Exception exception) {
            return new Result(Status.OFFLINE, checkedAt);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    public static boolean hasWifi(Context context) {
        return findWifiNetwork(context) != null;
    }

    public static boolean isActiveNetworkWifi(Context context) {
        ConnectivityManager manager = (ConnectivityManager) context.getApplicationContext()
                .getSystemService(Context.CONNECTIVITY_SERVICE);
        if (manager == null) {
            return false;
        }
        return isUsableWifi(manager, manager.getActiveNetwork());
    }

    @SuppressWarnings("deprecation")
    public static Network findWifiNetwork(Context context) {
        if (context == null) {
            return null;
        }
        Context appContext = context.getApplicationContext();
        ensureWifiTracker(appContext);
        ConnectivityManager manager = (ConnectivityManager) appContext
                .getSystemService(Context.CONNECTIVITY_SERVICE);
        if (manager == null) {
            return null;
        }
        Network active = manager.getActiveNetwork();
        if (isUsableWifi(manager, active)) {
            return active;
        }
        for (Network network : WIFI_NETWORKS) {
            if (isUsableWifi(manager, network)) {
                return network;
            }
        }
        // First call right after callback registration may run before onAvailable dispatches.
        try {
            for (Network network : manager.getAllNetworks()) {
                if (isUsableWifi(manager, network)) {
                    WIFI_NETWORKS.add(network);
                    return network;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static boolean isUsableWifi(ConnectivityManager manager, Network network) {
        if (manager == null || network == null) {
            return false;
        }
        NetworkCapabilities capabilities = manager.getNetworkCapabilities(network);
        return capabilities != null
                && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED);
    }

    public static HttpURLConnection openHttpConnection(Context context, URL url) throws IOException {
        Network wifi = findWifiNetwork(context);
        if (wifi != null) {
            return (HttpURLConnection) wifi.openConnection(url);
        }
        return (HttpURLConnection) url.openConnection();
    }

    public static Socket createSocket(Context context) throws IOException {
        Network wifi = findWifiNetwork(context);
        if (wifi != null) {
            return wifi.getSocketFactory().createSocket();
        }
        return new Socket();
    }

    public static boolean bindProcessToWifiIfNeeded(Context context) {
        if (context == null || isActiveNetworkWifi(context)) {
            return false;
        }
        Network wifi = findWifiNetwork(context);
        if (wifi == null) {
            return false;
        }
        ConnectivityManager manager = (ConnectivityManager) context.getApplicationContext()
                .getSystemService(Context.CONNECTIVITY_SERVICE);
        return manager != null && manager.bindProcessToNetwork(wifi);
    }

    public static void clearProcessNetworkBinding(Context context) {
        if (context == null) {
            return;
        }
        ConnectivityManager manager = (ConnectivityManager) context.getApplicationContext()
                .getSystemService(Context.CONNECTIVITY_SERVICE);
        if (manager != null) {
            manager.bindProcessToNetwork(null);
        }
    }
}
