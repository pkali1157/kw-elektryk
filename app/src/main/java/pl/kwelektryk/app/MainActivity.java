package pl.kwelektryk.app;

import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.FragmentActivity;
import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

import java.util.concurrent.Executor;

public class MainActivity extends FragmentActivity {
    private static final String APP_URL = "https://kw-elektryk-rejestr-pracy.pkalinowski027.chatgpt.site";
    private static final int FILE_CHOOSER = 7001;
    private static final int AUTHENTICATORS = BiometricManager.Authenticators.BIOMETRIC_STRONG
            | BiometricManager.Authenticators.DEVICE_CREDENTIAL;
    private WebView webView;
    private ValueCallback<Uri[]> fileCallback;
    private Uri cameraOutput;
    private java.io.File cameraFile;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        PushService.ensureChannel(this);
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                        != android.content.pm.PackageManager.PERMISSION_GRANTED &&
                !getPreferences(MODE_PRIVATE).getBoolean("asked_for_push", false)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("asked_for_push", true).apply();
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 7002);
        }
        getWindow().setStatusBarColor(Color.rgb(7, 17, 31));
        getWindow().setNavigationBarColor(Color.rgb(13, 25, 41));
        webView = new WebView(this);
        setContentView(webView);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setAllowFileAccess(true);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true);
        webView.addJavascriptInterface(new NativeBridge(), "KWNative");

        webView.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                if (url.startsWith(APP_URL)) return false;
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                return true;
            }
            @Override public void onReceivedError(WebView view, int code, String description, String failingUrl) {
                Toast.makeText(MainActivity.this, "Brak połączenia. Sprawdź internet i spróbuj ponownie.", Toast.LENGTH_LONG).show();
            }
        });
        webView.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                cameraOutput = null;
                cameraFile = null;
                try {
                    if (params.isCaptureEnabled()) {
                        java.io.File folder = new java.io.File(getCacheDir(), "camera");
                        if (!folder.mkdirs() && !folder.isDirectory()) throw new java.io.IOException();
                        // Old images can be removed after the WebView has finished reading them.
                        java.io.File[] files = folder.listFiles();
                        if (files != null) for (java.io.File file : files) {
                            if (System.currentTimeMillis() - file.lastModified() > 86400000L) file.delete();
                        }
                        cameraFile = java.io.File.createTempFile("photo-", ".jpg", folder);
                        cameraOutput = androidx.core.content.FileProvider.getUriForFile(
                                MainActivity.this, getPackageName() + ".camera", cameraFile);
                        Intent capture = new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE)
                                .putExtra(android.provider.MediaStore.EXTRA_OUTPUT, cameraOutput)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                        capture.setClipData(android.content.ClipData.newRawUri("Zdjęcie", cameraOutput));
                        startActivityForResult(capture, FILE_CHOOSER);
                    } else {
                        startActivityForResult(params.createIntent(), FILE_CHOOSER);
                    }
                } catch (Exception error) {
                    if (cameraFile != null) cameraFile.delete();
                    cameraFile = null;
                    cameraOutput = null;
                    fileCallback = null;
                    callback.onReceiveValue(null);
                    Toast.makeText(MainActivity.this, params.isCaptureEnabled()
                            ? "Nie można uruchomić aparatu." : "Nie można otworzyć galerii.", Toast.LENGTH_LONG).show();
                }
                return true;
            }
        });
        if (state == null) webView.loadUrl(APP_URL); else webView.restoreState(state);
    }

    private android.content.SharedPreferences securePreferences() throws Exception {
        MasterKey key = new MasterKey.Builder(this).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build();
        return EncryptedSharedPreferences.create(this, "kw_elektryk_secure", key,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM);
    }

    private void sendBiometricResult(String action, boolean success, String message) {
        String safeAction = action.replace("\\", "").replace("'", "");
        String safeMessage = message.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ");
        webView.post(() -> webView.evaluateJavascript(
                "window.kwNativeBiometricResult('" + safeAction + "'," + success + ",'" + safeMessage + "')", null));
    }

    private void showBiometricPrompt(String action) {
        Executor executor = ContextCompat.getMainExecutor(this);
        BiometricPrompt prompt = new BiometricPrompt(this, executor, new BiometricPrompt.AuthenticationCallback() {
            @Override public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                sendBiometricResult(action, true, "Potwierdzono tożsamość.");
            }
            @Override public void onAuthenticationError(int code, @NonNull CharSequence text) {
                sendBiometricResult(action, false, text.toString());
            }
            @Override public void onAuthenticationFailed() {
                sendBiometricResult(action, false, "Nie rozpoznano odcisku palca ani twarzy.");
            }
        });
        BiometricPrompt.PromptInfo info = new BiometricPrompt.PromptInfo.Builder()
                .setTitle("KW Elektryk")
                .setSubtitle("Potwierdź swoją tożsamość")
                .setAllowedAuthenticators(AUTHENTICATORS)
                .build();
        prompt.authenticate(info);
    }

    private class NativeBridge {
        @JavascriptInterface public void requestPushToken() {
            runOnUiThread(() -> {
                if (!trustedPage() || (android.os.Build.VERSION.SDK_INT >= 33 &&
                        checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                                != android.content.pm.PackageManager.PERMISSION_GRANTED)) return;
                com.google.firebase.messaging.FirebaseMessaging.getInstance().getToken()
                    .addOnSuccessListener(MainActivity.this, token -> {
                        if (trustedPage()) webView.evaluateJavascript(
                            "window.kwNativePushToken?.(" + org.json.JSONObject.quote(token) + ")", null);
                    });
            });
        }
        @JavascriptInterface public boolean isAvailable() {
            return BiometricManager.from(MainActivity.this).canAuthenticate(AUTHENTICATORS)
                    == BiometricManager.BIOMETRIC_SUCCESS;
        }
        @JavascriptInterface public boolean hasSession(String userId) {
            try { return !securePreferences().getString("session_" + userId, "").isEmpty(); }
            catch (Exception ignored) { return false; }
        }
        @JavascriptInterface public String getSession(String userId) {
            try { return securePreferences().getString("session_" + userId, ""); }
            catch (Exception ignored) { return ""; }
        }
        @JavascriptInterface public void saveSession(String userId, String token) {
            try { securePreferences().edit().putString("session_" + userId, token).apply(); }
            catch (Exception error) { sendBiometricResult("enable", false, "Nie udało się zabezpieczyć sesji."); }
        }
        @JavascriptInterface public void clearSession(String userId) {
            try { securePreferences().edit().remove("session_" + userId).apply(); }
            catch (Exception ignored) { }
        }
        @JavascriptInterface public void authenticate(String action) {
            if (!"enable".equals(action) && !"login".equals(action)) return;
            runOnUiThread(() -> {
                if (!isAvailable()) sendBiometricResult(action, false, "Najpierw skonfiguruj odcisk palca, twarz lub blokadę ekranu w ustawieniach telefonu.");
                else showBiometricPrompt(action);
            });
        }
    }

    private boolean trustedPage() {
        if (webView.getUrl() == null) return false;
        Uri actual = Uri.parse(webView.getUrl());
        Uri expected = Uri.parse(APP_URL);
        return "https".equals(actual.getScheme()) && expected.getHost().equals(actual.getHost())
                && (actual.getPort() == -1 || actual.getPort() == 443);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == FILE_CHOOSER && fileCallback != null) {
            if (cameraOutput != null) {
                boolean captured = resultCode == RESULT_OK && cameraFile != null && cameraFile.length() > 0;
                fileCallback.onReceiveValue(captured ? new Uri[]{cameraOutput} : null);
                if (!captured && cameraFile != null) cameraFile.delete();
                cameraFile = null;
                cameraOutput = null;
            } else {
                fileCallback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data));
            }
            fileCallback = null;
        }
    }
    @Override protected void onSaveInstanceState(Bundle outState) { webView.saveState(outState); super.onSaveInstanceState(outState); }
    @Override public void onBackPressed() { if (webView.canGoBack()) webView.goBack(); else super.onBackPressed(); }
}
