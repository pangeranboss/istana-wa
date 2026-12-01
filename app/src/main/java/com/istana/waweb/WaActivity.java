package com.istana.waweb;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.DownloadManager;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.util.DisplayMetrics;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.URLUtil;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import java.util.Locale;

/**
 * One WhatsApp Web slot, running in its own process.
 *
 * Isolation: this activity is only ever launched through one of the
 * Wa1..Wa10 activity-aliases, each bound to its own process
 * (:wa1 .. :wa10). Before creating any WebView we call
 * WebView.setDataDirectorySuffix("waN"), so this process gets its own
 * cookies / DOM storage / login — fully separate from the other slots.
 *
 * Desktop user agent is required: with a mobile UA, web.whatsapp.com
 * refuses to show the login page ("open it from a computer browser").
 * With a desktop UA it serves the QR-code / "Login dengan nomor telepon"
 * page.
 *
 * Fitting the desktop page to a phone screen (v1.1): the v1.0 settings
 * (wide viewport + overview mode + pinch zoom) did NOT fit — the right
 * side of the login page was clipped with a horizontal scrollbar. Root
 * cause: the page ships its own viewport meta (width=device-width,
 * initial-scale=1), which defeats overview mode, while its desktop CSS
 * has a min-width wider than the phone. The fix, applied after every
 * page load: measure the real content width (scrollWidth), replace the
 * viewport meta with width=<contentWidth> and
 * initial-scale=<screenWidth/contentWidth>, hide the horizontal
 * scrollbar, cap images at 100% width, and hide the "Download
 * WhatsApp" banner. The desktop UA is unchanged. An explicit
 * setInitialScale (screen/1200px estimate) is set before load as a
 * first-paint hint; the JS replacement is what actually fits the page.
 * Pinch zoom still works, so the user can zoom into the QR code.
 *
 * Crash fix (v1.3): v1.2 crashed on the user's phone right after the
 * WA Web loading screen appeared ("Istana WA terus berhenti"). The
 * page had already rendered, so setDataDirectorySuffix was NOT the
 * cause — its call order was verified: it runs before any WebView is
 * created in the process (see onCreate). The crash chain is the
 * WebView renderer dying under WA Web's heavy desktop JS on a
 * low-end phone, combined with code that kept calling methods on the
 * WebView afterwards:
 *   1. The renderer process dies (usually low memory). The app did
 *      NOT override onRenderProcessGone, so the framework destroyed
 *      the WebView.
 *   2. The delayed fit runnables posted by onPageFinished (+800 ms,
 *      +2000 ms) then called evaluateJavascript() on the destroyed
 *      WebView, which throws IllegalStateException — uncaught, so the
 *      whole :waN process died and Android showed "terus berhenti".
 *   3. The same hazard existed in onPause/onResume/onBackPressed,
 *      which called WebView methods without checking whether the
 *      WebView was already destroyed.
 * Fix: onRenderProcessGone is now overridden and returns true
 * (handled) — it reloads the page up to 3 times instead of letting
 * the WebView be destroyed; every WebView call is guarded by a
 * webViewDestroyed flag; the delayed fit runnables are stored and
 * cancelled in onDestroy; setDataDirectorySuffix is wrapped in
 * try/catch so a failure there can never kill the slot either.
 * Any future crash is recorded by the global handler in IstanaWaApp
 * (see CrashLog) so it can be diagnosed from the phone.
 *
 * No ads, no tracking, no third-party libraries beyond androidx.core
 * (FileProvider, used by the updater). INTERNET +
 * REQUEST_INSTALL_PACKAGES are the only permissions. Login state
 * persists via cookies + DOM storage.
 */
public class WaActivity extends Activity {

    private static final String WA_WEB_URL = "https://web.whatsapp.com";

    private static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    // setDataDirectorySuffix may only be called once per process; the
    // system can recreate this activity in an already-running process
    // (e.g. reopening the same slot), so guard the call. The flag is
    // per-process (each :waN slot is its own process), so a fresh
    // process always starts with the flag false and gets its suffix.
    private static boolean sDataDirectorySuffixSet = false;

    // How many times the dead renderer may be reloaded before giving
    // up and telling the user the page is too heavy for the phone.
    private static final int MAX_RENDER_RELOADS = 3;

    // Screen width in CSS px (device px / density), computed in onCreate.
    private float screenCssWidth;

    private WebView webView;

    // True once the WebView has been destroyed (onDestroy, or the
    // framework destroying it after a renderer death). Every WebView
    // call below checks this first: calling evaluateJavascript(),
    // onPause(), canGoBack(), etc. on a destroyed WebView throws
    // IllegalStateException, and that uncaught exception is what
    // killed the app in v1.2.
    private boolean webViewDestroyed = false;

    // Consecutive renderer deaths for the current page.
    private int renderReloads = 0;

    // Delayed fit runs, stored so onDestroy can cancel them: a
    // runnable firing after the WebView is destroyed would crash
    // the same way evaluateJavascript() on a dead WebView does.
    private Runnable fitRunnable800;
    private Runnable fitRunnable2000;
    private Runnable renderReloadRunnable;

    // Runs after page load (and again on two delays, because WA Web is a
    // JS app whose login DOM may not exist yet at onPageFinished). Measures
    // the real content width and replaces the page's viewport meta so the
    // whole desktop layout is scaled to fit the phone width. Idempotent:
    // re-running recomputes the same values. Screen width is injected
    // into the script as %1$f.
    private static final String FIT_SCRIPT =
            "(function(){"
            + "try{"
            + "var screenW=%1$f;"
            + "var de=document.documentElement;"
            + "var contentW=Math.max(de?de.scrollWidth:0,"
            + "document.body?document.body.scrollWidth:0);"
            + "if(!contentW||contentW<=screenW)return;"
            + "var scale=screenW/contentW;"
            + "if(scale<0.15)scale=0.15;"
            + "if(scale>1)scale=1;"
            + "var metas=document.querySelectorAll('meta[name=\"viewport\"]');"
            + "for(var i=0;i<metas.length;i++){metas[i].parentNode.removeChild(metas[i]);}"
            + "var m=document.createElement('meta');"
            + "m.setAttribute('name','viewport');"
            + "m.setAttribute('content','width='+Math.round(contentW)"
            + "+', initial-scale='+scale.toFixed(3)"
            + "+', minimum-scale='+scale.toFixed(3)+', user-scalable=yes');"
            + "document.head.appendChild(m);"
            + "if(!document.getElementById('istana-wa-fit')){"
            + "var st=document.createElement('style');"
            + "st.id='istana-wa-fit';"
            + "st.textContent='html,body{overflow-x:hidden !important;}"
            + " img{max-width:100% !important;height:auto !important;}';"
            + "document.head.appendChild(st);"
            + "}"
            + "try{"
            + "var els=document.querySelectorAll('a,span');"
            + "for(var j=0;j<els.length;j++){"
            + "var t=els[j].textContent;"
            + "if(t&&(t.indexOf('Dapatkan aplikasi')!==-1"
            + "||t.indexOf('Get the app')!==-1)){"
            + "var node=els[j].parentElement;"
            + "for(var hops=0;hops<4&&node;hops++){"
            + "var txt=node.textContent||'';"
            + "if(txt.indexOf('Pindai untuk login')!==-1"
            + "||txt.indexOf('Scan to log in')!==-1"
            + "||txt.indexOf('Log in with QR')!==-1){node=null;break;}"
            + "if(txt.indexOf('Unduh WhatsApp')!==-1"
            + "||txt.indexOf('Download WhatsApp')!==-1){break;}"
            + "node=node.parentElement;"
            + "}"
            + "if(node&&node.style){node.style.display='none';}"
            + "break;"
            + "}"
            + "}"
            + "}catch(e2){}"
            + "}catch(e){}"
            + "})();";

    private void fitPageToScreen() {
        if (webView == null || webViewDestroyed
                || isFinishing() || isDestroyed()) {
            return;
        }
        try {
            // Locale.US: the injected number must use a dot decimal
            // separator — with the phone's Indonesian locale, the default
            // format would emit a comma and break the JS.
            // NOTE (v1.4): FIT_SCRIPT must NEVER be passed to
            // String.format as the format string. Its CSS contains a
            // literal "100% !important", and String.format parses
            // "% !" as a conversion and throws
            // UnknownFormatConversionException — that is what crashed
            // v1.2 and v1.3 on every page load (proven by the user's
            // v1.3 crash log, 2026-12-01 13:17 WIB). Substitute the
            // one placeholder with a literal replace instead.
            String script = FIT_SCRIPT.replace("%1$f",
                    String.format(Locale.US, "%1$f", screenCssWidth));
            webView.evaluateJavascript(script, null);
        } catch (RuntimeException e) {
            // Was IllegalStateException only; widened so a bad
            // injection can never kill the slot again — it is logged
            // and the page simply stays unscaled.
            CrashLog.append(this, "fitPageToScreen failed",
                    e.toString());
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        int slot = getIntent().getIntExtra("slot", 1);
        setTitle("Istana WA — WA " + slot);

        // Must run before any WebView exists in this process (API 28+).
        // Order verified: nothing above creates a WebView, and the
        // WebView is only constructed after this block. Wrapped in
        // try/catch so a failure here (e.g. a WebView already created
        // by the system in this process) degrades to the shared data
        // directory instead of crashing the slot — and is logged.
        if (!sDataDirectorySuffixSet
                && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                WebView.setDataDirectorySuffix("wa" + slot);
                sDataDirectorySuffixSet = true;
            } catch (IllegalStateException e) {
                CrashLog.append(this,
                        "setDataDirectorySuffix failed for slot " + slot,
                        e.toString());
                Toast.makeText(this,
                        "Slot ini tidak terisolasi (penyimpanan dipakai bersama).",
                        Toast.LENGTH_LONG).show();
            }
        }

        webView = new WebView(this);
        webView.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(webView);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        // Desktop mode so WhatsApp serves the QR / phone-number login page.
        settings.setUserAgentString(DESKTOP_UA);
        // Fit the desktop layout to the phone screen; pinch to zoom.
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setMediaPlaybackRequiresUserGesture(false);

        // Explicit initial scale (first-paint hint before the JS fit runs):
        // desktop login page is ~1200 CSS px wide, so scale it to the
        // phone width. The JS viewport replacement in fitPageToScreen()
        // refines this with the measured content width after load.
        DisplayMetrics dm = getResources().getDisplayMetrics();
        screenCssWidth = dm.widthPixels / dm.density;
        int initialScale = Math.max(15, Math.min(100,
                (int) (screenCssWidth * 100 / 1200)));
        webView.setInitialScale(initialScale);

        // Keep the login session across app restarts.
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(webView, true);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                // A load that finished resets the renderer-death count.
                renderReloads = 0;
                fitPageToScreen();
                // WA Web renders its login DOM after load; re-apply the
                // fit once the content exists. Runnables are stored so
                // onDestroy can cancel them (see field comment).
                fitRunnable800 = new Runnable() {
                    @Override
                    public void run() {
                        fitPageToScreen();
                    }
                };
                fitRunnable2000 = new Runnable() {
                    @Override
                    public void run() {
                        fitPageToScreen();
                    }
                };
                view.postDelayed(fitRunnable800, 800);
                view.postDelayed(fitRunnable2000, 2000);
            }

            @Override
            public boolean onRenderProcessGone(WebView view,
                                               RenderProcessGoneDetail detail) {
                // v1.3 crash fix. The renderer (the separate process
                // that runs WA Web's JS) died — on this phone almost
                // certainly low memory while loading the heavy desktop
                // page. The default implementation would destroy the
                // WebView here; the delayed fit runnables would then
                // call evaluateJavascript() on the destroyed WebView
                // and throw IllegalStateException, killing the app
                // ("Istana WA terus berhenti"). Instead we handle it:
                // reload the page, a few times at most.
                CrashLog.append(WaActivity.this,
                        "Renderer gone (crashed=" + detail.didCrash() + ")",
                        "renderReloads=" + renderReloads);
                if (webViewDestroyed || isFinishing() || isDestroyed()) {
                    return true;
                }
                if (renderReloads < MAX_RENDER_RELOADS) {
                    renderReloads++;
                    renderReloadRunnable = new Runnable() {
                        @Override
                        public void run() {
                            if (!webViewDestroyed && !isFinishing()
                                    && !isDestroyed() && webView != null) {
                                try {
                                    webView.reload();
                                } catch (IllegalStateException e) {
                                    CrashLog.append(WaActivity.this,
                                            "reload on dead WebView",
                                            e.toString());
                                }
                            }
                        }
                    };
                    view.postDelayed(renderReloadRunnable, 1200);
                } else {
                    Toast.makeText(WaActivity.this,
                            "WhatsApp Web berat untuk HP ini. Coba tutup aplikasi lain lalu buka lagi.",
                            Toast.LENGTH_LONG).show();
                }
                return true; // handled: do not destroy the WebView
            }
        });
        webView.setWebChromeClient(new WebChromeClient());
        webView.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent,
                                        String contentDisposition, String mimetype,
                                        long contentLength) {
                String fileName = URLUtil.guessFileName(url, contentDisposition, mimetype);
                DownloadManager.Request request =
                        new DownloadManager.Request(Uri.parse(url));
                request.addRequestHeader("User-Agent", userAgent);
                String cookie = CookieManager.getInstance().getCookie(url);
                if (cookie != null) {
                    request.addRequestHeader("Cookie", cookie);
                }
                request.setMimeType(mimetype);
                request.setTitle(fileName);
                request.setNotificationVisibility(
                        DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                request.setDestinationInExternalPublicDir(
                        Environment.DIRECTORY_DOWNLOADS, fileName);
                DownloadManager dm =
                        (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
                dm.enqueue(request);
            }
        });

        webView.loadUrl(WA_WEB_URL);
    }

    @Override
    public void onBackPressed() {
        if (!webViewDestroyed && webView != null) {
            try {
                if (webView.canGoBack()) {
                    webView.goBack();
                    return;
                }
            } catch (IllegalStateException e) {
                CrashLog.append(this, "canGoBack on dead WebView",
                        e.toString());
            }
        }
        super.onBackPressed();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (!webViewDestroyed && webView != null) {
            try {
                webView.onPause();
            } catch (IllegalStateException e) {
                CrashLog.append(this, "onPause on dead WebView",
                        e.toString());
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!webViewDestroyed && webView != null) {
            try {
                webView.onResume();
            } catch (IllegalStateException e) {
                CrashLog.append(this, "onResume on dead WebView",
                        e.toString());
            }
        }
    }

    @Override
    protected void onDestroy() {
        // Mark destroyed FIRST and cancel the pending fit/reload
        // runnables, so none of them can touch the WebView after this.
        webViewDestroyed = true;
        if (webView != null) {
            try {
                if (fitRunnable800 != null) {
                    webView.removeCallbacks(fitRunnable800);
                }
                if (fitRunnable2000 != null) {
                    webView.removeCallbacks(fitRunnable2000);
                }
                if (renderReloadRunnable != null) {
                    webView.removeCallbacks(renderReloadRunnable);
                }
            } catch (Exception ignored) {
            }
            try {
                webView.destroy();
            } catch (Exception e) {
                CrashLog.append(this, "webView.destroy failed",
                        e.toString());
            }
            webView = null;
        }
        super.onDestroy();
    }
}
