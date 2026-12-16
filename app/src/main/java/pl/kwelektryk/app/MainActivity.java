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

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.concurrent.Executor;

public class MainActivity extends FragmentActivity {
    private static final String APP_URL = "https://kw-elektryk-rejestr-pracy.pkalinowski027.chatgpt.site";
    private static final int FILE_CHOOSER = 7001;
    private static final int AUTHENTICATORS = BiometricManager.Authenticators.BIOMETRIC_STRONG
            | BiometricManager.Authenticators.DEVICE_CREDENTIAL;
    private WebView webView;
    private ValueCallback<Uri[]> fileCallback;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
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
            @Override public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (url.startsWith(APP_URL)) injectNativeBiometricBridge();
            }
            @Override public void onReceivedError(WebView view, int code, String description, String failingUrl) {
                Toast.makeText(MainActivity.this, "Brak połączenia. Sprawdź internet i spróbuj ponownie.", Toast.LENGTH_LONG).show();
            }
        });
        webView.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                try { startActivityForResult(params.createIntent(), FILE_CHOOSER); }
                catch (Exception error) { fileCallback = null; Toast.makeText(MainActivity.this, "Nie można otworzyć aparatu lub galerii.", Toast.LENGTH_LONG).show(); return false; }
                return true;
            }
        });
        if (state == null) webView.loadUrl(APP_URL); else webView.restoreState(state);
    }

    private void injectNativeBiometricBridge() {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(getAssets().open("native-biometric.js")))) {
            StringBuilder script = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) script.append(line).append('\n');
            webView.evaluateJavascript(script.toString(), null);
        } catch (Exception error) {
            Toast.makeText(this, "Nie udało się uruchomić logowania biometrycznego.", Toast.LENGTH_LONG).show();
        }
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

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == FILE_CHOOSER && fileCallback != null) {
            fileCallback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data));
            fileCallback = null;
        }
    }
    @Override protected void onSaveInstanceState(Bundle outState) { webView.saveState(outState); super.onSaveInstanceState(outState); }
    @Override public void onBackPressed() { if (webView.canGoBack()) webView.goBack(); else super.onBackPressed(); }
}
