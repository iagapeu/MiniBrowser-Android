package kr.archikhc.minibrowser;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.webkit.CookieManager;
import android.webkit.GeolocationPermissions;
import android.webkit.HttpAuthHandler;
import android.webkit.PermissionRequest;
import android.webkit.SslErrorHandler;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.net.http.SslError;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {
    private static final int RC_WEBPERM = 100;
    private static final int RC_GEO = 101;
    private static final int RC_CHECKER = 102;
    private static final int RC_FILE = 103;
    private static final int RC_STORAGE = 104;
    private static final String DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    private interface TextCb { void ok(String text); }

    private Prefs prefs;
    private final Handler h = new Handler(Looper.getMainLooper());
    private FrameLayout root;
    private WebView web;
    private TextView cornerBtn;
    private String defaultUa;

    private String currentUrl = Prefs.HOME;
    private String failedUrl;
    private boolean errorShown;

    private View customView;
    private WebChromeClient.CustomViewCallback customCb;
    private ValueCallback<Uri[]> fileCb;

    private PermissionRequest pendingWebReq;
    private String[] pendingWebRes;
    private GeolocationPermissions.Callback pendingGeoCb;
    private String pendingGeoOrigin;

    private int tapCount;
    private long tapFirst;
    private long downloadId = -1;
    private boolean receiversOn;

    private final Runnable refreshTask = new Runnable() {
        @Override
        public void run() {
            if (prefs.refreshMin > 0) {
                if (!Prefs.HOME.equals(currentUrl) && !errorShown && customView == null) web.reload();
                h.postDelayed(this, prefs.refreshMin * 60000L);
            }
        }
    };

    private final Runnable retryTask = new Runnable() {
        @Override
        public void run() {
            if (errorShown && failedUrl != null) web.loadUrl(failedUrl);
        }
    };

    private final BroadcastReceiver powerReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            applyKeepAwake();
        }
    };

    private final BroadcastReceiver downloadReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            long id = i.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -2);
            if (id == downloadId && id >= 0) {
                downloadId = -1;
                installDownloaded(id);
            }
        }
    };

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = Prefs.load(this);
        Window w = getWindow();
        int fl = WindowManager.LayoutParams.FLAG_FULLSCREEN;
        if (getIntent() != null && getIntent().getBooleanExtra("boot", false)) {
            fl |= WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                    | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                    | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD;
        }
        w.addFlags(fl);

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        setContentView(root);

        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);
        root.addView(web, new FrameLayout.LayoutParams(-1, -1));
        setupWebView();
        buildCorners();

        IntentFilter pf = new IntentFilter();
        pf.addAction(Intent.ACTION_POWER_CONNECTED);
        pf.addAction(Intent.ACTION_POWER_DISCONNECTED);
        registerReceiver(powerReceiver, pf);
        registerReceiver(downloadReceiver, new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE));
        receiversOn = true;

        applyKeepAwake();
        applyBrightness();
        applyWebPrefs();
        if (prefs.lockTask) {
            try {
                startLockTask();
            } catch (Exception ignored) {
                // screen pinning not available
            }
        }

        Uri data = getIntent() == null ? null : getIntent().getData();
        if (data != null) {
            go(data.toString());
        } else {
            go(prefs.startPage);
        }

        if (!prefs.firstRunDone) {
            prefs.firstRunDone = true;
            prefs.save(this);
            h.postDelayed(new Runnable() {
                @Override
                public void run() {
                    firstRunDialog();
                }
            }, 800);
        } else if (System.currentTimeMillis() - prefs.lastUpdateCheck > 24L * 3600 * 1000) {
            h.postDelayed(new Runnable() {
                @Override
                public void run() {
                    checkUpdate(false);
                }
            }, 5000);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        Uri d = intent == null ? null : intent.getData();
        if (d != null) go(d.toString());
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        hideSystemUi();
        applyKeepAwake();
        h.removeCallbacks(refreshTask);
        if (prefs.refreshMin > 0) h.postDelayed(refreshTask, prefs.refreshMin * 60000L);
    }

    @Override
    protected void onPause() {
        h.removeCallbacks(refreshTask);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        h.removeCallbacksAndMessages(null);
        if (receiversOn) {
            try {
                unregisterReceiver(powerReceiver);
                unregisterReceiver(downloadReceiver);
            } catch (Exception ignored) {
                // already gone
            }
            receiversOn = false;
        }
        try {
            root.removeView(web);
            web.destroy();
        } catch (Exception ignored) {
            // nothing to do
        }
        super.onDestroy();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUi();
    }

    private void hideSystemUi() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    // ------------------------------------------------------------------ screen / power

    private boolean isCharging() {
        Intent i = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (i == null) return false;
        return i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
    }

    private void applyKeepAwake() {
        boolean on = prefs.keepAwake == 0 || (prefs.keepAwake == 1 && isCharging());
        if (on) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    private void applyBrightness() {
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        if (prefs.brightness <= 0) {
            lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        } else {
            lp.screenBrightness = Math.max(0.02f, prefs.brightness / 100f);
        }
        getWindow().setAttributes(lp);
    }

    private void applyWebPrefs() {
        WebSettings s = web.getSettings();
        s.setTextZoom(prefs.zoom);
        if (prefs.desktopMode) {
            s.setUserAgentString(DESKTOP_UA);
            s.setUseWideViewPort(true);
            s.setLoadWithOverviewMode(true);
        } else {
            s.setUserAgentString(defaultUa);
            s.setUseWideViewPort(true);
            s.setLoadWithOverviewMode(true);
        }
        updateCorner();
    }

    // ------------------------------------------------------------------ web view

    private void setupWebView() {
        WebSettings s = web.getSettings();
        defaultUa = s.getUserAgentString();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        s.setAllowFileAccess(true);
        s.setGeolocationEnabled(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setSupportZoom(true);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, true);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, String url) {
                return handleUrl(url);
            }

            @Override
            public void onPageStarted(WebView v, String url, Bitmap fav) {
                if (url != null && !url.startsWith(Pages.ERR_BASE)) {
                    errorShown = false;
                    h.removeCallbacks(retryTask);
                    if (!url.startsWith(Pages.BASE)) currentUrl = url;
                }
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest req, WebResourceError err) {
                if (req != null && req.isForMainFrame()) {
                    showError(req.getUrl().toString(), String.valueOf(err.getDescription()));
                }
            }

            @Override
            public void onReceivedSslError(WebView v, final SslErrorHandler handler, SslError e) {
                String host = Urls.host(e.getUrl());
                if (prefs.isRegisteredHost(host)) {
                    handler.proceed();
                    return;
                }
                new AlertDialog.Builder(MainActivity.this, android.R.style.Theme_Material_Dialog_Alert)
                        .setTitle("보안 인증서 경고")
                        .setMessage(host + " 의 인증서를 확인할 수 없습니다.\n내 공유기·NAS처럼 믿는 주소일 때만 계속하세요.")
                        .setPositiveButton("계속", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int w) {
                                handler.proceed();
                            }
                        })
                        .setNegativeButton("취소", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int w) {
                                handler.cancel();
                            }
                        })
                        .setCancelable(false)
                        .show();
            }

            @Override
            public void onReceivedHttpAuthRequest(WebView v, final HttpAuthHandler handler, String host, String realm) {
                final EditText user = new EditText(MainActivity.this);
                user.setHint("아이디");
                user.setSingleLine(true);
                final EditText pass = new EditText(MainActivity.this);
                pass.setHint("비밀번호");
                pass.setSingleLine(true);
                pass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
                LinearLayout box = new LinearLayout(MainActivity.this);
                box.setOrientation(LinearLayout.VERTICAL);
                box.setPadding(dp(20), dp(8), dp(20), 0);
                box.addView(user);
                box.addView(pass);
                new AlertDialog.Builder(MainActivity.this, android.R.style.Theme_Material_Dialog_Alert)
                        .setTitle(host)
                        .setView(box)
                        .setPositiveButton("로그인", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int w) {
                                handler.proceed(user.getText().toString(), pass.getText().toString());
                            }
                        })
                        .setNegativeButton("취소", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int w) {
                                handler.cancel();
                            }
                        })
                        .setCancelable(false)
                        .show();
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(final PermissionRequest req) {
                h.post(new Runnable() {
                    @Override
                    public void run() {
                        askWebPermission(req);
                    }
                });
            }

            @Override
            public void onPermissionRequestCanceled(PermissionRequest req) {
                if (pendingWebReq == req) pendingWebReq = null;
            }

            @Override
            public void onGeolocationPermissionsShowPrompt(final String origin, final GeolocationPermissions.Callback cb) {
                h.post(new Runnable() {
                    @Override
                    public void run() {
                        askGeolocation(origin, cb);
                    }
                });
            }

            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                try {
                    startActivityForResult(params.createIntent(), RC_FILE);
                } catch (Exception e) {
                    fileCb = null;
                    toast("파일 선택 화면을 열 수 없습니다");
                    return false;
                }
                return true;
            }

            @Override
            public void onShowCustomView(View view, CustomViewCallback cb) {
                if (customView != null) {
                    cb.onCustomViewHidden();
                    return;
                }
                customView = view;
                customCb = cb;
                root.addView(view, new FrameLayout.LayoutParams(-1, -1));
                web.setVisibility(View.GONE);
                hideSystemUi();
            }

            @Override
            public void onHideCustomView() {
                hideCustomView();
            }
        });

        web.setDownloadListener(new android.webkit.DownloadListener() {
            @Override
            public void onDownloadStart(String url, String ua, String disp, String mime, long len) {
                startDownload(url, ua, disp, mime);
            }
        });
    }

    private void hideCustomView() {
        if (customView == null) return;
        root.removeView(customView);
        customView = null;
        if (customCb != null) customCb.onCustomViewHidden();
        customCb = null;
        web.setVisibility(View.VISIBLE);
        hideSystemUi();
    }

    /** Returns true if the address was handled here. */
    private boolean handleUrl(final String url) {
        if (url == null) return true;
        if (url.startsWith("mini://")) {
            h.post(new Runnable() {
                @Override
                public void run() {
                    miniCommand(url.substring(7));
                }
            });
            return true;
        }
        String low = url.toLowerCase();
        if (low.startsWith("http://") || low.startsWith("https://") || low.startsWith("file://")
                || low.startsWith("about:") || low.startsWith("data:") || low.startsWith("blob:")) {
            return false;
        }
        try {
            Intent i = low.startsWith("intent:") ? Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
                    : new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            toast("이 주소는 열 수 없습니다");
        }
        return true;
    }

    private void miniCommand(String cmd) {
        if (cmd.startsWith("open/")) {
            try {
                int i = Integer.parseInt(cmd.substring(5));
                if (i >= 0 && i < prefs.sites.size()) go(prefs.sites.get(i).url);
            } catch (NumberFormatException ignored) {
                // ignore bad index
            }
        } else if (cmd.startsWith("add")) {
            editSite(-1);
        } else if (cmd.startsWith("sites")) {
            sitesDialog();
        } else if (cmd.startsWith("perm")) {
            permissionDialog();
        } else if (cmd.startsWith("settings")) {
            settingsDialog();
        } else if (cmd.startsWith("help")) {
            helpDialog();
        } else if (cmd.startsWith("retry")) {
            if (failedUrl != null) go(failedUrl); else showHome();
        } else {
            showHome();
        }
    }

    void go(String url) {
        if (url == null || url.length() == 0 || url.startsWith("mini://home")) {
            showHome();
            return;
        }
        String u = Urls.normalize(url);
        if (u == null) {
            toast("열 수 없는 주소입니다");
            return;
        }
        if (u.startsWith("mini://")) {
            showHome();
            return;
        }
        errorShown = false;
        h.removeCallbacks(retryTask);
        currentUrl = u;
        web.loadUrl(u);
    }

    private void showHome() {
        errorShown = false;
        h.removeCallbacks(retryTask);
        currentUrl = Prefs.HOME;
        web.loadDataWithBaseURL(Pages.BASE, Pages.home(prefs, versionName()), "text/html", "UTF-8", Pages.BASE);
    }

    private void showError(String url, String msg) {
        failedUrl = url;
        errorShown = true;
        web.loadDataWithBaseURL(Pages.ERR_BASE, Pages.error(url, msg), "text/html", "UTF-8", Pages.ERR_BASE);
        h.removeCallbacks(retryTask);
        h.postDelayed(retryTask, 15000);
    }

    // ------------------------------------------------------------------ corners / menu

    private void buildCorners() {
        int[] gravs = {Gravity.TOP | Gravity.RIGHT, Gravity.TOP | Gravity.LEFT,
                Gravity.BOTTOM | Gravity.RIGHT, Gravity.BOTTOM | Gravity.LEFT};
        // Four invisible tap zones: five quick taps on any corner open the menu.
        for (int g : gravs) {
            View z = new View(this);
            z.setOnTouchListener(new View.OnTouchListener() {
                @Override
                public boolean onTouch(View v, MotionEvent e) {
                    if (e.getAction() == MotionEvent.ACTION_UP) {
                        long now = System.currentTimeMillis();
                        if (now - tapFirst > 3000) {
                            tapFirst = now;
                            tapCount = 0;
                        }
                        tapCount++;
                        if (tapCount >= 5) {
                            tapCount = 0;
                            openMenu();
                        }
                    }
                    return true;
                }
            });
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(44), dp(44), g);
            root.addView(z, lp);
        }
        cornerBtn = new TextView(this);
        cornerBtn.setText("☰");
        cornerBtn.setTextColor(Color.WHITE);
        cornerBtn.setBackgroundColor(Color.parseColor("#99000000"));
        cornerBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        cornerBtn.setGravity(Gravity.CENTER);
        cornerBtn.setTypeface(Typeface.DEFAULT_BOLD);
        cornerBtn.setClickable(true);
        cornerBtn.setFocusable(false);
        cornerBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openMenu();
            }
        });
        root.addView(cornerBtn, new FrameLayout.LayoutParams(dp(52), dp(52)));
        updateCorner();
    }

    private void updateCorner() {
        if (cornerBtn == null) return;
        int[] gravs = {Gravity.TOP | Gravity.RIGHT, Gravity.TOP | Gravity.LEFT,
                Gravity.BOTTOM | Gravity.RIGHT, Gravity.BOTTOM | Gravity.LEFT};
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) cornerBtn.getLayoutParams();
        lp.gravity = gravs[prefs.cornerPos];
        cornerBtn.setLayoutParams(lp);
        cornerBtn.setVisibility(prefs.cornerButton ? View.VISIBLE : View.GONE);
        cornerBtn.setAlpha(prefs.cornerOpacity / 100f);
    }

    private void openMenu() {
        final List<String> labels = new ArrayList<String>();
        final List<Runnable> acts = new ArrayList<Runnable>();
        labels.add("🏠  홈");
        acts.add(new Runnable() {
            public void run() {
                showHome();
            }
        });
        for (int i = 0; i < prefs.sites.size(); i++) {
            final String u = prefs.sites.get(i).url;
            labels.add("▶  " + prefs.sites.get(i).name);
            acts.add(new Runnable() {
                public void run() {
                    go(u);
                }
            });
        }
        labels.add("주소 직접 입력");
        acts.add(new Runnable() {
            public void run() {
                addressDialog();
            }
        });
        labels.add("새로고침");
        acts.add(new Runnable() {
            public void run() {
                if (Prefs.HOME.equals(currentUrl)) showHome(); else web.reload();
            }
        });
        labels.add("뒤로 가기");
        acts.add(new Runnable() {
            public void run() {
                if (web.canGoBack()) web.goBack();
            }
        });
        labels.add("사이트 등록 / 관리");
        acts.add(new Runnable() {
            public void run() {
                sitesDialog();
            }
        });
        labels.add("권한 점검");
        acts.add(new Runnable() {
            public void run() {
                permissionDialog();
            }
        });
        labels.add("설정");
        acts.add(new Runnable() {
            public void run() {
                settingsDialog();
            }
        });
        labels.add("업데이트 확인");
        acts.add(new Runnable() {
            public void run() {
                checkUpdate(true);
            }
        });
        labels.add("도움말 / 만든이");
        acts.add(new Runnable() {
            public void run() {
                helpDialog();
            }
        });
        labels.add("앱 종료");
        acts.add(new Runnable() {
            public void run() {
                quit();
            }
        });
        listDialog("Mini Browser", labels, acts);
    }

    private void quit() {
        try {
            stopLockTask();
        } catch (Exception ignored) {
            // not pinned
        }
        finish();
    }

    // ------------------------------------------------------------------ keys

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
            int k = e.getKeyCode();
            if (k == KeyEvent.KEYCODE_MENU || k == KeyEvent.KEYCODE_F10) {
                openMenu();
                return true;
            }
            if (k == KeyEvent.KEYCODE_F5) {
                if (Prefs.HOME.equals(currentUrl)) showHome(); else web.reload();
                return true;
            }
            if (k == KeyEvent.KEYCODE_L && e.isCtrlPressed()) {
                addressDialog();
                return true;
            }
            if (k == KeyEvent.KEYCODE_BACK) {
                if (customView != null) {
                    hideCustomView();
                } else if (web.canGoBack()) {
                    web.goBack();
                } else if (!Prefs.HOME.equals(currentUrl)) {
                    showHome();
                } else {
                    openMenu();
                }
                return true;
            }
        }
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) return true;
        return super.dispatchKeyEvent(e);
    }

    // ------------------------------------------------------------------ dialogs (generic)

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private void toast(String m) {
        Toast.makeText(this, m, Toast.LENGTH_SHORT).show();
    }

    private AlertDialog.Builder builder() {
        return new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert);
    }

    private void listDialog(String title, List<String> labels, final List<Runnable> acts) {
        ListView lv = new ListView(this);
        lv.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, labels) {
            @Override
            public View getView(int pos, View cv, ViewGroup parent) {
                TextView t = (TextView) super.getView(pos, cv, parent);
                t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
                t.setMinHeight(dp(52));
                t.setGravity(Gravity.CENTER_VERTICAL);
                t.setTextColor(Color.WHITE);
                return t;
            }
        });
        final AlertDialog d = builder().setTitle(title).setView(lv)
                .setNegativeButton("닫기", null).create();
        lv.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(android.widget.AdapterView<?> p, View v, int pos, long id) {
                d.dismiss();
                acts.get(pos).run();
            }
        });
        d.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface x) {
                hideSystemUi();
            }
        });
        d.show();
    }

    private void askText(String title, String hint, String initial, int inputType, final TextCb cb) {
        final EditText et = new EditText(this);
        et.setText(initial == null ? "" : initial);
        et.setHint(hint);
        et.setSingleLine(true);
        et.setInputType(inputType);
        et.setImeOptions(EditorInfo.IME_ACTION_DONE);
        et.setTextColor(Color.WHITE);
        et.setSelectAllOnFocus(true);
        FrameLayout box = new FrameLayout(this);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        box.addView(et);
        final AlertDialog d = builder().setTitle(title).setView(box)
                .setPositiveButton("확인", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface x, int w) {
                        cb.ok(et.getText().toString());
                    }
                })
                .setNegativeButton("취소", null).create();
        et.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int a, KeyEvent e) {
                if (a == EditorInfo.IME_ACTION_DONE) {
                    d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                    return true;
                }
                return false;
            }
        });
        d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        d.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface x) {
                hideSystemUi();
            }
        });
        d.show();
    }

    private void addressDialog() {
        askText("주소 입력", "예: naver.com 또는 192.168.0.10:8080", "",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, new TextCb() {
                    @Override
                    public void ok(String t) {
                        go(t);
                    }
                });
    }

    // ------------------------------------------------------------------ sites

    private void sitesDialog() {
        final List<String> labels = new ArrayList<String>();
        final List<Runnable> acts = new ArrayList<Runnable>();
        labels.add("＋ 새 사이트 등록");
        acts.add(new Runnable() {
            public void run() {
                editSite(-1);
            }
        });
        for (int i = 0; i < prefs.sites.size(); i++) {
            final int idx = i;
            Prefs.Site s = prefs.sites.get(i);
            boolean isStart = s.url.equals(prefs.startPage);
            labels.add((isStart ? "★ " : "") + s.name + "\n" + s.url);
            acts.add(new Runnable() {
                public void run() {
                    siteActions(idx);
                }
            });
        }
        labels.add("시작 페이지를 홈으로" + (Prefs.HOME.equals(prefs.startPage) ? "  (현재)" : ""));
        acts.add(new Runnable() {
            public void run() {
                prefs.startPage = Prefs.HOME;
                prefs.save(MainActivity.this);
                toast("시작 페이지: 홈");
            }
        });
        listDialog("등록한 사이트", labels, acts);
    }

    private void siteActions(final int idx) {
        final Prefs.Site s = prefs.sites.get(idx);
        List<String> labels = new ArrayList<String>();
        List<Runnable> acts = new ArrayList<Runnable>();
        labels.add("열기");
        acts.add(new Runnable() {
            public void run() {
                go(s.url);
            }
        });
        labels.add("시작 페이지로 지정");
        acts.add(new Runnable() {
            public void run() {
                prefs.startPage = s.url;
                prefs.save(MainActivity.this);
                toast("시작 페이지: " + s.name);
                sitesDialog();
            }
        });
        labels.add("수정");
        acts.add(new Runnable() {
            public void run() {
                editSite(idx);
            }
        });
        if (idx > 0) {
            labels.add("위로 올리기");
            acts.add(new Runnable() {
                public void run() {
                    prefs.sites.remove(idx);
                    prefs.sites.add(idx - 1, s);
                    prefs.save(MainActivity.this);
                    sitesDialog();
                }
            });
        }
        labels.add("삭제");
        acts.add(new Runnable() {
            public void run() {
                prefs.sites.remove(idx);
                if (s.url.equals(prefs.startPage)) prefs.startPage = Prefs.HOME;
                prefs.save(MainActivity.this);
                toast("삭제했습니다");
                sitesDialog();
            }
        });
        listDialog(s.name, labels, acts);
    }

    private void editSite(final int idx) {
        final Prefs.Site cur = idx >= 0 ? prefs.sites.get(idx) : null;
        final EditText name = new EditText(this);
        name.setHint("이름 (비우면 주소로 표시)");
        name.setSingleLine(true);
        name.setTextColor(Color.WHITE);
        final EditText url = new EditText(this);
        url.setHint("주소  예: 192.168.0.10:8080");
        url.setSingleLine(true);
        url.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        url.setTextColor(Color.WHITE);
        if (cur != null) {
            name.setText(cur.name);
            url.setText(cur.url);
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        box.addView(name);
        box.addView(url);
        final AlertDialog d = builder().setTitle(cur == null ? "사이트 등록" : "사이트 수정").setView(box)
                .setPositiveButton("저장", null)
                .setNegativeButton("취소", null).create();
        d.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override
            public void onShow(DialogInterface x) {
                d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        String u = Urls.normalize(url.getText().toString());
                        if (u == null || u.startsWith("mini://")) {
                            toast("주소를 확인해 주세요");
                            return;
                        }
                        String n = name.getText().toString().trim();
                        if (n.length() == 0) n = Urls.host(u);
                        if (cur == null) {
                            prefs.sites.add(new Prefs.Site(n, u));
                        } else {
                            cur.name = n;
                            cur.url = u;
                        }
                        prefs.save(MainActivity.this);
                        d.dismiss();
                        toast("저장했습니다");
                        if (Prefs.HOME.equals(currentUrl)) showHome();
                    }
                });
            }
        });
        d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        d.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface x) {
                hideSystemUi();
            }
        });
        d.show();
    }

    // ------------------------------------------------------------------ web permission prompts

    private static String androidPermFor(String res) {
        if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(res)) return Manifest.permission.CAMERA;
        if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(res)) return Manifest.permission.RECORD_AUDIO;
        return null;
    }

    private boolean hasPerm(String p) {
        return Build.VERSION.SDK_INT < 23 || checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    private void askWebPermission(final PermissionRequest req) {
        final String host = req.getOrigin() == null ? "" : req.getOrigin().getHost();
        if (prefs.isRegisteredHost(host)) {
            proceedWebPermission(req);
            return;
        }
        StringBuilder what = new StringBuilder();
        for (String r : req.getResources()) {
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)) what.append("카메라 ");
            else if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)) what.append("마이크 ");
            else what.append("미디어 ");
        }
        builder().setTitle("권한 요청")
                .setMessage(host + " 이(가) " + what.toString().trim() + "사용을 요청합니다.")
                .setPositiveButton("허용", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        proceedWebPermission(req);
                    }
                })
                .setNeutralButton("항상 허용", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        if (host.length() > 0) {
                            prefs.grantedHosts.add(host);
                            prefs.save(MainActivity.this);
                        }
                        proceedWebPermission(req);
                    }
                })
                .setNegativeButton("거부", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        req.deny();
                    }
                })
                .setCancelable(false)
                .show();
    }

    private void proceedWebPermission(PermissionRequest req) {
        List<String> need = new ArrayList<String>();
        for (String r : req.getResources()) {
            String p = androidPermFor(r);
            if (p != null && !hasPerm(p) && !need.contains(p)) need.add(p);
        }
        if (need.isEmpty()) {
            req.grant(req.getResources());
            return;
        }
        pendingWebReq = req;
        pendingWebRes = req.getResources();
        requestPermissions(need.toArray(new String[need.size()]), RC_WEBPERM);
    }

    private void askGeolocation(final String origin, final GeolocationPermissions.Callback cb) {
        final String host = Urls.host(origin);
        if (prefs.isRegisteredHost(host)) {
            proceedGeo(origin, cb);
            return;
        }
        builder().setTitle("위치 권한 요청")
                .setMessage(host + " 이(가) 현재 위치를 요청합니다.")
                .setPositiveButton("허용", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        proceedGeo(origin, cb);
                    }
                })
                .setNeutralButton("항상 허용", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        prefs.grantedHosts.add(host);
                        prefs.save(MainActivity.this);
                        proceedGeo(origin, cb);
                    }
                })
                .setNegativeButton("거부", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        cb.invoke(origin, false, false);
                    }
                })
                .setCancelable(false)
                .show();
    }

    private void proceedGeo(String origin, GeolocationPermissions.Callback cb) {
        if (hasPerm(Manifest.permission.ACCESS_FINE_LOCATION)) {
            cb.invoke(origin, true, false);
            return;
        }
        pendingGeoCb = cb;
        pendingGeoOrigin = origin;
        requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION}, RC_GEO);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (code == RC_WEBPERM && pendingWebReq != null) {
            List<String> ok = new ArrayList<String>();
            for (String r : pendingWebRes) {
                String p = androidPermFor(r);
                if (p == null || hasPerm(p)) ok.add(r);
            }
            try {
                if (ok.isEmpty()) pendingWebReq.deny();
                else pendingWebReq.grant(ok.toArray(new String[ok.size()]));
            } catch (Exception ignored) {
                // request was cancelled by the page
            }
            pendingWebReq = null;
        } else if (code == RC_GEO && pendingGeoCb != null) {
            pendingGeoCb.invoke(pendingGeoOrigin, hasPerm(Manifest.permission.ACCESS_FINE_LOCATION), false);
            pendingGeoCb = null;
        } else if (code == RC_CHECKER) {
            permissionDialog();
        } else if (code == RC_STORAGE) {
            if (!hasPerm(Manifest.permission.WRITE_EXTERNAL_STORAGE)) toast("저장공간 권한이 없어 파일 저장이 제한됩니다");
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == RC_FILE) {
            if (fileCb != null) {
                Uri[] r = null;
                if (res == RESULT_OK) r = WebChromeClient.FileChooserParams.parseResult(res, data);
                fileCb.onReceiveValue(r);
                fileCb = null;
            }
            return;
        }
        super.onActivityResult(req, res, data);
    }

    // ------------------------------------------------------------------ permission checker

    private boolean batteryOk() {
        if (Build.VERSION.SDK_INT < 23) return true;
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        return pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    private boolean overlayOk() {
        return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this);
    }

    private boolean installOk() {
        if (Build.VERSION.SDK_INT < 26) return true;
        try {
            Object r = getPackageManager().getClass().getMethod("canRequestPackageInstalls").invoke(getPackageManager());
            return Boolean.TRUE.equals(r);
        } catch (Exception e) {
            return true;
        }
    }

    private void permissionDialog() {
        final List<String> labels = new ArrayList<String>();
        final List<Runnable> acts = new ArrayList<Runnable>();
        final String[][] rt = {
                {"카메라 (화상·QR)", Manifest.permission.CAMERA},
                {"마이크", Manifest.permission.RECORD_AUDIO},
                {"위치", Manifest.permission.ACCESS_FINE_LOCATION},
                {"저장공간 (사진·파일·다운로드)", Manifest.permission.WRITE_EXTERNAL_STORAGE}};
        int missing = 0;
        for (final String[] r : rt) {
            boolean ok = hasPerm(r[1]);
            if (!ok) missing++;
            labels.add((ok ? "✔  " : "✘  ") + r[0] + (ok ? "  허용됨" : "  → 눌러서 허용"));
            acts.add(new Runnable() {
                public void run() {
                    if (hasPerm(r[1])) {
                        permissionDialog();
                    } else if (r[1].equals(Manifest.permission.ACCESS_FINE_LOCATION)) {
                        requestPermissions(new String[]{r[1], Manifest.permission.ACCESS_COARSE_LOCATION}, RC_CHECKER);
                    } else if (r[1].equals(Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
                        requestPermissions(new String[]{r[1], Manifest.permission.READ_EXTERNAL_STORAGE}, RC_CHECKER);
                    } else {
                        requestPermissions(new String[]{r[1]}, RC_CHECKER);
                    }
                }
            });
        }
        boolean b = batteryOk();
        labels.add((b ? "✔  " : "✘  ") + "배터리 최적화 제외 (항상 켜두기)" + (b ? "  허용됨" : "  → 눌러서 설정"));
        acts.add(new Runnable() {
            public void run() {
                requestBatteryExemption();
            }
        });
        boolean o = overlayOk();
        labels.add((o ? "✔  " : "✘  ") + "다른 앱 위에 표시 (부팅 시 자동 실행)" + (o ? "  허용됨" : "  → 눌러서 설정"));
        acts.add(new Runnable() {
            public void run() {
                openOverlaySettings();
            }
        });
        boolean ins = installOk();
        labels.add((ins ? "✔  " : "✘  ") + "알 수 없는 앱 설치 (자동 업데이트)" + (ins ? "  허용됨" : "  → 눌러서 설정"));
        acts.add(new Runnable() {
            public void run() {
                openInstallSettings();
            }
        });
        labels.add("모든 항목을 차례로 요청");
        acts.add(new Runnable() {
            public void run() {
                requestAllPermissions();
            }
        });
        labels.add("앱 정보 화면 열기 (시스템 설정)");
        acts.add(new Runnable() {
            public void run() {
                openAppDetails();
            }
        });
        listDialog("권한 점검" + (missing == 0 ? "" : "  (" + missing + "개 필요)"), labels, acts);
    }

    private void requestAllPermissions() {
        List<String> need = new ArrayList<String>();
        String[] all = {Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO,
                Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE};
        for (String p : all) if (!hasPerm(p)) need.add(p);
        if (!need.isEmpty() && Build.VERSION.SDK_INT >= 23) {
            requestPermissions(need.toArray(new String[need.size()]), RC_CHECKER);
        } else {
            permissionDialog();
        }
    }

    private void requestBatteryExemption() {
        if (batteryOk()) {
            toast("이미 제외되어 있습니다");
            permissionDialog();
            return;
        }
        try {
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception e2) {
                openAppDetails();
            }
        }
    }

    private void openOverlaySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            openAppDetails();
        }
    }

    private void openInstallSettings() {
        try {
            startActivity(new Intent("android.settings.MANAGE_UNKNOWN_APP_SOURCES",
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS));
            } catch (Exception e2) {
                openAppDetails();
            }
        }
    }

    private void openAppDetails() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            toast("시스템 설정을 열 수 없습니다");
        }
    }

    private void firstRunDialog() {
        builder().setTitle("처음 오셨네요")
                .setMessage("가족 대시보드처럼 항상 켜 두려면 몇 가지 권한을 허용하는 것이 좋습니다.\n"
                        + "지금 권한 점검 화면을 열까요?\n(나중에 메뉴 > 권한 점검에서도 열 수 있습니다.)")
                .setPositiveButton("권한 점검", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        permissionDialog();
                    }
                })
                .setNegativeButton("나중에", null)
                .show();
    }

    // ------------------------------------------------------------------ settings

    private String awakeLabel() {
        return prefs.keepAwake == 0 ? "항상 켜짐" : (prefs.keepAwake == 1 ? "충전 중에만 켜짐" : "시스템 설정 따름");
    }

    private void settingsDialog() {
        final List<String> labels = new ArrayList<String>();
        final List<Runnable> acts = new ArrayList<Runnable>();
        labels.add("화면 켜 두기: " + awakeLabel());
        acts.add(new Runnable() {
            public void run() {
                final String[] opts = {"항상 켜짐", "충전 중에만 켜짐", "시스템 설정 따름"};
                builder().setTitle("화면 켜 두기")
                        .setSingleChoiceItems(opts, prefs.keepAwake, new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int w) {
                                prefs.keepAwake = w;
                                prefs.save(MainActivity.this);
                                applyKeepAwake();
                                d.dismiss();
                                settingsDialog();
                            }
                        }).show();
            }
        });
        labels.add("부팅하면 자동 실행: " + (prefs.bootStart ? "켜짐" : "꺼짐"));
        acts.add(new Runnable() {
            public void run() {
                prefs.bootStart = !prefs.bootStart;
                prefs.save(MainActivity.this);
                if (prefs.bootStart && !overlayOk()) {
                    toast("Android 10 이상에서는 '다른 앱 위에 표시' 허용이 필요합니다");
                }
                settingsDialog();
            }
        });
        labels.add("시작 페이지: " + (Prefs.HOME.equals(prefs.startPage) ? "홈" : prefs.startPage));
        acts.add(new Runnable() {
            public void run() {
                sitesDialog();
            }
        });
        labels.add("밝기: " + (prefs.brightness <= 0 ? "시스템 설정 따름" : prefs.brightness + "%"));
        acts.add(new Runnable() {
            public void run() {
                brightnessDialog();
            }
        });
        labels.add("자동 새로고침(분, 0=안 함): " + prefs.refreshMin);
        acts.add(new Runnable() {
            public void run() {
                askText("자동 새로고침 (분)", "0이면 사용 안 함", String.valueOf(prefs.refreshMin),
                        InputType.TYPE_CLASS_NUMBER, new TextCb() {
                            @Override
                            public void ok(String t) {
                                prefs.refreshMin = Prefs.clamp(parseInt(t, 0), 0, 1440);
                                prefs.save(MainActivity.this);
                                h.removeCallbacks(refreshTask);
                                if (prefs.refreshMin > 0) h.postDelayed(refreshTask, prefs.refreshMin * 60000L);
                                settingsDialog();
                            }
                        });
            }
        });
        labels.add("글자 크기(%): " + prefs.zoom);
        acts.add(new Runnable() {
            public void run() {
                askText("글자 크기 (%)", "50 ~ 300", String.valueOf(prefs.zoom),
                        InputType.TYPE_CLASS_NUMBER, new TextCb() {
                            @Override
                            public void ok(String t) {
                                prefs.zoom = Prefs.clamp(parseInt(t, 100), 50, 300);
                                prefs.save(MainActivity.this);
                                applyWebPrefs();
                                settingsDialog();
                            }
                        });
            }
        });
        labels.add("PC용 화면(데스크톱 모드): " + (prefs.desktopMode ? "켜짐" : "꺼짐"));
        acts.add(new Runnable() {
            public void run() {
                prefs.desktopMode = !prefs.desktopMode;
                prefs.save(MainActivity.this);
                applyWebPrefs();
                if (!Prefs.HOME.equals(currentUrl)) web.reload();
                settingsDialog();
            }
        });
        labels.add("모서리 ☰ 버튼: " + (prefs.cornerButton ? "표시" : "숨김") + "  (숨겨도 모서리 5번 터치로 메뉴)");
        acts.add(new Runnable() {
            public void run() {
                prefs.cornerButton = !prefs.cornerButton;
                prefs.save(MainActivity.this);
                updateCorner();
                settingsDialog();
            }
        });
        labels.add("모서리 버튼 위치: " + new String[]{"오른쪽 위", "왼쪽 위", "오른쪽 아래", "왼쪽 아래"}[prefs.cornerPos]);
        acts.add(new Runnable() {
            public void run() {
                prefs.cornerPos = (prefs.cornerPos + 1) % 4;
                prefs.save(MainActivity.this);
                updateCorner();
                settingsDialog();
            }
        });
        labels.add("모서리 버튼 투명도: " + prefs.cornerOpacity + "%");
        acts.add(new Runnable() {
            public void run() {
                prefs.cornerOpacity = prefs.cornerOpacity >= 100 ? 20 : prefs.cornerOpacity + 20;
                prefs.save(MainActivity.this);
                updateCorner();
                settingsDialog();
            }
        });
        labels.add("화면 고정(다른 앱으로 못 나가게): " + (prefs.lockTask ? "켜짐" : "꺼짐"));
        acts.add(new Runnable() {
            public void run() {
                prefs.lockTask = !prefs.lockTask;
                prefs.save(MainActivity.this);
                try {
                    if (prefs.lockTask) startLockTask(); else stopLockTask();
                } catch (Exception e) {
                    toast("이 기기에서는 화면 고정을 쓸 수 없습니다");
                }
                settingsDialog();
            }
        });
        labels.add("설정 파일 위치: " + (prefs.portable ? "공용 폴더 (/sdcard/" + Config.DATA_DIR + ")" : "앱 안"));
        acts.add(new Runnable() {
            public void run() {
                if (!prefs.portable && !hasPerm(Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
                    requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE,
                            Manifest.permission.READ_EXTERNAL_STORAGE}, RC_STORAGE);
                    toast("저장공간 권한을 허용한 뒤 다시 눌러 주세요");
                    return;
                }
                boolean want = !prefs.portable;
                boolean ok = prefs.setPortable(MainActivity.this, want);
                toast(ok ? (want ? "공용 폴더에 저장합니다 (백업·복사 쉬움)" : "앱 안에 저장합니다") : "공용 폴더에 쓸 수 없습니다");
                settingsDialog();
            }
        });
        labels.add("쿠키·캐시 지우기");
        acts.add(new Runnable() {
            public void run() {
                web.clearCache(true);
                CookieManager.getInstance().removeAllCookies(null);
                toast("지웠습니다 (로그인이 풀릴 수 있습니다)");
                settingsDialog();
            }
        });
        listDialog("설정", labels, acts);
    }

    private static int parseInt(String s, int def) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return def;
        }
    }

    private void brightnessDialog() {
        final SeekBar sb = new SeekBar(this);
        sb.setMax(100);
        sb.setProgress(prefs.brightness);
        final TextView label = new TextView(this);
        label.setTextColor(Color.WHITE);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        label.setText(prefs.brightness <= 0 ? "시스템 설정 따름" : prefs.brightness + "%");
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                prefs.brightness = p;
                label.setText(p <= 0 ? "시스템 설정 따름" : p + "%");
                applyBrightness();
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                prefs.save(MainActivity.this);
            }
        });
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(12), dp(20), 0);
        box.addView(label);
        box.addView(sb);
        builder().setTitle("밝기 (0 = 시스템 설정)").setView(box)
                .setPositiveButton("확인", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        prefs.save(MainActivity.this);
                        settingsDialog();
                    }
                }).setCancelable(false).show();
    }

    // ------------------------------------------------------------------ help

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "1.0";
        }
    }

    private int versionCode() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
        } catch (Exception e) {
            return 1;
        }
    }

    private void helpDialog() {
        String msg = "Mini Browser  v" + versionName() + "  (Freeware)\n\n"
                + "제작: " + Config.AUTHOR + "\n"
                + "홈페이지: " + prefs.homepage + "\n"
                + "블로그: " + prefs.blog + "\n\n"
                + "메뉴 열기\n"
                + " • 모서리 ☰ 버튼 터치\n"
                + " • 화면 네 모서리 중 한 곳을 5번 빠르게 터치\n"
                + " • 키보드 F10 / 메뉴 키\n\n"
                + "키보드\n"
                + " • F10 메뉴 · F5 새로고침 · Ctrl+L 주소 입력\n"
                + " • Back(←) 뒤로 가기, 처음 화면에서는 메뉴\n\n"
                + "항상 켜 두기\n"
                + " • 설정 > 화면 켜 두기 > 항상 켜짐\n"
                + " • 권한 점검에서 '배터리 최적화 제외'를 허용하세요.\n\n"
                + "이 프로그램은 광고·수집 없이 자유롭게 사용하실 수 있습니다.";
        builder().setTitle("도움말")
                .setMessage(msg)
                .setPositiveButton("닫기", null)
                .setNeutralButton("블로그 열기", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        go(prefs.blog);
                    }
                })
                .setNegativeButton("홈페이지 열기", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        go(prefs.homepage);
                    }
                })
                .show();
    }

    // ------------------------------------------------------------------ downloads / update

    private void startDownload(String url, String ua, String disp, String mime) {
        if (Build.VERSION.SDK_INT >= 23 && Build.VERSION.SDK_INT < 29
                && !hasPerm(Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, RC_STORAGE);
            toast("저장공간 권한을 허용한 뒤 다시 눌러 주세요");
            return;
        }
        try {
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
            String name = URLUtil.guessFileName(url, disp, mime);
            r.setMimeType(mime);
            r.addRequestHeader("User-Agent", ua);
            String ck = CookieManager.getInstance().getCookie(url);
            if (ck != null) r.addRequestHeader("Cookie", ck);
            r.setTitle(name);
            r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
            ((DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE)).enqueue(r);
            toast("다운로드: " + name);
        } catch (Exception e) {
            toast("다운로드를 시작할 수 없습니다");
        }
    }

    private void checkUpdate(final boolean manual) {
        prefs.lastUpdateCheck = System.currentTimeMillis();
        prefs.save(this);
        if (manual) toast("업데이트를 확인합니다…");
        new Thread() {
            @Override
            public void run() {
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(Config.UPDATE_JSON + "?t="
                            + System.currentTimeMillis()).openConnection();
                    c.setConnectTimeout(8000);
                    c.setReadTimeout(8000);
                    c.setUseCaches(false);
                    if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
                    InputStream in = c.getInputStream();
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    byte[] buf = new byte[2048];
                    int n;
                    while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                    in.close();
                    JSONObject j = new JSONObject(new String(bo.toByteArray(), "UTF-8"));
                    final int code = j.getInt("versionCode");
                    final String name = j.optString("versionName", String.valueOf(code));
                    final String apk = j.optString("apk", Config.APK_URL);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (isFinishing()) return;
                            if (code > versionCode()) {
                                offerUpdate(name, apk);
                            } else if (manual) {
                                toast("최신 버전입니다 (v" + versionName() + ")");
                            }
                        }
                    });
                } catch (final Exception e) {
                    if (manual) {
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                toast("업데이트 확인 실패: " + e.getMessage());
                            }
                        });
                    }
                }
            }
        }.start();
    }

    private void offerUpdate(String name, final String apk) {
        builder().setTitle("새 버전이 있습니다")
                .setMessage("v" + name + " 을(를) 내려받아 설치할까요?\n(현재 v" + versionName() + ")")
                .setPositiveButton("업데이트", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        downloadApk(apk);
                    }
                })
                .setNegativeButton("나중에", null)
                .show();
    }

    private void downloadApk(String apk) {
        try {
            File dir = getExternalFilesDir(null);
            if (dir != null) {
                File old = new File(dir, "MiniBrowser-update.apk");
                if (old.exists()) old.delete();
            }
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(apk));
            r.setTitle("Mini Browser 업데이트");
            r.setMimeType("application/vnd.android.package-archive");
            r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            r.setDestinationInExternalFilesDir(this, null, "MiniBrowser-update.apk");
            downloadId = ((DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE)).enqueue(r);
            toast("내려받는 중… 끝나면 설치 화면이 열립니다");
        } catch (Exception e) {
            toast("내려받기를 시작할 수 없습니다");
        }
    }

    private void installDownloaded(long id) {
        try {
            DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
            Uri u = dm.getUriForDownloadedFile(id);
            if (u == null) {
                toast("내려받기에 실패했습니다");
                return;
            }
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(u, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(i);
        } catch (Exception e) {
            toast("설치 화면을 열 수 없습니다. 권한 점검에서 '알 수 없는 앱 설치'를 허용하세요");
        }
    }
}
