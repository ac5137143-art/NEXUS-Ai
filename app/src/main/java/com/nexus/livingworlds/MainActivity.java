package com.nexus.livingworlds;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity implements Bridge.Host {
    private static final int REQ_EXPORT = 1, REQ_IMPORT = 2;
    private static final int MAX_IMPORT_BYTES = 20 * 1024 * 1024;

    private WebView web;
    private Bridge bridge;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        NexusDb db = new NexusDb(this);
        bridge = new Bridge(this, db, this, new SecretStore.Keystore(db));
        web = new WebView(this);
        web.setBackgroundColor(0xFF090D18);

        // targetSdk 35 принудительно включает edge-to-edge: сами отодвигаем WebView от системных панелей и клавиатуры.
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF090D18);
        root.addView(web, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
                v.setPadding(i.left, i.top, i.right, i.bottom);
            } else {
                v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        setContentView(root);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setAllowFileAccess(false);      // не влияет на file:///android_asset
        s.setAllowContentAccess(false);
        s.setDomStorageEnabled(false);    // источник данных — только SQLite
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return true; // никаких переходов за пределы встроенной страницы
            }
        });
        web.addJavascriptInterface(bridge, "NexusNative");
        web.loadUrl("file:///android_asset/index.html");
    }

    @Override
    public void openUrl(String url) {
        runOnUiThread(() -> { try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception ignored) { } });
    }

    @Override
    public void emit(String json) {
        runOnUiThread(() -> { if (web != null) web.evaluateJavascript("window.onNativeEvent && window.onNativeEvent(" + json + ")", null); });
    }

    @Override
    public void startExport() {
        runOnUiThread(() -> {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/json");
            i.putExtra(Intent.EXTRA_TITLE, "nexus-backup-" + new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date()) + ".json");
            startActivityForResult(i, REQ_EXPORT);
        });
    }

    @Override
    public void startImport() {
        runOnUiThread(() -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, REQ_IMPORT);
        });
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        if (req != REQ_EXPORT && req != REQ_IMPORT) return;
        final Uri uri = data.getData();
        new Thread(() -> {
            boolean ok = true;
            String msg;
            try {
                if (req == REQ_EXPORT) {
                    String json = bridge.exportJson();
                    try (OutputStream os = getContentResolver().openOutputStream(uri, "wt")) {
                        if (os == null) throw new IllegalStateException("Не удалось открыть файл для записи");
                        os.write(json.getBytes(StandardCharsets.UTF_8));
                    }
                    msg = "Экспорт сохранён";
                } else {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    try (InputStream is = getContentResolver().openInputStream(uri)) {
                        if (is == null) throw new IllegalStateException("Не удалось открыть файл");
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = is.read(buf)) > 0) {
                            bos.write(buf, 0, n);
                            if (bos.size() > MAX_IMPORT_BYTES) throw new IllegalStateException("Файл слишком большой");
                        }
                    }
                    JSONObject r = bridge.importJson(new String(bos.toByteArray(), StandardCharsets.UTF_8));
                    msg = "Импортировано: миров " + r.optInt("worlds") + ", персонажей " + r.optInt("characters")
                            + (r.optInt("skipped") > 0 ? " (пропущено без мира: " + r.optInt("skipped") + ")" : "");
                }
            } catch (Exception e) {
                ok = false;
                msg = "Ошибка: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            }
            final String js;
            try {
                js = "window.onNativeResult(" + new JSONObject().put("ok", ok).put("message", msg) + ")";
            } catch (Exception e) {
                return;
            }
            runOnUiThread(() -> web.evaluateJavascript(js, null));
        }).start();
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.nexusBack ? window.nexusBack() : false", v -> {
            if (!"true".equals(v)) MainActivity.super.onBackPressed();
        });
    }

    @Override
    protected void onPause() {
        if (bridge != null) bridge.sim().pauseAll(); // в фоне симуляция не идёт: ставим на паузу и сохраняем
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (bridge != null) bridge.sim().shutdown();
        if (web != null) {
            web.removeJavascriptInterface("NexusNative");
            web.destroy();
        }
        super.onDestroy();
    }
}
