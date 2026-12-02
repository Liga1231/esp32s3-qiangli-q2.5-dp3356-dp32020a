package inc.liga.matrixstudio;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final int HOME = 0;
    private static final int LIBRARY = 1;
    private static final int HELP = 2;
    private static final int GUIDE = 3;
    private static final int LOCAL_NETWORK_REQUEST = 1001;
    private static final int FILE_REQUEST = 1002;
    private static final String LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK";
    private static final int MAX_SEND_QUEUE = 12;

    private enum StatusTone {
        PROGRESS,
        SUCCESS,
        ERROR
    }

    private DeviceStore deviceStore;
    private LibraryStore libraryStore;
    private ConnectionProbe connectionProbe;
    private final List<Device> devices = new ArrayList<>();
    private String activeClientId;
    private ConnectionProbe.Status connectionStatus = ConnectionProbe.Status.IDLE;
    private long connectionCheckedAt;
    private int currentPage = HOME;
    private int probeToken;
    private boolean permissionGranted = true;
    private int horizontalSafeInset;
    private Dialog openDialog;
    private MatrixSender matrixSender;
    private WifiConfigClient wifiConfigClient;
    private boolean sendingToMatrix;
    private LibraryImage pendingSendImage;
    private final ArrayDeque<LibraryImage> sendQueue = new ArrayDeque<>();
    private TextView sendStatus;
    private Handler statusHandler;
    private int statusGeneration;
    private final OnBackInvokedCallback backCallback = this::handleBack;
    private final Runnable hideSendStatus = () -> {
        if (sendStatus == null || sendStatus.getVisibility() != View.VISIBLE) {
            return;
        }
        final int generation = ++statusGeneration;
        sendStatus.animate().alpha(0f).setDuration(160).start();
        statusHandler.postDelayed(() -> {
            if (generation == statusGeneration) {
                sendStatus.setVisibility(View.GONE);
            }
        }, 180);
    };

    private LedWaveView ledDisplay;
    private TextView statusPill;
    private TextView activeDeviceName;
    private TextView activeDeviceAddress;
    private TextView activeDeviceLastUsed;
    private ImageView connectionIcon;
    private TextView connectionTitle;
    private TextView connectionDescription;
    private TextView connectionNext;
    private Button primaryActionButton;
    private LinearLayout secondaryActions;
    private Button permissionButton;
    private LinearLayout deviceList;

    private View libraryEmpty;
    private View libraryContent;
    private TextView libraryCount;
    private TextView libraryError;
    private Button addImageButton;
    private GridLayout libraryGrid;
    private List<LibraryImage> libraryImages = new ArrayList<>();

    private TextView diagnosticDeviceName;
    private TextView diagnosticLastCheck;
    private TextView diagnosticBadge;
    private LinearLayout diagnosticList;
    private Button diagnosticRecheckButton;
    private Button copyReportButton;
    private LinearLayout reportManualBox;
    private EditText reportText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        deviceStore = new DeviceStore(this);
        libraryStore = new LibraryStore(this);
        connectionProbe = new ConnectionProbe(this);
        matrixSender = new MatrixSender(this);
        wifiConfigClient = new WifiConfigClient(this);

        bindViews();
        applyWindowInsets();
        configureNavigation();
        configureHome();
        configureLibrary();
        configureHelp();
        configureGuide();

        devices.addAll(deviceStore.loadDevices());
        activeClientId = deviceStore.loadActiveClientId(devices);
        permissionGranted = hasLocalNetworkAccess();
        refreshDevices();
        refreshLibrary();

        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                backCallback);

        startProbe();
    }

    private void bindViews() {
        ledDisplay = findViewById(R.id.led_display);
        statusPill = findViewById(R.id.home_status_pill);
        activeDeviceName = findViewById(R.id.active_device_name);
        activeDeviceAddress = findViewById(R.id.active_device_address);
        activeDeviceLastUsed = findViewById(R.id.active_device_last_used);
        connectionIcon = findViewById(R.id.connection_icon);
        connectionTitle = findViewById(R.id.connection_title);
        connectionDescription = findViewById(R.id.connection_description);
        connectionNext = findViewById(R.id.connection_next);
        primaryActionButton = findViewById(R.id.primary_action_button);
        secondaryActions = findViewById(R.id.connection_secondary_actions);
        permissionButton = findViewById(R.id.permission_action_button);
        deviceList = findViewById(R.id.device_list);

        libraryEmpty = findViewById(R.id.library_empty);
        libraryContent = findViewById(R.id.library_content);
        libraryCount = findViewById(R.id.library_count);
        libraryError = findViewById(R.id.library_error);
        addImageButton = findViewById(R.id.add_image_button);
        libraryGrid = findViewById(R.id.library_grid);

        diagnosticDeviceName = findViewById(R.id.diagnostic_device_name);
        diagnosticLastCheck = findViewById(R.id.diagnostic_last_check);
        diagnosticBadge = findViewById(R.id.diagnostic_badge);
        diagnosticList = findViewById(R.id.diagnostic_list);
        diagnosticRecheckButton = findViewById(R.id.diagnostic_recheck_button);
        copyReportButton = findViewById(R.id.copy_report_button);
        reportManualBox = findViewById(R.id.report_manual_box);
        reportText = findViewById(R.id.report_text);
        sendStatus = findViewById(R.id.send_status);
        statusHandler = new Handler(Looper.getMainLooper());
    }

    private void applyWindowInsets() {
        findViewById(R.id.root_layout).setOnApplyWindowInsetsListener((view, insets) -> {
            android.graphics.Insets safeArea = insets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            view.setPadding(safeArea.left, safeArea.top, safeArea.right, 0);
            findViewById(R.id.bottom_navigation).setPadding(
                    dp(8), dp(9), dp(8), safeArea.bottom + dp(10));
            int newHorizontalInset = safeArea.left + safeArea.right;
            if (newHorizontalInset != horizontalSafeInset) {
                horizontalSafeInset = newHorizontalInset;
                if (!libraryImages.isEmpty()) {
                    view.post(this::refreshLibrary);
                }
            }
            return insets;
        });
    }

    private void configureNavigation() {
        findViewById(R.id.nav_home).setOnClickListener(view -> showPage(HOME));
        findViewById(R.id.nav_library).setOnClickListener(view -> showPage(LIBRARY));
        findViewById(R.id.nav_help).setOnClickListener(view -> showPage(HELP));
        findViewById(R.id.nav_guide).setOnClickListener(view -> showPage(GUIDE));
    }

    private void configureHome() {
        findViewById(R.id.edit_active_device_button).setOnClickListener(view -> showDeviceDialog(activeDevice(), false));
        findViewById(R.id.edit_address_button).setOnClickListener(view -> showDeviceDialog(activeDevice(), false));
        findViewById(R.id.add_device_button).setOnClickListener(view -> showDeviceDialog(null, true));
        findViewById(R.id.wifi_action_button).setOnClickListener(view -> showWifiDialog());
        findViewById(R.id.retry_action_button).setOnClickListener(view -> startProbe());
        findViewById(R.id.permission_action_button).setOnClickListener(view -> requestLocalNetworkAccess());
        findViewById(R.id.quick_library_button).setOnClickListener(view -> showPage(LIBRARY));
        findViewById(R.id.quick_wifi_button).setOnClickListener(view -> showWifiDialog());
        findViewById(R.id.quick_help_button).setOnClickListener(view -> showPage(HELP));
        findViewById(R.id.guide_link_home).setOnClickListener(view -> showPage(GUIDE));

        primaryActionButton.setOnClickListener(view -> {
            if (connectionStatus == ConnectionProbe.Status.CHECKING) {
                return;
            }
            if (connectionStatus == ConnectionProbe.Status.ONLINE) {
                openControl();
            } else if (connectionStatus == ConnectionProbe.Status.INVALID) {
                showDeviceDialog(activeDevice(), false);
            } else if (connectionStatus == ConnectionProbe.Status.PERMISSION) {
                requestLocalNetworkAccess();
            } else {
                startProbe();
            }
        });
    }

    private void configureLibrary() {
        findViewById(R.id.add_image_button).setOnClickListener(view -> chooseImage());
        findViewById(R.id.library_guide_link).setOnClickListener(view -> showPage(GUIDE));
    }

    private void configureHelp() {
        findViewById(R.id.help_back_button).setOnClickListener(view -> showPage(HOME));
        findViewById(R.id.help_wifi_button).setOnClickListener(view -> showWifiDialog());
        findViewById(R.id.help_guide_link).setOnClickListener(view -> showPage(GUIDE));
        diagnosticRecheckButton.setOnClickListener(view -> startProbe());
        copyReportButton.setOnClickListener(view -> copyReport());
    }

    private void configureGuide() {
        findViewById(R.id.guide_back_button).setOnClickListener(view -> showPage(HOME));
        findViewById(R.id.guide_home_button).setOnClickListener(view -> showPage(HOME));
        findViewById(R.id.guide_help_button).setOnClickListener(view -> showPage(HELP));
        configureFaq(R.id.faq_1_button, R.id.faq_1_body, R.id.faq_1_icon);
        configureFaq(R.id.faq_2_button, R.id.faq_2_body, R.id.faq_2_icon);
        configureFaq(R.id.faq_3_button, R.id.faq_3_body, R.id.faq_3_icon);
        configureFaq(R.id.faq_4_button, R.id.faq_4_body, R.id.faq_4_icon);
    }

    private void configureFaq(int buttonId, int bodyId, int iconId) {
        View body = findViewById(bodyId);
        ImageView icon = findViewById(iconId);
        findViewById(buttonId).setOnClickListener(view -> {
            boolean expanded = body.getVisibility() == View.GONE;
            body.setVisibility(expanded ? View.VISIBLE : View.GONE);
            icon.setImageResource(expanded ? R.drawable.ic_chevron_up : R.drawable.ic_chevron_down);
        });
    }

    private void showPage(int page) {
        currentPage = page;
        findViewById(R.id.page_home).setVisibility(page == HOME ? View.VISIBLE : View.GONE);
        findViewById(R.id.page_library).setVisibility(page == LIBRARY ? View.VISIBLE : View.GONE);
        findViewById(R.id.page_help).setVisibility(page == HELP ? View.VISIBLE : View.GONE);
        findViewById(R.id.page_guide).setVisibility(page == GUIDE ? View.VISIBLE : View.GONE);
        setSelectedNavigation(R.id.nav_home, page == HOME);
        setSelectedNavigation(R.id.nav_library, page == LIBRARY);
        setSelectedNavigation(R.id.nav_help, page == HELP);
        setSelectedNavigation(R.id.nav_guide, page == GUIDE);
        if (page == LIBRARY) {
            refreshLibrary();
        } else if (page == HELP) {
            refreshHelp();
        }
    }

    private void setSelectedNavigation(int id, boolean selected) {
        findViewById(id).setSelected(selected);
    }

    private Device activeDevice() {
        for (Device device : devices) {
            if (device.clientId.equals(activeClientId)) {
                return device;
            }
        }
        if (devices.isEmpty()) {
            devices.add(DeviceStore.defaultDevice("192.168.4.1"));
        }
        activeClientId = devices.get(0).clientId;
        return devices.get(0);
    }

    private void refreshDevices() {
        DeviceStore.sort(devices);
        activeClientId = deviceStore.loadActiveClientId(devices);
        deviceStore.saveDevices(devices);
        deviceStore.saveActiveClientId(activeClientId);

        Device active = activeDevice();
        activeDeviceName.setText(active.name);
        activeDeviceAddress.setText(active.address);
        activeDeviceLastUsed.setText(active.lastUsedAt == 0
                ? "" : getString(R.string.address_last_used, formatDate(active.lastUsedAt)));

        deviceList.removeAllViews();
        for (Device device : devices) {
            View row = getLayoutInflater().inflate(R.layout.item_device, deviceList, false);
            boolean isActive = device.clientId.equals(active.clientId);
            row.setSelected(isActive);
            row.findViewById(R.id.device_status_dot).setBackgroundResource(
                    isActive ? R.drawable.bg_dot_primary : R.drawable.bg_dot_muted);
            ((TextView) row.findViewById(R.id.device_item_name)).setText(device.name);
            ((TextView) row.findViewById(R.id.device_item_address)).setText(device.address);
            row.findViewById(R.id.device_active_label).setVisibility(isActive ? View.VISIBLE : View.GONE);
            row.findViewById(R.id.device_select_area).setOnClickListener(view -> selectDevice(device.clientId));
            row.findViewById(R.id.device_edit_button).setOnClickListener(view -> showDeviceDialog(device, false));
            row.findViewById(R.id.device_delete_button).setOnClickListener(view -> showDeleteDialog(device));
            deviceList.addView(row);
        }
        updateHome();
    }

    private void selectDevice(String clientId) {
        long now = System.currentTimeMillis();
        for (Device device : devices) {
            device.lastUsedAt = device.clientId.equals(clientId) ? now : device.lastUsedAt;
        }
        activeClientId = clientId;
        deviceStore.saveActiveClientId(clientId);
        refreshDevices();
        startProbe();
    }

    private void startProbe() {
        int token = ++probeToken;
        permissionGranted = hasLocalNetworkAccess();
        connectionStatus = ConnectionProbe.Status.CHECKING;
        connectionCheckedAt = 0;
        updateHome();
        if (currentPage == HELP) {
            refreshHelp();
        }
        connectionProbe.check(activeDevice().address, permissionGranted, result -> {
            if (token != probeToken) {
                return;
            }
            connectionStatus = result.status;
            connectionCheckedAt = result.checkedAt;
            updateHome();
            if (currentPage == HELP) {
                refreshHelp();
            }
        });
    }

    private void updateHome() {
        Device active = activeDevice();
        ConnectionCopy copy = ConnectionCopy.forStatus(this, connectionStatus);
        activeDeviceName.setText(active.name);
        activeDeviceAddress.setText(active.address);
        activeDeviceLastUsed.setText(active.lastUsedAt == 0
                ? "" : getString(R.string.address_last_used, formatDate(active.lastUsedAt)));

        ledDisplay.setSearching(connectionStatus == ConnectionProbe.Status.CHECKING);
        connectionTitle.setText(copy.title);
        connectionDescription.setText(copy.description);
        connectionNext.setText(copy.next);

        int toneColorResource = toneColor(copy.tone);
        int toneColorValue = getColor(toneColorResource);
        statusPill.setText(shortStatus(connectionStatus));
        statusPill.setTextColor(toneColorValue);
        statusPill.setCompoundDrawableTintList(getColorStateList(toneColorResource));
        statusPill.setCompoundDrawablesRelativeWithIntrinsicBounds(statusIcon(connectionStatus), 0, 0, 0);
        GradientDrawable pillBackground = (GradientDrawable) statusPill.getBackground().mutate();
        pillBackground.setStroke(dp(1), getColor(toneStroke(copy.tone)));

        connectionIcon.setImageResource(statusIcon(connectionStatus));
        connectionIcon.setColorFilter(toneColorValue);
        connectionIcon.setBackgroundResource(toneTile(copy.tone));

        primaryActionButton.setEnabled(connectionStatus != ConnectionProbe.Status.CHECKING);
        primaryActionButton.setText(primaryLabel(connectionStatus));
        primaryActionButton.setCompoundDrawableTintList(getColorStateList(
                connectionStatus == ConnectionProbe.Status.ONLINE
                        ? R.color.app_on_primary : R.color.app_text));
        primaryActionButton.setCompoundDrawablesRelativeWithIntrinsicBounds(primaryIcon(connectionStatus), 0, 0, 0);

        secondaryActions.setVisibility(connectionStatus == ConnectionProbe.Status.OFFLINE
                || connectionStatus == ConnectionProbe.Status.NO_NETWORK ? View.VISIBLE : View.GONE);
        permissionButton.setVisibility(connectionStatus == ConnectionProbe.Status.PERMISSION
                ? View.VISIBLE : View.GONE);
    }

    private void refreshLibrary() {
        libraryStore.load(images -> {
            libraryImages = images;
            boolean empty = images.isEmpty();
            libraryEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
            libraryContent.setVisibility(empty ? View.GONE : View.VISIBLE);
            libraryCount.setText(String.valueOf(images.size()));
            libraryGrid.removeAllViews();

            int gap = dp(9);
            int availableWidth = libraryGrid.getWidth();
            if (availableWidth <= 0) {
                availableWidth = getResources().getDisplayMetrics().widthPixels
                        - horizontalSafeInset - dp(48);
            }
            int tileSize = Math.max(1, (availableWidth - gap) / 2);
            int index = 0;
            for (LibraryImage image : images) {
                FrameLayout tile = new FrameLayout(this);
                GridLayout.LayoutParams params = new GridLayout.LayoutParams(
                    GridLayout.spec(GridLayout.UNDEFINED),
                    GridLayout.spec(index % 2));
                params.width = tileSize;
                params.height = tileSize;
                int rightMargin = (index % 2 == 0) ? gap : 0;
                params.setMargins(0, 0, rightMargin, gap);
                tile.setLayoutParams(params);
                tile.setBackgroundResource(R.drawable.bg_tile);
                tile.setClipToOutline(true);
                tile.setContentDescription(getString(R.string.library_image_action, image.fileName));

                RoundedImageView preview = new RoundedImageView(this);
                preview.setLayoutParams(new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
                String previewPath = image.thumbnailPath == null || image.thumbnailPath.isEmpty()
                        ? image.filePath : image.thumbnailPath;
                preview.setBitmap(loadBitmap(new File(previewPath), tileSize), dp(14), true);
                preview.setContentDescription(getString(R.string.image_alt, image.fileName));
                tile.addView(preview);

                TextView meta = new TextView(this);
                FrameLayout.LayoutParams metaParams = new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
                metaParams.gravity = android.view.Gravity.BOTTOM;
                meta.setLayoutParams(metaParams);
                meta.setBackground(getDrawable(R.drawable.bg_scrim));
                meta.setPadding(dp(9), dp(20), dp(9), dp(8));
                meta.setText(image.fileName);
                meta.setTextColor(getColor(R.color.app_text));
                meta.setTextSize(11f);
                meta.setMaxLines(1);
                meta.setEllipsize(android.text.TextUtils.TruncateAt.END);
                tile.addView(meta);

                ImageView sendBadge = new ImageView(this);
                FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(dp(30), dp(30));
                badgeParams.gravity = android.view.Gravity.TOP | android.view.Gravity.END;
                badgeParams.setMargins(0, dp(8), dp(8), 0);
                sendBadge.setLayoutParams(badgeParams);
                sendBadge.setBackgroundResource(R.drawable.bg_send_badge);
                sendBadge.setImageResource(R.drawable.ic_send);
                sendBadge.setColorFilter(getColor(R.color.app_text));
                sendBadge.setPadding(dp(7), dp(7), dp(7), dp(7));
                sendBadge.setContentDescription(getString(R.string.action_send_to_matrix));
                tile.addView(sendBadge);

                tile.setOnClickListener(view -> sendImageToMatrix(image, tile));
                tile.setOnLongClickListener(view -> {
                    showImageDialog(image);
                    return true;
                });
                libraryGrid.addView(tile);
                index++;
            }
        });
    }

    private void chooseImage() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, false);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(Intent.createChooser(intent, getString(R.string.file_chooser_title)), FILE_REQUEST);
        } catch (ActivityNotFoundException exception) {
            libraryError.setText(R.string.library_failed);
            libraryError.setVisibility(View.VISIBLE);
        }
    }

    private void showImageDialog(LibraryImage image) {
        Dialog dialog = createDialog(R.layout.dialog_image);
        TextView name = dialog.findViewById(R.id.image_dialog_name);
        View preview = dialog.findViewById(R.id.image_dialog_preview);
        TextView meta = dialog.findViewById(R.id.image_dialog_meta);
        View deleteConfirm = dialog.findViewById(R.id.image_delete_confirm);
        name.setText(image.fileName);
        Bitmap previewBitmap = loadBitmap(new File(image.filePath), dp(540));
        if (preview instanceof RoundedImageView) {
            ((RoundedImageView) preview).setBitmap(previewBitmap, dp(14), false);
        } else if (preview instanceof ImageView) {
            ((ImageView) preview).setImageBitmap(previewBitmap);
        }
        meta.setText(formatSize(image.sizeBytes) + " · на этом телефоне · " + formatDateLong(image.createdAt));
        dialog.findViewById(R.id.image_send_button).setOnClickListener(view -> {
            dialog.dismiss();
            sendImageToMatrix(image, null);
        });
        dialog.findViewById(R.id.image_open_interface_button).setOnClickListener(view -> {
            dialog.dismiss();
            openControl();
        });
        dialog.findViewById(R.id.image_share_button).setOnClickListener(view -> shareImage(image));
        dialog.findViewById(R.id.image_delete_button).setOnClickListener(view -> {
            deleteConfirm.setVisibility(View.VISIBLE);
            view.setVisibility(View.GONE);
        });
        dialog.findViewById(R.id.image_delete_cancel_button).setOnClickListener(view -> {
            deleteConfirm.setVisibility(View.GONE);
            dialog.findViewById(R.id.image_delete_button).setVisibility(View.VISIBLE);
        });
        dialog.findViewById(R.id.image_delete_confirm_button).setOnClickListener(view -> {
            if (libraryStore.delete(image.clientId)) {
                showStatus(R.string.library_removed, StatusTone.SUCCESS, 2600);
                refreshLibrary();
            }
            dialog.dismiss();
        });
        dialog.findViewById(R.id.image_dialog_close).setOnClickListener(view -> dialog.dismiss());
        dialog.show();
    }

    private void sendImageToMatrix(LibraryImage image, View tile) {
        if (image == null) {
            return;
        }
        if (!ConnectionProbe.hasWifi(this)) {
            showStatus(R.string.library_send_no_network, StatusTone.ERROR, 4500);
            startProbe();
            return;
        }
        if (!hasLocalNetworkAccess()) {
            pendingSendImage = image;
            requestLocalNetworkAccess();
            return;
        }
        if (sendingToMatrix) {
            if (sendQueue.size() >= MAX_SEND_QUEUE) {
                showStatus(R.string.library_send_queue_full, StatusTone.ERROR, 2500);
                return;
            }
            sendQueue.addLast(image);
            showStatus(getString(R.string.library_send_queue_status, sendQueue.size()),
                    StatusTone.PROGRESS, 0);
            return;
        }
        beginSend(image, tile);
    }

    private void beginSend(LibraryImage image, View tile) {
        sendingToMatrix = true;
        if (tile != null) {
            tile.setAlpha(0.55f);
        }
        if (sendQueue.isEmpty()) {
            showStatus(R.string.library_sending, StatusTone.PROGRESS, 0);
        } else {
            showStatus(getString(R.string.library_send_queue_status, sendQueue.size()),
                    StatusTone.PROGRESS, 0);
        }
        String address = activeDevice().address;
        matrixSender.send(address, image, (success, error) -> {
            sendingToMatrix = false;
            if (isFinishing() || isDestroyed()) {
                sendQueue.clear();
                return;
            }
            if (tile != null) {
                tile.setAlpha(1f);
            }
            if (success) {
                if (!sendQueue.isEmpty()) {
                    LibraryImage next = sendQueue.removeFirst();
                    beginSend(next, null);
                } else {
                    showStatus(R.string.library_sent, StatusTone.SUCCESS, 2600);
                }
            } else {
                sendQueue.clear();
                android.util.Log.w("MatrixStudio", "send failed: " + error);
                showStatus(R.string.library_send_failed, StatusTone.ERROR, 4500);
                startProbe();
            }
        });
    }

    private void showStatus(int message, StatusTone tone, long durationMs) {
        showStatus(getString(message), tone, durationMs);
    }

    private void showStatus(String message, StatusTone tone, long durationMs) {
        if (sendStatus == null || statusHandler == null) {
            return;
        }
        statusHandler.removeCallbacks(hideSendStatus);
        int icon;
        int tint;
        int background;
        int textColor;
        switch (tone) {
            case SUCCESS:
                icon = R.drawable.ic_check;
                tint = R.color.app_ok;
                background = R.drawable.bg_status_message;
                textColor = R.color.app_text;
                break;
            case ERROR:
                icon = R.drawable.ic_alert_circle;
                tint = R.color.app_destructive;
                background = R.drawable.bg_status_message_error;
                textColor = R.color.app_destructive;
                break;
            case PROGRESS:
            default:
                icon = R.drawable.ic_send;
                tint = R.color.app_primary;
                background = R.drawable.bg_status_message;
                textColor = R.color.app_text;
                break;
        }
        sendStatus.setBackgroundResource(background);
        sendStatus.setTextColor(getColor(textColor));
        sendStatus.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
        sendStatus.setCompoundDrawableTintList(getColorStateList(tint));
        sendStatus.setText(message);
        sendStatus.animate().cancel();
        statusGeneration++;
        sendStatus.setVisibility(View.VISIBLE);
        sendStatus.setAlpha(0f);
        sendStatus.animate().alpha(1f).setDuration(160).start();
        if (tone != StatusTone.PROGRESS) {
            sendStatus.announceForAccessibility(message);
        }
        if (durationMs > 0) {
            statusHandler.postDelayed(hideSendStatus, durationMs);
        }
    }

    private void shareImage(LibraryImage image) {
        try {
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType(image.mimeType);
            intent.putExtra(Intent.EXTRA_STREAM, Uri.parse(image.uriString));
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(intent, image.fileName));
        } catch (Exception exception) {
            Toast.makeText(this, R.string.library_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void refreshHelp() {
        Device active = activeDevice();
        ConnectionCopy copy = ConnectionCopy.forStatus(this, connectionStatus);
        diagnosticDeviceName.setText(active.name);
        if (connectionCheckedAt == 0) {
            diagnosticLastCheck.setText(R.string.help_no_check);
        } else {
            diagnosticLastCheck.setText(getString(R.string.help_last_check, formatTime(connectionCheckedAt)));
        }
        diagnosticBadge.setText(copy.title);
        diagnosticBadge.setTextColor(getColor(toneColor(copy.tone)));
        diagnosticBadge.setBackgroundResource(toneBadge(copy.tone));
        diagnosticRecheckButton.setText(connectionStatus == ConnectionProbe.Status.CHECKING
                ? R.string.action_checking : R.string.action_check);

        boolean addressOk = DeviceStore.isValidAddress(active.address);
        boolean wifiOk = ConnectionProbe.hasWifi(this);
        diagnosticList.removeAllViews();
        addDiagnostic(R.string.help_check_address, active.address,
                addressOk ? ConnectionCopy.Tone.OK : ConnectionCopy.Tone.WARN,
                getString(addressOk ? R.string.help_address_ok : R.string.help_address_bad));
        addDiagnostic(R.string.help_check_network,
                wifiOk ? getString(R.string.help_network_ok) : getString(R.string.help_network_off),
                wifiOk ? ConnectionCopy.Tone.OK : ConnectionCopy.Tone.WARN,
                getString(wifiOk ? R.string.help_network_ok_hint : R.string.help_network_off_hint));
        addDiagnostic(R.string.help_check_environment,
                getString(R.string.help_environment_value, appVersion()),
                ConnectionCopy.Tone.OK, getString(R.string.help_environment_hint));
        addDiagnostic(R.string.help_check_response, responseValue(),
                connectionStatus == ConnectionProbe.Status.ONLINE
                        ? ConnectionCopy.Tone.OK
                        : connectionStatus == ConnectionProbe.Status.CHECKING
                        ? ConnectionCopy.Tone.PROGRESS
                        : ConnectionCopy.Tone.WARN,
                copy.description);
    }

    private void addDiagnostic(int label, String value, ConnectionCopy.Tone tone, CharSequence hint) {
        View row = getLayoutInflater().inflate(R.layout.item_diagnostic, diagnosticList, false);
        ((TextView) row.findViewById(R.id.diagnostic_label)).setText(label);
        ((TextView) row.findViewById(R.id.diagnostic_value)).setText(value);
        ((TextView) row.findViewById(R.id.diagnostic_hint)).setText(hint);
        ImageView mark = row.findViewById(R.id.diagnostic_mark);
        mark.setImageResource(tone == ConnectionCopy.Tone.OK ? R.drawable.ic_check
                : tone == ConnectionCopy.Tone.PROGRESS ? R.drawable.ic_loader
                : tone == ConnectionCopy.Tone.WARN ? R.drawable.ic_alert_circle : R.drawable.ic_slash_circle);
        mark.setColorFilter(getColor(toneColor(tone)));
        mark.setBackgroundResource(toneTile(tone));
        diagnosticList.addView(row);
    }

    private String responseValue() {
        switch (connectionStatus) {
            case CHECKING:
                return getString(R.string.help_response_checking);
            case ONLINE:
                return getString(R.string.help_response_online);
            case INVALID:
            case IDLE:
                return getString(R.string.help_response_invalid);
            default:
                return getString(R.string.help_response_offline);
        }
    }

    private void copyReport() {
        Device active = activeDevice();
        ConnectionCopy copy = ConnectionCopy.forStatus(this, connectionStatus);
        String report = buildReport(active, copy);
        reportText.setText(report);
        reportManualBox.setVisibility(View.VISIBLE);
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("Matrix Studio", report));
            copyReportButton.setText(R.string.action_report_copied);
            copyReportButton.postDelayed(() -> copyReportButton.setText(R.string.action_copy_report), 2500);
        }
    }

    private String buildReport(Device device, ConnectionCopy copy) {
        List<String> lines = new ArrayList<>();
        lines.add(getString(R.string.help_report_title));
        lines.add(getString(R.string.help_report_date, formatDateTime(System.currentTimeMillis())));
        lines.add(getString(R.string.help_report_matrix, device.name));
        lines.add(getString(R.string.help_report_address, device.address));
        lines.add(getString(R.string.help_report_environment, appVersion()));
        lines.add(getString(R.string.help_report_check, copy.title));
        lines.add(getString(R.string.help_report_reason, copy.description));
        lines.add(getString(R.string.help_report_next, copy.next));
        lines.add(getString(R.string.help_report_network,
                ConnectionProbe.hasWifi(this) ? "доступна" : "нет"));
        lines.add(getString(R.string.help_report_response, connectionStatus.name().toLowerCase(Locale.US)));
        lines.add(getString(R.string.help_report_checked, connectionCheckedAt == 0
                ? getString(R.string.help_report_not_checked)
                : formatDateTime(connectionCheckedAt)));
        return String.join("\n", lines);
    }

    private void showDeviceDialog(Device device, boolean addMode) {
        Dialog dialog = createDialog(R.layout.dialog_device);
        TextView title = dialog.findViewById(R.id.dialog_title);
        TextView description = dialog.findViewById(R.id.dialog_description);
        EditText nameInput = dialog.findViewById(R.id.device_name_input);
        EditText addressInput = dialog.findViewById(R.id.device_address_input);
        CheckBox makeActive = dialog.findViewById(R.id.device_make_active);
        TextView error = dialog.findViewById(R.id.device_dialog_error);
        Button save = dialog.findViewById(R.id.device_save_button);

        title.setText(addMode ? R.string.dialog_device_add_title : R.string.dialog_device_edit_title);
        description.setText(addMode
                ? R.string.dialog_device_add_description : R.string.dialog_device_edit_description);
        nameInput.setText(device == null ? "" : device.name);
        addressInput.setText(device == null ? "192.168.4.1" : device.address);
        makeActive.setVisibility(addMode ? View.VISIBLE : View.GONE);
        save.setText(addMode ? R.string.action_add_device : R.string.action_save);

        dialog.findViewById(R.id.dialog_close_button).setOnClickListener(view -> dialog.dismiss());
        save.setOnClickListener(view -> {
            String name = nameInput.getText().toString().trim();
            String address = normalizeAddress(addressInput.getText().toString());
            if (name.isEmpty()) {
                error.setText(R.string.error_device_name);
                error.setVisibility(View.VISIBLE);
                return;
            }
            if (name.length() > 60) {
                error.setText(R.string.error_device_name_long);
                error.setVisibility(View.VISIBLE);
                return;
            }
            if (!DeviceStore.isValidAddress(address)) {
                error.setText(R.string.error_device_address);
                error.setVisibility(View.VISIBLE);
                return;
            }
            boolean stored;
            if (addMode) {
                Device added = new Device(DeviceStore.newClientId(), name, address, System.currentTimeMillis());
                devices.add(added);
                if (makeActive.isChecked()) {
                    activeClientId = added.clientId;
                }
                stored = true;
            } else if (device != null) {
                device.name = name;
                device.address = address;
                device.lastUsedAt = System.currentTimeMillis();
                stored = true;
            } else {
                stored = false;
            }
            if (!stored || !deviceStore.saveDevices(devices)) {
                error.setText(R.string.error_storage);
                error.setVisibility(View.VISIBLE);
                return;
            }
            refreshDevices();
            Toast.makeText(this, addMode ? R.string.toast_device_added : R.string.toast_device_updated,
                    Toast.LENGTH_SHORT).show();
            dialog.dismiss();
            startProbe();
        });
        dialog.show();
    }

    private void showDeleteDialog(Device device) {
        Dialog dialog = createDialog(R.layout.dialog_delete);
        ((TextView) dialog.findViewById(R.id.delete_dialog_description))
                .setText(getString(R.string.dialog_delete_description, device.name));
        dialog.findViewById(R.id.delete_dialog_close).setOnClickListener(view -> dialog.dismiss());
        dialog.findViewById(R.id.delete_cancel_button).setOnClickListener(view -> dialog.dismiss());
        dialog.findViewById(R.id.delete_confirm_button).setOnClickListener(view -> {
            devices.remove(device);
            if (devices.isEmpty()) {
                devices.add(DeviceStore.defaultDevice("192.168.4.1"));
            }
            if (device.clientId.equals(activeClientId)) {
                activeClientId = devices.get(0).clientId;
            }
            deviceStore.saveActiveClientId(activeClientId);
            refreshDevices();
            Toast.makeText(this, R.string.toast_device_removed, Toast.LENGTH_SHORT).show();
            dialog.dismiss();
            startProbe();
        });
        dialog.show();
    }

    private void showWifiDialog() {
        Dialog dialog = createTallDialog(R.layout.dialog_wifi);
        ((TextView) dialog.findViewById(R.id.wifi_network_note)).setText(
                getString(R.string.wifi_network_note,
                        getString(R.string.wifi_ssid), getString(R.string.wifi_password)));
        dialog.findViewById(R.id.wifi_dialog_close).setOnClickListener(view -> dialog.dismiss());
        dialog.findViewById(R.id.configure_wifi_button).setOnClickListener(view -> {
            dialog.dismiss();
            showWifiConfigDialog();
        });
        dialog.findViewById(R.id.open_wifi_settings_button).setOnClickListener(view -> openWifiSettings());
        dialog.findViewById(R.id.wifi_checked_button).setOnClickListener(view -> {
            dialog.dismiss();
            startProbe();
        });
        dialog.show();
    }

    private void showWifiConfigDialog() {
        Dialog dialog = createTallDialog(R.layout.dialog_wifi_config);
        EditText ssidInput = dialog.findViewById(R.id.wifi_config_ssid);
        EditText passwordInput = dialog.findViewById(R.id.wifi_config_password);
        Button connectButton = dialog.findViewById(R.id.wifi_config_connect_button);
        Button addLanButton = dialog.findViewById(R.id.wifi_config_add_lan_button);
        String address = activeDevice().address;

        ssidInput.setText(lastWifiSsid());
        addLanButton.setVisibility(View.GONE);
        dialog.findViewById(R.id.wifi_config_close).setOnClickListener(view -> dialog.dismiss());
        dialog.findViewById(R.id.wifi_config_open_settings).setOnClickListener(view -> openWifiSettings());

        connectButton.setOnClickListener(view -> {
            String ssid = ssidInput.getText().toString();
            String password = passwordInput.getText().toString();
            if (ssid.trim().isEmpty()) {
                setWifiStatus(dialog, R.string.wifi_config_error_ssid, R.color.app_destructive);
                return;
            }
            if (ssid.length() > 32) {
                setWifiStatus(dialog, R.string.wifi_config_error_ssid_long, R.color.app_destructive);
                return;
            }
            if (!password.isEmpty() && (password.length() < 8 || password.length() > 63)) {
                setWifiStatus(dialog, R.string.wifi_config_error_password, R.color.app_destructive);
                return;
            }
            if (!hasLocalNetworkAccess()) {
                requestLocalNetworkAccess();
                setWifiStatus(dialog, R.string.library_send_no_permission, R.color.app_destructive);
                return;
            }
            connectButton.setEnabled(false);
            connectButton.setText(R.string.wifi_config_connecting);
            addLanButton.setVisibility(View.GONE);
            setWifiStatus(dialog, R.string.wifi_config_connecting, R.color.app_text_muted);
            wifiConfigClient.configure(address, ssid, password, (ok, error) -> {
                if (!dialog.isShowing()) {
                    return;
                }
                if (!ok) {
                    connectButton.setEnabled(true);
                    connectButton.setText(R.string.wifi_config_connect);
                    setWifiStatus(dialog, wifiErrorText(error), R.color.app_destructive);
                    return;
                }
                saveLastWifiSsid(ssid);
                connectButton.setText(R.string.wifi_config_waiting);
                setWifiStatus(dialog, R.string.wifi_config_waiting, R.color.app_text_muted);
                pollWifiStatus(dialog, address, ssid, 18);
            });
        });

        dialog.show();
        setWifiStatus(dialog, R.string.wifi_config_checking, R.color.app_text_muted);
        wifiConfigClient.status(address, (ok, error, wifi) -> {
            if (!dialog.isShowing() || !connectButton.isEnabled()) {
                return;
            }
            if (!ok || wifi == null) {
                setWifiStatus(dialog, R.string.wifi_config_unreachable, R.color.app_destructive);
                return;
            }
            if (ssidInput.getText().length() == 0 && wifi.configured && !wifi.ssid.isEmpty()) {
                ssidInput.setText(wifi.ssid);
            }
            if (wifi.connected) {
                setWifiStatus(dialog,
                        getString(R.string.wifi_config_current, wifi.ssid, wifi.ip),
                        R.color.app_ok);
                showLanAddressButton(dialog, wifi.ip, wifi.ssid);
            } else if (wifi.failed) {
                setWifiStatus(dialog, R.string.wifi_config_failed, R.color.app_destructive);
            } else if (wifi.connecting) {
                setWifiStatus(dialog, R.string.wifi_config_waiting, R.color.app_text_muted);
            } else if (wifi.configured) {
                setWifiStatus(dialog, R.string.wifi_config_disconnected, R.color.app_warn);
            } else {
                setWifiStatus(dialog, R.string.wifi_config_not_configured, R.color.app_text_muted);
            }
        });
    }

    private void pollWifiStatus(Dialog dialog, String address, String ssid, int attempts) {
        if (!dialog.isShowing()) {
            return;
        }
        if (attempts <= 0) {
            Button connect = dialog.findViewById(R.id.wifi_config_connect_button);
            connect.setEnabled(true);
            connect.setText(R.string.wifi_config_connect);
            setWifiStatus(dialog, R.string.wifi_config_timeout, R.color.app_destructive);
            return;
        }
        wifiConfigClient.status(address, (ok, error, wifi) -> {
            if (!dialog.isShowing()) {
                return;
            }
            Button connect = dialog.findViewById(R.id.wifi_config_connect_button);
            if (ok && wifi != null && wifi.connected) {
                saveLastWifiSsid(ssid);
                connect.setEnabled(true);
                connect.setText(R.string.wifi_config_connect);
                setWifiStatus(dialog,
                        getString(R.string.wifi_config_connected, wifi.ssid, wifi.ip),
                        R.color.app_ok);
                showLanAddressButton(dialog, wifi.ip, wifi.ssid);
                return;
            }
            if (ok && wifi != null && wifi.failed) {
                connect.setEnabled(true);
                connect.setText(R.string.wifi_config_connect);
                setWifiStatus(dialog, R.string.wifi_config_failed, R.color.app_destructive);
                return;
            }
            setWifiStatus(dialog, R.string.wifi_config_waiting, R.color.app_text_muted);
            statusHandler.postDelayed(
                    () -> pollWifiStatus(dialog, address, ssid, attempts - 1), 1000);
        });
    }

    private void showLanAddressButton(Dialog dialog, String ip, String ssid) {
        Button addLan = dialog.findViewById(R.id.wifi_config_add_lan_button);
        addLan.setVisibility(View.VISIBLE);
        addLan.setText(getString(R.string.wifi_config_add_lan, ip));
        addLan.setOnClickListener(view -> addLanDevice(dialog, ip, ssid));
    }

    private void addLanDevice(Dialog dialog, String ip, String ssid) {
        if (!DeviceStore.isValidAddress(ip)) {
            setWifiStatus(dialog, R.string.wifi_config_unreachable, R.color.app_destructive);
            return;
        }
        Device target = null;
        for (Device device : devices) {
            if (device.address.equals(ip)) {
                target = device;
                break;
            }
        }
        if (target == null) {
            String name = activeDevice().name + " · Wi-Fi";
            if (name.length() > 60) {
                name = name.substring(0, 60);
            }
            target = new Device(DeviceStore.newClientId(), name, ip, System.currentTimeMillis());
            devices.add(target);
        }
        activeClientId = target.clientId;
        if (!deviceStore.saveDevices(devices)) {
            setWifiStatus(dialog, R.string.error_storage, R.color.app_destructive);
            return;
        }
        deviceStore.saveActiveClientId(activeClientId);
        connectionStatus = ConnectionProbe.Status.IDLE;
        connectionCheckedAt = 0;
        refreshDevices();
        dialog.dismiss();
        showStatus(getString(R.string.wifi_config_lan_added, ip, ssid), StatusTone.SUCCESS, 4500);
    }

    private void setWifiStatus(Dialog dialog, int textRes, int colorRes) {
        setWifiStatus(dialog, getString(textRes), colorRes);
    }

    private void setWifiStatus(Dialog dialog, String text, int colorRes) {
        TextView status = dialog.findViewById(R.id.wifi_config_status);
        if (status == null) {
            return;
        }
        status.setText(text);
        status.setTextColor(getColor(colorRes));
        status.setVisibility(View.VISIBLE);
    }

    private String wifiErrorText(String error) {
        if ("ssid_required".equals(error)) {
            return getString(R.string.wifi_config_error_ssid);
        }
        if ("ssid_too_long".equals(error)) {
            return getString(R.string.wifi_config_error_ssid_long);
        }
        if ("password_length".equals(error)) {
            return getString(R.string.wifi_config_error_password);
        }
        if ("sta_unavailable".equals(error)) {
            return getString(R.string.wifi_config_error_sta);
        }
        return getString(R.string.wifi_config_unreachable);
    }

    private String lastWifiSsid() {
        return getSharedPreferences("matrix_studio", MODE_PRIVATE)
                .getString("last_wifi_ssid", "");
    }

    private void saveLastWifiSsid(String ssid) {
        getSharedPreferences("matrix_studio", MODE_PRIVATE)
                .edit().putString("last_wifi_ssid", ssid).apply();
    }

    private Dialog createTallDialog(int layout) {
        Dialog dialog = createDialog(layout);
        Window window = dialog.getWindow();
        if (window != null) {
            int margin = dp(16);
            int width = Math.min(getResources().getDisplayMetrics().widthPixels - margin * 2, dp(390));
            int height = Math.min(
                    Math.round(getResources().getDisplayMetrics().heightPixels * 0.86f), dp(720));
            window.setLayout(width, height);
        }
        return dialog;
    }

    private Dialog createDialog(int layout) {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(layout);
        dialog.setOnDismissListener(view -> openDialog = null);
        openDialog = dialog;
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int margin = dp(16);
            int width = Math.min(getResources().getDisplayMetrics().widthPixels - margin * 2, dp(390));
            window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        return dialog;
    }

    private void openControl() {
        if (sendingToMatrix) {
            showStatus(R.string.library_send_busy, StatusTone.PROGRESS, 2500);
            return;
        }
        Device device = activeDevice();
        Intent intent = new Intent(this, ControlActivity.class);
        intent.putExtra(ControlActivity.EXTRA_NAME, device.name);
        intent.putExtra(ControlActivity.EXTRA_ADDRESS, device.address);
        startActivity(intent);
    }

    private void openWifiSettings() {
        try {
            startActivity(new Intent(Settings.Panel.ACTION_WIFI));
        } catch (ActivityNotFoundException exception) {
            startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS));
        }
    }

    private boolean hasLocalNetworkAccess() {
        return Build.VERSION.SDK_INT < 37
                || checkSelfPermission(LOCAL_NETWORK_PERMISSION) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestLocalNetworkAccess() {
        if (Build.VERSION.SDK_INT < 37) {
            return;
        }
        boolean askedBefore = getSharedPreferences("matrix_studio", MODE_PRIVATE)
                .getBoolean("asked_local_network", false);
        if (askedBefore && !shouldShowRequestPermissionRationale(LOCAL_NETWORK_PERMISSION)) {
            Intent settings = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", getPackageName(), null));
            try {
                startActivity(settings);
                return;
            } catch (ActivityNotFoundException ignored) {
            }
        }
        getSharedPreferences("matrix_studio", MODE_PRIVATE)
                .edit().putBoolean("asked_local_network", true).apply();
        permissionGranted = false;
        updateHome();
        requestPermissions(new String[]{LOCAL_NETWORK_PERMISSION}, LOCAL_NETWORK_REQUEST);
    }

    private static String normalizeAddress(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.startsWith("http://")) {
            value = value.substring(7);
        }
        if (value.startsWith("https://")) {
            value = value.substring(8);
        }
        int slash = value.indexOf('/');
        if (slash >= 0) {
            value = value.substring(0, slash);
        }
        int colon = value.indexOf(':');
        if (colon >= 0) {
            value = value.substring(0, colon);
        }
        return value;
    }

    private String shortStatus(ConnectionProbe.Status status) {
        switch (status) {
            case CHECKING:
                return getString(R.string.status_checking);
            case ONLINE:
                return getString(R.string.status_online);
            case OFFLINE:
                return getString(R.string.status_offline);
            case NO_NETWORK:
                return getString(R.string.status_nonetwork);
            case INVALID:
                return getString(R.string.status_invalid);
            case PERMISSION:
                return getString(R.string.status_permission);
            default:
                return getString(R.string.status_idle);
        }
    }

    private String primaryLabel(ConnectionProbe.Status status) {
        switch (status) {
            case CHECKING:
                return getString(R.string.action_checking);
            case ONLINE:
                return getString(R.string.action_open);
            case INVALID:
                return getString(R.string.action_fix_address);
            case PERMISSION:
                return getString(R.string.action_permission);
            default:
                return getString(R.string.action_check);
        }
    }

    private int statusIcon(ConnectionProbe.Status status) {
        switch (status) {
            case CHECKING:
                return R.drawable.ic_loader;
            case ONLINE:
                return R.drawable.ic_wifi;
            case OFFLINE:
            case NO_NETWORK:
                return R.drawable.ic_wifi_off;
            case INVALID:
                return R.drawable.ic_alert_circle;
            case PERMISSION:
                return R.drawable.ic_shield;
            default:
                return R.drawable.ic_help_circle;
        }
    }

    private int primaryIcon(ConnectionProbe.Status status) {
        switch (status) {
            case CHECKING:
                return R.drawable.ic_loader;
            case ONLINE:
                return R.drawable.ic_maximize;
            case INVALID:
                return R.drawable.ic_edit;
            case PERMISSION:
                return R.drawable.ic_shield;
            default:
                return R.drawable.ic_refresh;
        }
    }

    private int toneColor(ConnectionCopy.Tone tone) {
        switch (tone) {
            case OK:
                return R.color.app_ok;
            case PROGRESS:
                return R.color.app_primary;
            case WARN:
                return R.color.app_warn;
            default:
                return R.color.app_text_muted;
        }
    }

    private int toneStroke(ConnectionCopy.Tone tone) {
        switch (tone) {
            case OK:
                return R.color.app_ok_35;
            case PROGRESS:
                return R.color.app_primary_45;
            case WARN:
                return R.color.app_warn_30;
            default:
                return R.color.app_stroke;
        }
    }

    private int toneTile(ConnectionCopy.Tone tone) {
        switch (tone) {
            case OK:
                return R.drawable.bg_icon_tile_ok;
            case PROGRESS:
                return R.drawable.bg_icon_tile_primary;
            case WARN:
                return R.drawable.bg_icon_tile_warn;
            default:
                return R.drawable.bg_icon_tile_muted;
        }
    }

    private int toneBadge(ConnectionCopy.Tone tone) {
        switch (tone) {
            case OK:
                return R.drawable.bg_badge_ok;
            case PROGRESS:
                return R.drawable.bg_badge_progress;
            case WARN:
                return R.drawable.bg_badge_warn;
            default:
                return R.drawable.bg_badge_muted;
        }
    }

    private Bitmap loadBitmap(File file, int maximum) {
        if (file == null || !file.isFile()) {
            return null;
        }
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = bounds.outWidth > maximum
                    ? Math.max(1, bounds.outWidth / maximum) : 1;
            return BitmapFactory.decodeFile(file.getAbsolutePath(), options);
        } catch (Exception exception) {
            return null;
        }
    }

    private String formatSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " Б";
        }
        if (bytes < 1024 * 1024) {
            return Math.max(1, Math.round(bytes / 1024f)) + " КБ";
        }
        return String.format(Locale.US, "%.1f МБ", bytes / (1024f * 1024f));
    }

    private String formatDate(long timestamp) {
        return new SimpleDateFormat("d MMM", new Locale("ru", "RU")).format(new Date(timestamp));
    }

    private String formatDateLong(long timestamp) {
        return new SimpleDateFormat("d MMMM yyyy", new Locale("ru", "RU")).format(new Date(timestamp));
    }

    private String formatTime(long timestamp) {
        return new SimpleDateFormat("HH:mm", Locale.US).format(new Date(timestamp));
    }

    private String formatDateTime(long timestamp) {
        return new SimpleDateFormat("d MMMM yyyy, HH:mm", new Locale("ru", "RU")).format(new Date(timestamp));
    }

    private String appVersion() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            return info.versionName == null ? "?" : info.versionName;
        } catch (PackageManager.NameNotFoundException exception) {
            return "?";
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void handleBack() {
        if (openDialog != null) {
            openDialog.dismiss();
            return;
        }
        if (currentPage != HOME) {
            showPage(HOME);
            return;
        }
        finish();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != LOCAL_NETWORK_REQUEST) {
            return;
        }
        permissionGranted = grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (permissionGranted) {
            startProbe();
            LibraryImage image = pendingSendImage;
            pendingSendImage = null;
            if (image != null) {
                beginSend(image, null);
            }
        } else {
            pendingSendImage = null;
            updateHome();
            showStatus(R.string.library_send_no_permission, StatusTone.ERROR, 4500);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != FILE_REQUEST || resultCode != RESULT_OK || data == null) {
            return;
        }
        Uri uri = data.getData();
        if (uri == null && data.getClipData() != null && data.getClipData().getItemCount() > 0) {
            uri = data.getClipData().getItemAt(0).getUri();
        }
        if (uri == null) {
            return;
        }
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) {
        }
        libraryError.setVisibility(View.GONE);
        addImageButton.setEnabled(false);
        addImageButton.setText(R.string.action_saving_image);
        libraryStore.add(uri, new LibraryStore.AddCallback() {
            @Override
            public void onSuccess(LibraryImage image) {
                addImageButton.setEnabled(true);
                addImageButton.setText(R.string.action_add_image);
                showStatus(R.string.library_saved, StatusTone.SUCCESS, 2600);
                refreshLibrary();
            }

            @Override
            public void onError(String message) {
                addImageButton.setEnabled(true);
                addImageButton.setText(R.string.action_add_image);
                libraryError.setText(message);
                libraryError.setVisibility(View.VISIBLE);
            }
        });
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (currentPage == LIBRARY) {
            libraryGrid.post(this::refreshLibrary);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean wasGranted = permissionGranted;
        permissionGranted = hasLocalNetworkAccess();
        refreshLibrary();
        if (connectionStatus == ConnectionProbe.Status.PERMISSION && permissionGranted) {
            startProbe();
        } else if (!wasGranted && permissionGranted) {
            updateHome();
        }
    }

    @Override
    protected void onDestroy() {
        getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
        sendQueue.clear();
        statusGeneration++;
        if (statusHandler != null) {
            statusHandler.removeCallbacksAndMessages(null);
        }
        super.onDestroy();
    }
}
