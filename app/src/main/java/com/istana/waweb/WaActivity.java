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
import android.webkit.URLUtil;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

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
 * No ads, no tracking, no third-party libraries. INTERNET is the only
 * permission. Login state persists via cookies + DOM storage.
 */
public class WaActivity extends Activity {

    private static final String WA_WEB_URL = "https://web.whatsapp.com";

    private static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    // setDataDirectorySuffix may only be called once per process; the
    // system can recreate this activity in an already-running process
    // (e.g. reopening the same slot), so guard the call.
    private static boolean sDataDirectorySuffixSet = false;

    // Screen width in CSS px (device px / density), computed in onCreate.
    private float screenCssWidth;

    private WebView webView;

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
        if (webView != null) {
            // Locale.US: the injected number must use a dot decimal
            // separator — with the phone's Indonesian locale, the default
            // format would emit a comma and break the JS.
            webView.evaluateJavascript(
                    String.format(Locale.US, FIT_SCRIPT, screenCssWidth), null);
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        int slot = getIntent().getIntExtra("slot", 1);
        setTitle("Istana WA — WA " + slot);

        // Must run before any WebView exists in this process (API 28+).
        if (!sDataDirectorySuffixSet
                && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WebView.setDataDirectorySuffix("wa" + slot);
            sDataDirectorySuffixSet = true;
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
                fitPageToScreen();
                // WA Web renders its login DOM after load; re-apply the
                // fit once the content exists.
                view.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        fitPageToScreen();
                    }
                }, 800);
                view.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        fitPageToScreen();
                    }
                }, 2000);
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
        if (webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        webView.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        webView.onResume();
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.destroy();
        }
        super.onDestroy();
    }
}
