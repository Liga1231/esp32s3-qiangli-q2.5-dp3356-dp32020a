package inc.liga.matrixstudio;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

public class DeviceStore {
    private static final String PREFS = "matrix_studio";
    private static final String DEVICES_KEY = "matrix-studio-devices-v2";
    private static final String ACTIVE_KEY = "matrix-studio-active-v2";
    private static final String LEGACY_ADDRESS_KEY = "device_address";
    private static final String DEFAULT_ADDRESS = "192.168.4.1";
    private static final Pattern IPV4 = Pattern.compile("^\\d{1,3}(\\.\\d{1,3}){3}$");

    private final SharedPreferences preferences;

    public DeviceStore(Context context) {
        preferences = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public List<Device> loadDevices() {
        List<Device> devices = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(preferences.getString(DEVICES_KEY, "[]"));
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.getJSONObject(i);
                String address = item.optString("address");
                if (isValidAddress(address)) {
                    devices.add(new Device(
                            item.optString("clientId"),
                            item.optString("name"),
                            address,
                            item.optLong("lastUsedAt", System.currentTimeMillis())));
                }
            }
        } catch (Exception ignored) {
        }

        if (devices.isEmpty()) {
            String legacy = preferences.getString(LEGACY_ADDRESS_KEY, DEFAULT_ADDRESS);
            devices.add(defaultDevice(isValidAddress(legacy) ? legacy : DEFAULT_ADDRESS));
        }
        sort(devices);
        return devices;
    }

    public boolean saveDevices(List<Device> devices) {
        try {
            JSONArray array = new JSONArray();
            for (Device device : devices) {
                JSONObject item = new JSONObject();
                item.put("clientId", device.clientId);
                item.put("name", device.name);
                item.put("address", device.address);
                item.put("lastUsedAt", device.lastUsedAt);
                array.put(item);
            }
            preferences.edit().putString(DEVICES_KEY, array.toString()).apply();
            return true;
        } catch (Exception exception) {
            return false;
        }
    }

    public String loadActiveClientId(List<Device> devices) {
        String stored = preferences.getString(ACTIVE_KEY, null);
        if (stored != null) {
            for (Device device : devices) {
                if (device.clientId.equals(stored)) {
                    return stored;
                }
            }
        }
        return devices.isEmpty() ? null : devices.get(0).clientId;
    }

    public void saveActiveClientId(String clientId) {
        preferences.edit().putString(ACTIVE_KEY, clientId).apply();
    }

    public static Device defaultDevice(String address) {
        return new Device("default", "Моя матрица", address, System.currentTimeMillis());
    }

    public static String newClientId() {
        return UUID.randomUUID().toString();
    }

    public static boolean isValidAddress(String value) {
        if (value == null || !IPV4.matcher(value).matches()) {
            return false;
        }
        String[] parts = value.split("\\.");
        int[] numbers = new int[4];
        for (int i = 0; i < 4; i++) {
            try {
                numbers[i] = Integer.parseInt(parts[i]);
            } catch (NumberFormatException exception) {
                return false;
            }
            if (numbers[i] > 255) {
                return false;
            }
        }
        if (numbers[3] == 0 || numbers[3] == 255) {
            return false;
        }
        return numbers[0] == 10
                || (numbers[0] == 192 && numbers[1] == 168)
                || (numbers[0] == 172 && numbers[1] >= 16 && numbers[1] <= 31)
                || (numbers[0] == 169 && numbers[1] == 254);
    }

    public static void sort(List<Device> devices) {
        Collections.sort(devices, new Comparator<Device>() {
            @Override
            public int compare(Device left, Device right) {
                return Long.compare(right.lastUsedAt, left.lastUsedAt);
            }
        });
    }
}
