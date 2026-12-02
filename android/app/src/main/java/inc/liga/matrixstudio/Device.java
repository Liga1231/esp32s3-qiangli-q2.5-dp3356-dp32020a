package inc.liga.matrixstudio;

public class Device {
    public String clientId;
    public String name;
    public String address;
    public long lastUsedAt;

    public Device(String clientId, String name, String address, long lastUsedAt) {
        this.clientId = clientId;
        this.name = name;
        this.address = address;
        this.lastUsedAt = lastUsedAt;
    }
}
