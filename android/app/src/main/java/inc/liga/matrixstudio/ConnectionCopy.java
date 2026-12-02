package inc.liga.matrixstudio;

import android.content.Context;

public class ConnectionCopy {
    public final String title;
    public final String description;
    public final String next;
    public final Tone tone;

    public enum Tone {
        MUTED,
        PROGRESS,
        OK,
        WARN
    }

    private ConnectionCopy(String title, String description, String next, Tone tone) {
        this.title = title == null ? "" : title;
        this.description = description == null ? "" : description;
        this.next = next == null ? "" : next;
        this.tone = tone;
    }

    public static ConnectionCopy forStatus(Context context, ConnectionProbe.Status status) {
        int title;
        int description;
        int next;
        Tone tone;
        switch (status) {
            case CHECKING:
                title = R.string.copy_checking_title;
                description = R.string.copy_checking_description;
                next = R.string.copy_checking_next;
                tone = Tone.PROGRESS;
                break;
            case ONLINE:
                title = R.string.copy_online_title;
                description = R.string.copy_online_description;
                next = R.string.copy_online_next;
                tone = Tone.OK;
                break;
            case OFFLINE:
                title = R.string.copy_offline_title;
                description = R.string.copy_offline_description;
                next = R.string.copy_offline_next;
                tone = Tone.WARN;
                break;
            case NO_NETWORK:
                title = R.string.copy_nonetwork_title;
                description = R.string.copy_nonetwork_description;
                next = R.string.copy_nonetwork_next;
                tone = Tone.WARN;
                break;
            case INVALID:
                title = R.string.copy_invalid_title;
                description = R.string.copy_invalid_description;
                next = R.string.copy_invalid_next;
                tone = Tone.WARN;
                break;
            case PERMISSION:
                title = R.string.copy_permission_title;
                description = R.string.copy_permission_description;
                next = R.string.copy_permission_next;
                tone = Tone.WARN;
                break;
            default:
                title = R.string.copy_idle_title;
                description = R.string.copy_idle_description;
                next = R.string.copy_idle_next;
                tone = Tone.MUTED;
        }
        return new ConnectionCopy(
                context.getString(title),
                context.getString(description),
                context.getString(next),
                tone);
    }
}
