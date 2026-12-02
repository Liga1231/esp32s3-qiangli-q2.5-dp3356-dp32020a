package inc.liga.matrixstudio;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.zip.GZIPInputStream;

public class ControlActivity extends Activity {
    public static final String EXTRA_NAME = "inc.liga.matrixstudio.EXTRA_NAME";
    public static final String EXTRA_ADDRESS = "inc.liga.matrixstudio.EXTRA_ADDRESS";

    private static final int LOCAL_NETWORK_REQUEST = 2001;
    private static final int FILE_REQUEST = 2002;
    private static final String LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK";
    private static final String FRAME_HOOK = """
            (function(){
              if (window.__matrixFrameHook) return 'hooked';
              window.__matrixFrameHook = true;
              if (!window.WebSocket) return 'websocket-missing';

              let explicitSend = false;
              let explicitTimer = null;
              function markExplicitSend() {
                explicitSend = true;
                if (explicitTimer) clearTimeout(explicitTimer);
                explicitTimer = setTimeout(function(){ explicitSend = false; }, 2500);
              }
              function installButtonWatcher() {
                if (window.__matrixExplicitWatcher) return;
                window.__matrixExplicitWatcher = true;
                document.addEventListener('click', function(event) {
                  const target = event.target;
                  if (!target || !target.closest) return;
                  if (target.closest('#btnSendDraw, #btnSendImage, #btnSendText, #btnSaveDraw, #btnSaveImage, #btnSaveText')) {
                    markExplicitSend();
                  }
                }, true);
              }
              if (document.readyState === 'loading') {
                document.addEventListener('DOMContentLoaded', installButtonWatcher, { once: true });
              } else {
                installButtonWatcher();
              }

              const send = WebSocket.prototype.send;
              WebSocket.prototype.send = function(data) {
                try {
                  if (explicitSend && data instanceof ArrayBuffer && data.byteLength === 49155) {
                    const bytes = new Uint8Array(data);
                    if (bytes[0] === 5 && bytes[1] === 128 && bytes[2] === 128
                        && window.AndroidMatrixBridge && window.AndroidMatrixBridge.saveFrame) {
                      explicitSend = false;
                      if (explicitTimer) { clearTimeout(explicitTimer); explicitTimer = null; }
                      let binary = '';
                      for (let i = 0; i < bytes.length; i += 8192) {
                        binary += String.fromCharCode.apply(null, bytes.subarray(i, i + 8192));
                      }
                      window.AndroidMatrixBridge.saveFrame(btoa(binary));
                    }
                  }
                } catch (error) {}
                return send.call(this, data);
              };
              return 'hooked';
            })();
            """;

    private static final String CAPTURE_JS = """
            (function(){
              try {
                const mode = document.querySelector('input[name="matrixMode"]:checked');
                const canvasId = mode && mode.value === 'text' ? 'textPreviewCanvas'
                  : mode && mode.value === 'image' ? 'imagePreviewCanvas' : 'drawCanvas';
                const canvas = document.getElementById(canvasId);
                if (!canvas) return 'no-canvas';
                const image = canvas.getContext('2d').getImageData(0, 0, 128, 128);
                const packet = new Uint8Array(49155);
                packet[0] = 5;
                packet[1] = 128;
                packet[2] = 128;
                let offset = 3;
                for (let i = 0; i < image.data.length; i += 4) {
                  packet[offset++] = image.data[i];
                  packet[offset++] = image.data[i + 1];
                  packet[offset++] = image.data[i + 2];
                }
                if (!window.AndroidMatrixBridge || !window.AndroidMatrixBridge.saveFrame) return 'no-bridge';
                let binary = '';
                for (let i = 0; i < packet.length; i += 8192) {
                  binary += String.fromCharCode.apply(null, packet.subarray(i, i + 8192));
                }
                window.AndroidMatrixBridge.saveFrame(btoa(binary));
                return 'saved';
              } catch (error) {
                return 'error';
              }
            })();
            """;

    private WebView webView;
    private TextView statusText;
    private LinearLayout controlPanel;
    private ImageView controlHandle;
    private boolean panelVisible = true;
    private boolean pageHadError;
    private boolean panelSwipeTracking;
    private int topInset;
    private float touchStartY;
    private ValueCallback<Uri[]> fileCallback;
    private String address = "192.168.4.1";
    private MatrixFrameBridge frameBridge;
    private boolean boundProcessWifi;
    private final OnBackInvokedCallback backCallback = () -> {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            finish();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_control);

        webView = findViewById(R.id.matrix_web);
        statusText = findViewById(R.id.control_status);
        controlPanel = findViewById(R.id.control_panel);
        controlHandle = findViewById(R.id.control_handle);

        ConnectionProbe.ensureWifiTracker(this);
        address = normalizeAddress(getIntent().getStringExtra(EXTRA_ADDRESS));
        String name = getIntent().getStringExtra(EXTRA_NAME);
        frameBridge = new MatrixFrameBridge(new LibraryStore(this));
        frameBridge.setListener(() -> setStatus(R.string.library_saved));
        if (name != null && !name.trim().isEmpty()) {
            ((TextView) findViewById(R.id.control_device_name)).setText(name);
        }
        setStatus(R.string.control_loading);

        applyWindowInsets();
        configureWebView();
        controlHandle.post(() -> setPanelVisible(true));
        findViewById(R.id.control_back_button).setOnClickListener(view -> {
            if (webView.canGoBack()) {
                webView.goBack();
            } else {
                finish();
            }
        });
        findViewById(R.id.control_capture_button).setOnClickListener(view -> captureCurrentFrame());
        findViewById(R.id.control_retry_button).setOnClickListener(view -> {
            if (hasLocalNetworkAccess()) {
                bindWifiIfNeeded();
                webView.reload();
            } else {
                requestLocalNetworkAccess();
            }
        });
        controlHandle.setOnClickListener(view -> setPanelVisible(!panelVisible));

        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                backCallback);

        if (hasLocalNetworkAccess()) {
            bindWifiIfNeeded();
            webView.loadUrl("http://" + address + "/");
        } else {
            requestLocalNetworkAccess();
        }
    }

    private void applyWindowInsets() {
        findViewById(R.id.control_root).setOnApplyWindowInsetsListener((view, insets) -> {
            Insets safeArea = insets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            topInset = safeArea.top;
            webView.setPadding(safeArea.left, safeArea.top, safeArea.right, safeArea.bottom);
            controlPanel.setPadding(
                    safeArea.left + dp(18), safeArea.top + dp(13),
                    safeArea.right + dp(18), dp(14));
            controlHandle.post(this::refreshPanelPosition);
            return insets;
        });
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void configureWebView() {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        webView.setBackgroundColor(getColor(R.color.web_background));
        webView.setKeepScreenOn(true);
        webView.addJavascriptInterface(frameBridge, "AndroidMatrixBridge");

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if ("GET".equals(request.getMethod()) && isDeviceRoot(uri)) {
                    WebResourceResponse injected = injectFrameHook(uri);
                    if (injected != null) {
                        return injected;
                    }
                }
                return null;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (isAllowedDeviceUrl(request.getUrl())) {
                    return false;
                }
                setStatus(R.string.control_external);
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                pageHadError = false;
                setStatus(R.string.control_loading);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                view.evaluateJavascript(FRAME_HOOK, result -> {
                    if (!pageHadError) {
                        setStatus("\"hooked\"".equals(result)
                                ? R.string.control_active : R.string.control_hook_missing);
                    }
                });
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request,
                                        WebResourceError error) {
                if (request.isForMainFrame()) {
                    pageHadError = true;
                    setStatus(R.string.control_offline);
                }
            }

            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest request,
                                            WebResourceResponse errorResponse) {
                if (request.isForMainFrame()) {
                    pageHadError = true;
                    setStatus(getString(R.string.control_http_error, errorResponse.getStatusCode()));
                }
            }

            @Override
            public void onReceivedSslError(WebView view, android.webkit.SslErrorHandler handler,
                                           android.net.http.SslError error) {
                handler.cancel();
                pageHadError = true;
                setStatus(R.string.control_offline);
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                if (newProgress < 100 && !pageHadError) {
                    setStatus(getString(R.string.control_progress, newProgress));
                }
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                             FileChooserParams params) {
                if (fileCallback != null) {
                    fileCallback.onReceiveValue(null);
                }
                fileCallback = callback;
                String[] acceptTypes = params.getAcceptTypes();
                String mimeType = acceptTypes != null && acceptTypes.length > 0
                        && !acceptTypes[0].isEmpty() ? acceptTypes[0] : "image/*";
                Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType(mimeType);
                try {
                    startActivityForResult(Intent.createChooser(intent,
                            getString(R.string.file_chooser_title)), FILE_REQUEST);
                } catch (ActivityNotFoundException exception) {
                    fileCallback = null;
                    callback.onReceiveValue(null);
                    return false;
                }
                return true;
            }
        });
    }

    private boolean isDeviceRoot(Uri uri) {
        return uri != null
                && "http".equalsIgnoreCase(uri.getScheme())
                && address.equalsIgnoreCase(uri.getHost())
                && (uri.getPath() == null || uri.getPath().isEmpty() || "/".equals(uri.getPath()));
    }

    private WebResourceResponse injectFrameHook(Uri uri) {
        HttpURLConnection connection = null;
        try {
            connection = ConnectionProbe.openHttpConnection(
                    ControlActivity.this, new URI(uri.toString()).toURL());
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(4000);
            connection.setReadTimeout(8000);
            connection.setInstanceFollowRedirects(true);
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                return null;
            }

            InputStream raw = connection.getInputStream();
            InputStream source = "gzip".equalsIgnoreCase(connection.getContentEncoding())
                    ? new GZIPInputStream(raw) : raw;
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[16 * 1024];
            int read;
            while ((read = source.read(buffer)) != -1) {
                output.write(buffer, 0, read);
            }
            source.close();
            raw.close();

            String html = new String(output.toByteArray(), StandardCharsets.UTF_8);
            String injection = "<script>" + FRAME_HOOK + "</script>";
            String lower = html.toLowerCase(Locale.US);
            int headEnd = lower.indexOf("</head>");
            if (headEnd >= 0) {
                html = html.substring(0, headEnd) + injection + html.substring(headEnd);
            } else {
                html = injection + html;
            }
            return new WebResourceResponse("text/html", "utf-8",
                    new ByteArrayInputStream(html.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            return null;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private void captureCurrentFrame() {
        webView.evaluateJavascript(CAPTURE_JS, result -> {
            if ("\"saved\"".equals(result)) {
                setStatus(R.string.control_capture_saved);
            } else if ("\"no-canvas\"".equals(result)) {
                setStatus(R.string.control_capture_no_canvas);
            } else if ("\"no-bridge\"".equals(result)) {
                setStatus(R.string.control_capture_no_bridge);
            } else {
                setStatus(R.string.control_capture_error);
            }
        });
    }

    private void setPanelVisible(boolean visible) {
        panelVisible = visible;
        controlPanel.animate().translationY(visible ? 0 : -controlPanel.getHeight()).setDuration(220).start();
        controlHandle.animate().translationY(handleTargetTranslation()).setDuration(220).start();
        controlHandle.setImageResource(visible ? R.drawable.ic_chevron_up : R.drawable.ic_chevron_down);
        controlHandle.setContentDescription(getString(visible
                ? R.string.action_hide_panel : R.string.action_show_panel));
    }

    private void refreshHandlePosition() {
        controlHandle.setTranslationY(handleTargetTranslation());
    }

    private void refreshPanelPosition() {
        controlPanel.setTranslationY(panelVisible ? 0 : -controlPanel.getHeight());
        refreshHandlePosition();
    }

    private float handleTargetTranslation() {
        if (panelVisible) {
            return Math.max(0f, controlPanel.getHeight() - dp(9));
        }
        return Math.max(0f, topInset - dp(9));
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            touchStartY = event.getY();
            panelSwipeTracking = event.getY() <= topInset + dp(140);
        } else if (action == MotionEvent.ACTION_UP) {
            if (panelSwipeTracking) {
                float delta = event.getY() - touchStartY;
                if (Math.abs(delta) > dp(35)) {
                    setPanelVisible(delta > 0);
                }
            }
            panelSwipeTracking = false;
        } else if (action == MotionEvent.ACTION_CANCEL) {
            panelSwipeTracking = false;
        }
        return super.dispatchTouchEvent(event);
    }

    private void setStatus(int resource) {
        statusText.setText(resource);
    }

    private void setStatus(String value) {
        statusText.setText(value);
    }

    private boolean isAllowedDeviceUrl(Uri uri) {
        if (uri == null || !"http".equalsIgnoreCase(uri.getScheme())) {
            return false;
        }
        try {
            URI device = new URI("http://" + address + "/");
            return device.getHost().equalsIgnoreCase(uri.getHost())
                    && device.getPort() == (uri.getPort() == -1 ? 80 : uri.getPort());
        } catch (URISyntaxException exception) {
            return false;
        }
    }

    private boolean hasLocalNetworkAccess() {
        return Build.VERSION.SDK_INT < 37
                || checkSelfPermission(LOCAL_NETWORK_PERMISSION) == PackageManager.PERMISSION_GRANTED;
    }

    private void bindWifiIfNeeded() {
        if (ConnectionProbe.bindProcessToWifiIfNeeded(this)) {
            boundProcessWifi = true;
        }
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
        setStatus(R.string.control_permission);
        requestPermissions(new String[]{LOCAL_NETWORK_PERMISSION}, LOCAL_NETWORK_REQUEST);
    }

    private static String normalizeAddress(String raw) {
        String value = raw == null || raw.trim().isEmpty() ? "192.168.4.1" : raw.trim();
        if (value.startsWith("http://")) {
            value = value.substring(7);
        }
        int slash = value.indexOf('/');
        if (slash >= 0) {
            value = value.substring(0, slash);
        }
        return value;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == LOCAL_NETWORK_REQUEST
                && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            bindWifiIfNeeded();
            webView.loadUrl("http://" + address + "/");
        } else {
            setStatus(R.string.control_permission);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != FILE_REQUEST) {
            return;
        }
        Uri[] results = null;
        if (resultCode == RESULT_OK && data != null) {
            if (data.getClipData() != null) {
                int count = data.getClipData().getItemCount();
                results = new Uri[count];
                for (int i = 0; i < count; i++) {
                    results[i] = data.getClipData().getItemAt(i).getUri();
                }
            } else if (data.getData() != null) {
                results = new Uri[]{data.getData()};
            }
        }
        if (fileCallback != null) {
            fileCallback.onReceiveValue(results);
        }
        fileCallback = null;
    }

    @Override
    protected void onPause() {
        webView.onPause();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (hasLocalNetworkAccess()) {
            bindWifiIfNeeded();
        }
        webView.onResume();
    }

    @Override
    protected void onDestroy() {
        getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
        if (boundProcessWifi) {
            ConnectionProbe.clearProcessNetworkBinding(this);
            boundProcessWifi = false;
        }
        if (webView != null) {
            webView.stopLoading();
            webView.setWebChromeClient(null);
            webView.destroy();
        }
        super.onDestroy();
    }
}
