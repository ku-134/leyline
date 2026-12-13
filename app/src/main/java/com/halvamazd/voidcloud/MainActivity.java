package com.halvamazd.voidcloud;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.DownloadManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.DownloadListener;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileWriter;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private static final int REQ_FILE = 1001;
    private static final int[] PORTS = {8080, 8081, 8000, 5000, 8765, 9000, 3000};
    private static final String PROBE = "nahida";
    private static final String VERSION = "4.2";

    private static final int ST_OFF = 0;
    private static final int ST_CONNECTED = 1;
    private static final int ST_CONNECTING = 2;
    private static final int ST_FAIL = 3;

    private static final int MP = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WC = ViewGroup.LayoutParams.WRAP_CONTENT;

    private static final SimpleDateFormat FMT = new SimpleDateFormat("HH:mm:ss", Locale.US);

    private static class Node {
        String url;
        String host;
        int port;
        boolean local;
        int latency = -1;
        String device = "";
        String name = "";
        String engine = "";

        Node(String u) {
            url = u;
            try {
                URL url0 = new URL(u);
                host = url0.getHost();
                port = url0.getPort() > 0 ? url0.getPort() : 80;
            } catch (Exception e) {
                host = u;
                port = 8080;
            }
        }
    }

    private static class LogRow {
        long t;
        int lv;
        String msg;

        LogRow(int lv, String msg) {
            this.t = System.currentTimeMillis();
            this.lv = lv;
            this.msg = msg;
        }
    }

    private static class Tab {
        LinearLayout root;
        IconView icon;
        TextView label;
    }

    private final List<Node> nodes = new ArrayList<>();
    private final List<LogRow> logs = new ArrayList<>();
    private final Set<String> probed = new LinkedHashSet<>();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newFixedThreadPool(24);

    private String base = "";
    private boolean scanning = false;
    private String myIpCache = null;
    private int connState = ST_OFF;
    private int filter = 0;
    private int probedCount = 0;
    private boolean wantServer = false;

    private FrameLayout root;
    private View[] pages = new View[4];
    private Tab[] tabs = new Tab[4];
    private int tabIndex = 0;
    private int hapticIdx = -1;
    private Vibrator vib;
    private View tabBar;
    private FrameLayout tabFrame;
    private LinearLayout tabRow;
    private View tabIndicator;
    private float tabRowW = 0f;
    private float indX = 0f;
    private float indW = 0f;
    private float tabDownX = 0f;
    private float tabDownY = 0f;
    private float tabLastX = 0f;
    private boolean tabDragging = false;
    private boolean tabLocked = false;
    private ValueAnimator indAnim;
    private TextView headerTitle;
    private TextView headerSub;
    private FrameLayout filesPage;
    private TextView filePathTitle;
    private View fileBackBtn;
    private TextView fileSideLbl;
    private FrameLayout downloadsPage;
    private LinearLayout downloadsList;
    private boolean previewMode;
    private WebView web;
    private ValueCallback<Uri[]> fileCallback;

    private View panel;
    private View mask;
    private boolean drawerOpen = false;
    private FrameLayout subLayer;
    private WorldTree nodeTree;
    private TextView nodePill, nodeNameV, nodeIpV, nodeLat, nodeSec, nodeSrc, nodeOpenBtn;
    private View disconnectTile;
    private TextView localCount, lanCount;
    private LinearLayout localList, lanList;
    private int uptimeBase = -1;
    private int overlaySeq = 0;
    private long uptimeAt = 0;
    private TextView drawerStatus;
    private TextView drawerSub;
    private TextView drawerServerSub;
    private Widgets.PulseDot drawerDot;

    private FrameLayout overlayLayer;

    private WorldTree heroTree;
    private TextView heroStatus;
    private TextView heroName;
    private TextView heroIp;
    private TextView statA;
    private TextView statB;
    private TextView statC;
    private TextView goBtn;
    private LinearLayout homeList;
    private TextView homeCount;

    private WorldTree stageTree;
    private TextView stageTitle;
    private TextView stageSub;
    private TextView scanTitle;
    private TextView scanSub;
    private LinearLayout nodesList;
    private TextView nodesCount;

    private WorldTree logTree;
    private LinearLayout logList;
    private ScrollView logScroll;
    private LinearLayout filterRow;

    private TextView aboutNodes;
    private TextView aboutPerm;
    private boolean permOk = false;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (Build.VERSION.SDK_INT >= 21) {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
            getWindow().setStatusBarColor(Color.TRANSPARENT);
        }
        getWindow().setNavigationBarColor(Ui.BG2);
        loadNodes();
        buildUi();
        log(1, "地脉直连 v" + VERSION + " 启动");

        String last = prefs().getString("last_base", "");
        String sess = prefs().getString("session", "");
        if (!last.isEmpty() && !sess.isEmpty()) {
            tryAutoLogin(last, sess);
        } else {
            if (!last.isEmpty() && findNode(last) == null) {
                nodes.add(new Node(normalize(last)));
                saveNodes();
            }
            renderNodes();
            updateHome();
            ui.postDelayed(this::discover, 260);
        }
    }

    // ---------------- 基础 ----------------

    private int dp(float v) {
        return Ui.dpi(this, v);
    }

    private int statusBarHeight() {
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        int h = id > 0 ? getResources().getDimensionPixelSize(id) : dp(24);
        return h + dp(2);
    }

    private void press(View v) {
        v.setOnTouchListener((view, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    view.animate().scaleX(0.97f).scaleY(0.97f).setDuration(90).start();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    view.animate().scaleX(1f).scaleY(1f).setDuration(140).start();
                    break;
                default:
                    break;
            }
            return false;
        });
    }

    private SharedPreferences prefs() {
        return getSharedPreferences("leyline", MODE_PRIVATE);
    }

    private String sess() {
        return prefs().getString("session", "");
    }

    private String deviceId() {
        String d = prefs().getString("device_id", "");
        if (!d.isEmpty()) return d;
        byte[] b = new byte[8];
        new java.security.SecureRandom().nextBytes(b);
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format(Locale.US, "%02x", x & 0xFF));
        d = sb.toString();
        prefs().edit().putString("device_id", d).apply();
        return d;
    }

    private void publishIdentity() {
        try {
            java.io.File idf = new java.io.File(getExternalFilesDir(null), "leyline_device");
            String id = deviceId();
            boolean need = true;
            if (idf.exists()) {
                java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(idf));
                String old = r.readLine();
                r.close();
                need = old == null || !old.trim().equals(id);
            }
            if (need) {
                java.io.FileWriter w = new java.io.FileWriter(idf, false);
                w.write(id);
                w.close();
            }
            java.io.File nf = new java.io.File(getExternalFilesDir(null), "leyline_name");
            java.io.FileWriter w2 = new java.io.FileWriter(nf, false);
            w2.write(android.os.Build.MODEL == null ? "地脉设备" : android.os.Build.MODEL);
            w2.close();
        } catch (Exception ignored) {
        }
    }

    private LinearLayout colBox() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout rowBox() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        return l;
    }

    private View hDivider(int t) {
        View v = new View(this);
        v.setBackgroundColor(Ui.LINE);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MP, dp(1));
        p.topMargin = dp(t);
        v.setLayoutParams(p);
        return v;
    }

    private LinearLayout.LayoutParams top(int t) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MP, WC);
        p.topMargin = dp(t);
        return p;
    }

    private FrameLayout iconButton(int type, final Runnable r) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(Ui.round(this, Ui.SURF, dp(11), Ui.LINE, dp(1)));
        IconView ic = new IconView(this, type, Ui.MUTED);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(dp(19), dp(19));
        p.gravity = Gravity.CENTER;
        f.addView(ic, p);
        f.setOnClickListener(v -> r.run());
        press(f);
        return f;
    }

    private View iconSquare(int type, int sizeDp, int color) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(Ui.round(this, Ui.JADE_DIM, dp(sizeDp * 0.3f), Ui.LINE_STRONG, 0));
        IconView ic = new IconView(this, type, color);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(dp(sizeDp * 0.5f), dp(sizeDp * 0.5f));
        p.gravity = Gravity.CENTER;
        f.addView(ic, p);
        return f;
    }

    private TextView primaryButton(String text, final Runnable r) {
        TextView b = Ui.tv(this, text, 14.5f, Ui.INK, Ui.BOLD);
        b.setGravity(Gravity.CENTER);
        b.setPadding(0, dp(15), 0, dp(15));
        b.setBackground(Ui.round(this, Ui.JADE, dp(15), 0, 0));
        b.setOnClickListener(v -> r.run());
        press(b);
        return b;
    }

    private View pageHead(String title, String sub, View right) {
        LinearLayout head = rowBox();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, dp(6), 0, dp(14));
        LinearLayout col = colBox();
        col.addView(Ui.tv(this, title, 19, Ui.TEXT, Ui.BOLD));
        TextView s = Ui.tv(this, sub, 11.5f, Ui.MUTED, Ui.SANS);
        s.setPadding(0, dp(1), 0, 0);
        col.addView(s);
        head.addView(col, new LinearLayout.LayoutParams(0, WC, 1f));
        if (right != null) head.addView(right);
        return head;
    }

    private TextView chip(String label, boolean on, final int value) {
        TextView t = Ui.tv(this, label, 11.5f, on ? Ui.JADE : Ui.MUTED, on ? Ui.MED : Ui.SANS);
        t.setPadding(dp(12), dp(6), dp(12), dp(6));
        t.setBackground(Ui.round(this, on ? Ui.JADE_DIM : Ui.SURF, dp(99),
                on ? Ui.LINE_STRONG : Ui.LINE, dp(1)));
        t.setOnClickListener(v -> {
            filter = value;
            renderFilter();
            renderLogs();
        });
        return t;
    }

    private View emptyHint() {
        TextView e = Ui.tv(this, "还没有节点。点右上角扫描，或手动填地址。", 12, Ui.DIM, Ui.SANS);
        e.setPadding(dp(4), dp(8), dp(4), dp(10));
        return e;
    }

    // ---------------- 界面骨架 ----------------

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);

        LinearLayout col = colBox();
        View topPad = new View(this);
        col.addView(topPad, new LinearLayout.LayoutParams(MP, statusBarHeight()));
        FrameLayout contentHost = new FrameLayout(this);

        pages[0] = buildHome();
        pages[1] = buildNodes();
        pages[2] = buildLog();
        pages[3] = buildAbout();
        for (View v : pages) {
            contentHost.addView(v, new FrameLayout.LayoutParams(MP, MP));
        }

        col.addView(contentHost, new LinearLayout.LayoutParams(MP, 0, 1f));
        root.addView(col, new FrameLayout.LayoutParams(MP, MP));

        tabBar = buildTabs();
        int bw = Math.min(getResources().getDisplayMetrics().widthPixels - dp(28), dp(460));
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(Math.max(dp(280), bw), WC);
        tlp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        tlp.bottomMargin = dp(16);
        root.addView(tabBar, tlp);

        subLayer = new FrameLayout(this);
        subLayer.setBackgroundColor(Ui.BG);
        subLayer.setElevation(dp(30));
        subLayer.setVisibility(View.GONE);
        root.addView(subLayer, new FrameLayout.LayoutParams(MP, MP));

        overlayLayer = new FrameLayout(this);
        overlayLayer.setElevation(dp(40));
        overlayLayer.setBackgroundColor(0x99000000);
        overlayLayer.setVisibility(View.GONE);
        overlayLayer.setOnClickListener(v -> hideOverlay());
        root.addView(overlayLayer, new FrameLayout.LayoutParams(MP, MP));

        setContentView(root);
        setTab(0);
        publishIdentity();
        updateHome();
        updateStage();
        updateDrawer();
    }

    private View centeredWrap(View content) {
        FrameLayout holder = new FrameLayout(this);
        int w = Math.min(getResources().getDisplayMetrics().widthPixels, dp(760));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, WC);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        holder.addView(content, lp);
        return holder;
    }

    private View centeredFull(View content) {
        FrameLayout holder = new FrameLayout(this);
        int w = Math.min(getResources().getDisplayMetrics().widthPixels, dp(760));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, MP);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        holder.addView(content, lp);
        return holder;
    }

    private View buildHeader() {
        LinearLayout head = colBox();
        head.setBackgroundColor(Ui.BG);

        View statusPad = new View(this);
        head.addView(statusPad, new LinearLayout.LayoutParams(MP, statusBarHeight()));

        LinearLayout bar = rowBox();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(18), dp(8), dp(12), dp(14));

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.mipmap.ic_launcher);
        bar.addView(logo, new LinearLayout.LayoutParams(dp(44), dp(44)));

        LinearLayout brand = colBox();
        headerTitle = Ui.tv(this, "地脉直连", 21, Ui.TEXT, Ui.BOLD);
        headerSub = Ui.tv(this, "LEYLINE · VOIDCLOUD", 11, Ui.MUTED, Ui.MONO);
        headerSub.setLetterSpacing(0.07f);
        headerSub.setPadding(0, dp(2), 0, 0);
        brand.addView(headerTitle);
        brand.addView(headerSub);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, WC, 1f);
        blp.leftMargin = dp(12);
        bar.addView(brand, blp);

        bar.addView(iconButton(IconView.REFRESH, this::onRefresh),
                new LinearLayout.LayoutParams(dp(40), dp(40)));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(dp(40), dp(40));
        mlp.leftMargin = dp(8);
        bar.addView(iconButton(IconView.MENU, this::openDrawer), mlp);

        FrameLayout barWrap = new FrameLayout(this);
        FrameLayout.LayoutParams wlp = new FrameLayout.LayoutParams(
                Math.min(getResources().getDisplayMetrics().widthPixels, dp(760)), WC);
        wlp.gravity = Gravity.CENTER_HORIZONTAL;
        barWrap.addView(bar, wlp);
        head.addView(barWrap);

        View line = new View(this);
        line.setBackgroundColor(Ui.LINE);
        head.addView(line, new LinearLayout.LayoutParams(MP, dp(1)));
        return head;
    }

    private void updateHeader() {
        if (headerTitle == null) return;
        String[] titles = {"地脉直连", "节点", "诊断日志", "关于"};
        String[] subs = {"LEYLINE · VOIDCLOUD", "局域网中的地脉", "leyline_diag.txt",
                "VOIDCLOUD v" + VERSION};
        int i = Math.max(0, Math.min(3, tabIndex));
        headerTitle.setText(titles[i]);
        headerSub.setText(subs[i]);
    }

    private View buildHome() {
        ScrollView sc = new ScrollView(this);
        sc.setFillViewport(true);
        sc.setBackgroundColor(Ui.BG);
        LinearLayout box = colBox();
        box.setPadding(dp(18), dp(14), dp(18), dp(110));

        LinearLayout titleRow = rowBox();
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(Ui.tv(this, "主页", 22, Ui.TEXT, Ui.BOLD));
        TextView tag = Ui.tv(this, "LEYLINE", 9.5f, Ui.JADE, Ui.MONO);
        tag.setPadding(dp(8), dp(3), dp(8), dp(3));
        tag.setBackground(Ui.round(this, Ui.JADE_DIM, dp(7), Ui.LINE_STRONG, dp(1)));
        LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(WC, WC);
        tagLp.leftMargin = dp(9);
        titleRow.addView(tag, tagLp);
        box.addView(titleRow);
        TextView subtitle = Ui.tv(this, "当前链路与地脉概况", 11, Ui.MUTED, Ui.SANS);
        subtitle.setPadding(0, dp(4), 0, 0);
        box.addView(subtitle);

        heroTree = new WorldTree(this);
        box.addView(heroTree, new LinearLayout.LayoutParams(MP, dp(168)));

        heroStatus = Ui.tv(this, "未连接 · STANDBY", 11.5f, Ui.MUTED, Ui.MONO);
        heroStatus.setGravity(Gravity.CENTER);
        heroStatus.setLetterSpacing(0.12f);
        box.addView(heroStatus, top(8));

        heroName = Ui.tv(this, "无主节点", 24, Ui.TEXT, Ui.BOLD);
        heroName.setGravity(Gravity.CENTER);
        box.addView(heroName, top(6));

        heroIp = Ui.tv(this, "等待地脉应答", 12, Ui.MUTED, Ui.MONO);
        heroIp.setGravity(Gravity.CENTER);
        box.addView(heroIp, top(4));

        box.addView(hDivider(18));

        statA = statValue("0");
        statB = statValue("—");
        statC = statValue("—");
        LinearLayout stats = rowBox();
        stats.setGravity(Gravity.CENTER_VERTICAL);
        stats.setPadding(0, dp(12), 0, dp(4));
        stats.addView(statColumn(statA, "节点"));
        stats.addView(statDivider());
        stats.addView(statColumn(statB, "文件"));
        stats.addView(statDivider());
        stats.addView(statColumn(statC, "在线"));
        box.addView(stats);

        goBtn = primaryButton("寻找地脉节点", () -> {
            if (base.isEmpty()) discover();
            else showFiles();
        });
        box.addView(goBtn, top(16));

        LinearLayout sec = rowBox();
        sec.setGravity(Gravity.CENTER_VERTICAL);
        sec.setPadding(0, dp(22), 0, dp(8));
        sec.addView(Ui.tv(this, "地脉节点", 15, Ui.TEXT, Ui.BOLD),
                new LinearLayout.LayoutParams(0, WC, 1f));
        homeCount = Ui.tv(this, "0 个", 11, Ui.MUTED, Ui.MONO);
        sec.addView(homeCount);
        box.addView(sec);
        homeList = colBox();
        box.addView(homeList);
        sc.addView(centeredWrap(box), new FrameLayout.LayoutParams(MP, WC));
        return sc;
    }

    private TextView statValue(String s) {
        TextView t = Ui.tv(this, s, 17, Ui.TEXT, Ui.MONO);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private View statColumn(TextView value, String label) {
        LinearLayout c = colBox();
        c.setGravity(Gravity.CENTER);
        c.addView(value);
        TextView l = Ui.tv(this, label, 10, Ui.MUTED, Ui.SANS);
        l.setGravity(Gravity.CENTER);
        l.setPadding(0, dp(2), 0, 0);
        c.addView(l);
        c.setLayoutParams(new LinearLayout.LayoutParams(0, WC, 1f));
        return c;
    }

    private View statDivider() {
        View v = new View(this);
        v.setBackgroundColor(Ui.LINE);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(1), dp(26)));
        return v;
    }

    private View buildNodes() {
        ScrollView sc = new ScrollView(this);
        sc.setFillViewport(true);
        sc.setBackgroundColor(Ui.BG);
        LinearLayout box = colBox();
        box.setPadding(dp(18), dp(14), dp(18), dp(110));

        LinearLayout titleRow = rowBox();
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(Ui.tv(this, "节点", 22, Ui.TEXT, Ui.BOLD));
        TextView tag = Ui.tv(this, "NODES", 9.5f, Ui.JADE, Ui.MONO);
        tag.setPadding(dp(8), dp(3), dp(8), dp(3));
        tag.setBackground(Ui.round(this, Ui.JADE_DIM, dp(7), Ui.LINE_STRONG, dp(1)));
        LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(WC, WC);
        tagLp.leftMargin = dp(9);
        titleRow.addView(tag, tagLp);
        titleRow.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        nodeOpenBtn = Ui.tv(this, "未开放", 11, Ui.MUTED, Ui.MED);
        nodeOpenBtn.setGravity(Gravity.CENTER);
        nodeOpenBtn.setPadding(dp(12), dp(6), dp(12), dp(6));
        nodeOpenBtn.setBackground(Ui.round(this, Ui.SURF, dp(99), Ui.LINE, dp(1)));
        nodeOpenBtn.setOnClickListener(v -> toggleOwnNode());
        titleRow.addView(nodeOpenBtn);
        box.addView(titleRow);
        TextView subtitle = Ui.tv(this, "本机与局域网里的地脉", 11, Ui.MUTED, Ui.SANS);
        subtitle.setPadding(0, dp(4), 0, dp(0));
        box.addView(subtitle);

        LinearLayout body = colBox();
        LinearLayout head = rowBox();
        head.setGravity(Gravity.CENTER_VERTICAL);
        nodeTree = new WorldTree(this);
        head.addView(nodeTree, new LinearLayout.LayoutParams(dp(72), dp(72)));
        LinearLayout info = colBox();
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, WC, 1f);
        ilp.leftMargin = dp(10);
        head.addView(info, ilp);
        LinearLayout pillRow = rowBox();
        pillRow.setGravity(Gravity.CENTER_VERTICAL);
        View dot = new View(this);
        dot.setBackground(Ui.circle(Ui.DIM));
        pillRow.addView(dot, new LinearLayout.LayoutParams(dp(7), dp(7)));
        nodePill = Ui.tv(this, "未连接", 11, Ui.MUTED, Ui.MED);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(WC, WC);
        plp.leftMargin = dp(6);
        pillRow.addView(nodePill, plp);
        info.addView(pillRow);
        nodeNameV = Ui.tv(this, "无主节点", 17, Ui.TEXT, Ui.BOLD);
        nodeNameV.setSingleLine(true);
        nodeNameV.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(nodeNameV, top(4));
        nodeIpV = Ui.tv(this, "等待地脉应答", 11.5f, Ui.MUTED, Ui.MONO);
        info.addView(nodeIpV, top(2));
        body.addView(head);

        body.addView(hDivider(12));
        LinearLayout metrics = rowBox();
        metrics.setPadding(0, dp(10), 0, 0);
        nodeLat = statValue("–");
        nodeSec = statValue("–");
        nodeSrc = statValue("–");
        metrics.addView(statColumn(nodeLat, "延迟"));
        metrics.addView(statDivider());
        metrics.addView(statColumn(nodeSec, "通道"));
        metrics.addView(statDivider());
        metrics.addView(statColumn(nodeSrc, "来源"));
        body.addView(metrics);
        box.addView(body, top(18));

        LinearLayout acts = rowBox();
        acts.setPadding(0, dp(10), 0, 0);
        acts.addView(actionTile(IconView.SCAN, "扫描局域网", this::discover, true, false),
                new LinearLayout.LayoutParams(0, WC, 1f));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(0, WC, 1f);
        alp.leftMargin = dp(8);
        acts.addView(actionTile(IconView.PLUS, "手动地址", this::showManualOverlay, false, false), alp);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, WC, 1f);
        blp.leftMargin = dp(8);
        disconnectTile = actionTile(IconView.X, "断开连接", this::disconnect, false, true);
        acts.addView(disconnectTile, blp);
        box.addView(acts);

        scanTitle = Ui.tv(this, "待机中", 11.5f, Ui.MUTED, Ui.MED);
        scanSub = Ui.tv(this, "点上面的扫描按钮", 10.5f, Ui.DIM, Ui.SANS);
        LinearLayout scanRow = rowBox();
        scanRow.setGravity(Gravity.CENTER);
        scanRow.setPadding(0, dp(10), 0, 0);
        scanRow.addView(scanTitle);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(WC, WC);
        slp.leftMargin = dp(8);
        scanRow.addView(scanSub, slp);
        box.addView(scanRow);

        LinearLayout sec1 = rowBox();
        sec1.setGravity(Gravity.CENTER_VERTICAL);
        sec1.setPadding(0, dp(18), 0, dp(8));
        sec1.addView(Ui.tv(this, "设备", 13.5f, Ui.TEXT, Ui.BOLD),
                new LinearLayout.LayoutParams(0, WC, 1f));
        localCount = Ui.tv(this, "0", 11, Ui.MUTED, Ui.MONO);
        sec1.addView(localCount);
        box.addView(sec1);
        localList = colBox();
        box.addView(localList);

        box.addView(hDivider(18));



        sc.addView(centeredWrap(box), new FrameLayout.LayoutParams(MP, WC));
        return sc;
    }

    private View actionTile(int icon, String label, final Runnable r, boolean primary, boolean danger) {
        int tint = danger ? Ui.DANGER : (primary ? Ui.JADE : Ui.MUTED);
        LinearLayout t = colBox();
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(4), dp(11), dp(4), dp(9));
        t.setBackground(Ui.round(this, danger ? 0x14FF7A7A : (primary ? 0x263BE0A0 : Ui.SURF), dp(16),
                danger ? 0x44FF7A7A : (primary ? 0x663BE0A0 : Ui.LINE), dp(1)));
        FrameLayout ic = new FrameLayout(this);
        ic.setBackground(Ui.circle(danger ? 0x1AFF7A7A : (primary ? Ui.JADE_DIM : Ui.SURF2)));
        IconView iv = new IconView(this, icon, tint);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(dp(18), dp(18));
        ilp.gravity = Gravity.CENTER;
        ic.addView(iv, ilp);
        t.addView(ic, new LinearLayout.LayoutParams(dp(38), dp(38)));
        TextView lb = Ui.tv(this, label, 11.5f, tint, Ui.MED);
        lb.setGravity(Gravity.CENTER);
        lb.setPadding(0, dp(7), 0, 0);
        t.addView(lb, new LinearLayout.LayoutParams(MP, WC));
        t.setOnClickListener(v -> r.run());
        press(t);
        return t;
    }

    private View buildLog() {
        LinearLayout page = colBox();
        page.setPadding(dp(18), dp(10), dp(18), dp(92));

        LinearLayout topRow = rowBox();
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        topRow.setPadding(0, 0, 0, dp(10));
        topRow.addView(Ui.tv(this, "实时状态", 11, Ui.MUTED, Ui.MONO),
                new LinearLayout.LayoutParams(0, WC, 1f));
        FrameLayout mini = new FrameLayout(this);
        logTree = new WorldTree(this);
        mini.addView(logTree, new FrameLayout.LayoutParams(dp(36), dp(36)));
        topRow.addView(mini, new LinearLayout.LayoutParams(dp(36), dp(36)));
        page.addView(topRow);

        filterRow = rowBox();
        filterRow.setPadding(0, 0, 0, dp(12));
        page.addView(filterRow);

        logScroll = new ScrollView(this);
        logScroll.setBackground(Ui.round(this, Ui.LOG_BG, dp(15), Ui.LINE, dp(1)));
        logList = colBox();
        logList.setPadding(dp(11), dp(10), dp(11), dp(12));
        logScroll.addView(logList, new FrameLayout.LayoutParams(MP, WC));

        page.addView(logScroll, new LinearLayout.LayoutParams(MP, 0, 1f));

        TextView tip = Ui.tv(this, "日志只写本机，不上传。", 10.5f, Ui.DIM, Ui.SANS);
        tip.setGravity(Gravity.CENTER);
        tip.setPadding(0, dp(10), 0, dp(4));
        page.addView(tip);
        return centeredFull(page);
    }

    private String knownNodesText() {
        if (nodes.isEmpty()) return "还没发现节点。\n\n去「节点」页点一下扫描局域网。";
        StringBuilder sb = new StringBuilder();
        for (Node n : nodes) {
            sb.append(n.host).append(":").append(n.port);
            sb.append("\n");
        }
        return sb.toString().trim();
    }
    private View detailCard(String text) {
        LinearLayout card = colBox();
        card.setPadding(dp(2), dp(2), dp(2), dp(2));
        TextView t = Ui.tv(this, text, 13, Ui.MUTED, Ui.SANS);
        t.setLineSpacing(dp(5), 1f);
        card.addView(t);
        return card;
    }
    private boolean subVisible() {
        return subLayer != null && subLayer.getVisibility() == View.VISIBLE;
    }
    private void openSubPage(String title, String sub, View body) {
        if (subLayer == null) return;
        subLayer.removeAllViews();
        LinearLayout col = colBox();
        col.setBackgroundColor(Ui.BG);
        View pad = new View(this);
        col.addView(pad, new LinearLayout.LayoutParams(MP, statusBarHeight()));
        LinearLayout bar = rowBox();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(14), dp(8), dp(14), dp(8));
        bar.addView(iconButton(IconView.BACK, this::closeSubPage), new LinearLayout.LayoutParams(dp(38), dp(38)));
        LinearLayout tt = colBox();
        tt.setPadding(dp(10), 0, 0, 0);
        tt.addView(Ui.tv(this, title, 14, Ui.TEXT, Ui.BOLD));
        TextView st = Ui.tv(this, sub, 10.5f, Ui.MUTED, Ui.MONO);
        st.setPadding(0, dp(2), 0, 0);
        tt.addView(st);
        bar.addView(tt, new LinearLayout.LayoutParams(0, WC, 1f));
        col.addView(bar);
        View line = new View(this);
        line.setBackgroundColor(Ui.LINE);
        col.addView(line, new LinearLayout.LayoutParams(MP, dp(1)));
        ScrollView sc = new ScrollView(this);
        sc.setFillViewport(true);
        LinearLayout wrap = colBox();
        wrap.setPadding(dp(16), dp(16), dp(16), dp(30));
        wrap.addView(body, new LinearLayout.LayoutParams(MP, WC));
        sc.addView(centeredWrap(wrap), new FrameLayout.LayoutParams(MP, WC));
        col.addView(sc, new LinearLayout.LayoutParams(MP, 0, 1f));
        subLayer.addView(col, new FrameLayout.LayoutParams(MP, MP));
        subLayer.bringToFront();
        subLayer.setVisibility(View.VISIBLE);
        hideTabBar();
        subLayer.setAlpha(0f);
        subLayer.setTranslationX(dp(30));
        subLayer.post(() -> {
            subLayer.animate().alpha(1f).translationX(0f).setDuration(240)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        });
    }
    private void closeSubPage() {
        if (!subVisible()) return;
        final FrameLayout v = subLayer;
        v.animate().alpha(0f).translationX(dp(26)).setDuration(190)
                .setInterpolator(new android.view.animation.AccelerateInterpolator())
                .withEndAction(() -> {
                    v.setVisibility(View.GONE);
                    v.removeAllViews();
                    v.setAlpha(1f);
                    v.setTranslationX(0f);
                    boolean busy = (filesPage != null && filesPage.getVisibility() == View.VISIBLE)
                            || (downloadsPage != null && downloadsPage.getVisibility() == View.VISIBLE);
                    if (!busy) showTabBar();
                }).start();
    }
    private void slideIn(View v) {
        if (v == null) return;
        v.setVisibility(View.VISIBLE);
        v.setAlpha(0f);
        v.setTranslationX(dp(30));
        v.animate().alpha(1f).translationX(0f).setDuration(240)
                .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
    }
    private void slideOut(final View v, final Runnable end) {
        if (v == null || v.getVisibility() != View.VISIBLE) {
            if (end != null) end.run();
            return;
        }
        v.animate().alpha(0f).translationX(dp(24)).setDuration(190)
                .setInterpolator(new android.view.animation.AccelerateInterpolator())
                .withEndAction(() -> {
                    v.setVisibility(View.GONE);
                    v.setAlpha(1f);
                    v.setTranslationX(0f);
                    if (end != null) end.run();
                }).start();
    }
    private final Runnable liveTick = new Runnable() {
        @Override
        public void run() {
            updateNodeHero();
            updateHome();
            updateDrawer();
            updateStage();
            if (!base.isEmpty() && uptimeBase >= 0 && uptimeAt > 0 && statC != null) {
                int sec = (int) (uptimeBase + (SystemClock.elapsedRealtime() - uptimeAt) / 1000);
                statC.setText(fmtUptime(sec));
            }
            ui.postDelayed(this, 1000);
        }
    };
    private final Runnable livePoll = new Runnable() {
        @Override
        public void run() {
            if (!base.isEmpty()) refreshStats();
            ui.postDelayed(this, 8000);
        }
    };
    private void hideTabBar() {
        if (tabBar == null || tabBar.getVisibility() != View.VISIBLE) return;
        tabBar.animate().cancel();
        float dy = (tabBar.getHeight() > 0 ? tabBar.getHeight() : dp(96)) + dp(28);
        tabBar.animate().translationY(dy).alpha(0f).setDuration(200)
                .setInterpolator(new android.view.animation.AccelerateInterpolator())
                .withEndAction(() -> {
                    tabBar.setVisibility(View.GONE);
                    tabBar.setTranslationY(0f);
                    tabBar.setAlpha(1f);
                }).start();
    }

    private void showTabBar() {
        if (tabBar == null || tabBar.getVisibility() == View.VISIBLE) return;
        tabBar.animate().cancel();
        tabBar.setVisibility(View.VISIBLE);
        tabBar.setTranslationY(dp(96));
        tabBar.setAlpha(0f);
        tabBar.animate().translationY(0f).alpha(1f).setDuration(220)
                .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
    }

    private void startLive() {
        ui.removeCallbacks(liveTick);
        ui.removeCallbacks(livePoll);
        ui.post(liveTick);
        ui.postDelayed(livePoll, 6000);
    }
    private void stopLive() {
        ui.removeCallbacks(liveTick);
        ui.removeCallbacks(livePoll);
    }
    private View buildAbout() {
        ScrollView sc = new ScrollView(this);
        sc.setFillViewport(true);
        sc.setBackgroundColor(Ui.BG);
        LinearLayout box = colBox();
        box.setPadding(dp(18), dp(4), dp(18), dp(110));

        LinearLayout hero = colBox();
        hero.setGravity(Gravity.CENTER);
        hero.setPadding(0, dp(18), 0, dp(6));
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.mipmap.ic_launcher);
        hero.addView(logo, new LinearLayout.LayoutParams(dp(92), dp(92)));
        hero.addView(Ui.tv(this, "地脉直连", 21, Ui.TEXT, Ui.BOLD), top(14));
        TextView ver = Ui.tv(this, "VOIDCLOUD v" + VERSION + " · LEYLINE", 11, Ui.MUTED, Ui.MONO);
        ver.setLetterSpacing(0.06f);
        hero.addView(ver, top(3));
        TextView desc = Ui.tv(this, "把手机变成只认专属客户端的局域网文件站。\n只走局域网，不出公网。", 12.5f, Ui.MUTED, Ui.SANS);
        desc.setGravity(Gravity.CENTER);
        desc.setLineSpacing(dp(3), 1f);
        hero.addView(desc, top(12));
        box.addView(hero);

        LinearLayout list = colBox();
        list.setBackground(Ui.round(this, Ui.SURF, dp(16), Ui.LINE, dp(1)));
        View rowProto = aboutRow(IconView.LINK, "协议", "Leyline v2");
        rowProto.setOnClickListener(v -> openSubPage("协议", "LEYLINE · PROTOCOL",
                detailCard("Leyline v2\n\n三步握手：ping → handshake → auth。\n认证后拿到 7 天会话，下载链接一次性签发。\n口令与设备名都能由服务端配置。")));
        list.addView(rowProto);
        list.addView(aboutDivider());
        View rowPort = aboutRow(IconView.NODE, "端口", String.valueOf(ServerService.port()));
        rowPort.setOnClickListener(v -> openSubPage("端口", "LISTEN PORT",
                detailCard("HTTP 服务监听 " + ServerService.port() + "。\n\n只在局域网内可达，不映射公网。端口改在服务端脚本里。")));
        list.addView(rowPort);
        aboutNodes = Ui.tv(this, "0 个", 11.5f, Ui.MUTED, Ui.MONO);
        View rowKnow = aboutRowValue(IconView.SCAN, "已知节点", aboutNodes);
        rowKnow.setOnClickListener(v -> openSubPage("已知节点", "DISCOVERED", detailCard(knownNodesText())));
        list.addView(rowKnow);
        View rowRoot = aboutRow(IconView.HOME, "存储根目录", "/sdcard");
        rowRoot.setOnClickListener(v -> openSubPage("存储根目录", "ROOT PATH",
                detailCard("对外暴露的根目录是 /sdcard。\n\n文件站只能在本机这一层下面活动，不会越界。")));
        list.addView(rowRoot);
        list.addView(aboutDivider());
        list.addView(drawerItem(IconView.REFRESH, "下载管理", "查看并打开 App 下载的文件", this::showDownloadsPage, false));
        list.addView(aboutDivider());
        aboutPerm = Ui.tv(this, "未授予", 11.5f, Ui.GOLD, Ui.MONO);
        View rowPerm = aboutRowValue(IconView.LOCK, "存储权限", aboutPerm);
        rowPerm.setOnClickListener(v -> openSubPage("存储权限", "ALL FILES ACCESS",
                detailCard(hasAllFiles() ? "已授予「所有文件访问权限」，文件站可以读取 /sdcard 下的内容。" : "还没授予「所有文件访问权限」。\n\n去系统设置 → 应用 → 地脉直连 → 权限，打开文件管理相关开关，回来后重新进这个页面确认。")));
        list.addView(rowPerm);
        list.addView(aboutDivider());
        View rowRepo = aboutRow(IconView.INFO, "开源仓库", "github/ku-134/leyline");
        rowRepo.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/ku-134/leyline")));
            } catch (Exception e) {
                Toast.makeText(this, "没有可以打开网页的应用", Toast.LENGTH_SHORT).show();
            }
        });
        list.addView(rowRepo);
        box.addView(list, top(22));

        TextView foot = Ui.tv(this, "世界树之下，所有相遇都算数。", 10.5f, Ui.DIM, Ui.SANS);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, dp(26), 0, dp(10));
        box.addView(foot);

        sc.addView(centeredWrap(box), new FrameLayout.LayoutParams(MP, WC));
        return sc;
    }

    private View aboutRow(int icon, String key, String value) {
        TextView v = Ui.tv(this, value, 11.5f, Ui.MUTED, Ui.MONO);
        return aboutRowValue(icon, key, v);
    }

    private View aboutRowValue(int icon, String key, View value) {
        LinearLayout row = rowBox();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(12), dp(14), dp(12));
        row.addView(iconSquare(icon, 30, Ui.JADE));
        TextView k = Ui.tv(this, key, 13, Ui.TEXT, Ui.MED);
        LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(0, WC, 1f);
        klp.leftMargin = dp(11);
        row.addView(k, klp);
        row.addView(value);
        row.addView(new IconView(this, IconView.CHEV, Ui.DIM),
                new LinearLayout.LayoutParams(dp(14), dp(14)));
        return row;
    }

    private View aboutDivider() {
        View v = new View(this);
        v.setBackgroundColor(Ui.LINE);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MP, dp(1));
        p.leftMargin = dp(14);
        p.rightMargin = dp(14);
        v.setLayoutParams(p);
        return v;
    }

    private final Runnable tabLongPress = () -> enterTabDrag(true);

    private View buildTabs() {
        tabFrame = new FrameLayout(this);
        tabFrame.setPadding(dp(6), dp(6), dp(6), dp(6));
        tabFrame.setBackground(Ui.round(this, 0xF50C1913, dp(30), Ui.LINE_STRONG, dp(1)));
        tabFrame.setElevation(dp(12));
        tabFrame.setClipChildren(false);
        tabFrame.setClipToPadding(false);

        tabIndicator = new View(this);
        tabIndicator.setBackground(Ui.round(this, 0x2E3BE0A0, dp(22), Ui.LINE_STRONG, 0));
        tabIndicator.setAlpha(0f);
        tabFrame.addView(tabIndicator, new FrameLayout.LayoutParams(dp(40), dp(40)));

        tabRow = rowBox();

        String[] names = {"主页", "节点", "日志", "我的"};
        int[] icons = {IconView.HOME, IconView.NODE, IconView.LOG, IconView.USER};

        for (int i = 0; i < 4; i++) {
            Tab tab = new Tab();
            tab.root = colBox();
            tab.root.setGravity(Gravity.CENTER);
            tab.root.setPadding(dp(4), dp(9), dp(4), dp(7));
            tab.icon = new IconView(this, icons[i], Ui.DIM);
            tab.label = Ui.tv(this, names[i], 11.5f, Ui.DIM, Ui.MED);
            tab.label.setGravity(Gravity.CENTER);
            tab.label.setIncludeFontPadding(false);
            tab.label.setPadding(0, dp(4), 0, 0);
            tab.root.addView(tab.icon, new LinearLayout.LayoutParams(dp(22), dp(22)));
            tab.root.addView(tab.label, new LinearLayout.LayoutParams(MP, WC));
            tabs[i] = tab;
            tabRow.addView(tab.root, new LinearLayout.LayoutParams(0, WC, 1f));
        }
        tabRow.setOnTouchListener(this::onTabTouch);
        tabFrame.addView(tabRow, new FrameLayout.LayoutParams(MP, WC));

        tabRow.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or2, ob) -> {
            float w = r - l;
            if (w <= 0) return;
            boolean first = tabRowW <= 0;
            if (!first && Math.abs(w - tabRowW) < 0.5f) return;
            tabRowW = w;
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) tabIndicator.getLayoutParams();
            lp.width = Math.round(w / 4f);
            lp.height = b - t;
            tabIndicator.setLayoutParams(lp);
            indW = w / 4f;
            indX = Math.max(0f, tabIndex * indW);
            if (first) {
                applyIndicator(indX, indW);
                tabIndicator.animate().alpha(1f).setDuration(220).start();
            } else {
                slideIndicatorTo(tabIndex);
            }
        });
        return tabFrame;
    }

    // ---------------- 底部滑块 ----------------

    private boolean onTabTouch(View v, MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                tabDownX = e.getX();
                tabDownY = e.getY();
                tabLastX = tabDownX;
                tabDragging = false;
                tabLocked = false;
                hapticIdx = -1;
                ui.removeCallbacks(tabLongPress);
                ui.postDelayed(tabLongPress, 320);
                return true;
            case MotionEvent.ACTION_MOVE:
                tabLastX = e.getX();
                float dx = tabLastX - tabDownX;
                float dy = e.getY() - tabDownY;
                if (tabDragging) {
                    dragIndicatorTo(tabLastX);
                } else if (Math.abs(dx) > dp(8) && Math.abs(dx) > Math.abs(dy)) {
                    // 直接横向滑动就接管：滑块跟着手指走，不必等长按
                    enterTabDrag(false);
                    dragIndicatorTo(tabLastX);
                }
                return true;
            case MotionEvent.ACTION_UP:
                ui.removeCallbacks(tabLongPress);
                if (tabDragging) {
                    settleTabs(true);
                } else if (!tabLocked && tabRowW > 0) {
                    float slot = tabRowW / 4f;
                    int idx = (int) Math.floor(tabLastX / slot);
                    setTab(Math.max(0, Math.min(3, idx)));
                }
                tabLocked = false;
                return true;
            case MotionEvent.ACTION_CANCEL:
                ui.removeCallbacks(tabLongPress);
                tabLocked = false;
                if (tabDragging) settleTabs(false);
                return true;
            default:
                return true;
        }
    }

    private void enterTabDrag(boolean lift) {
        if (tabRowW <= 0 || tabDragging) return;
        tabDragging = true;
        tabLocked = true;
        ui.removeCallbacks(tabLongPress);
        float slot = tabRowW / 4f;
        float x = clamp(tabDownX - slot / 2f, 0f, tabRowW - slot);
        tabFrame.animate().translationY(-dp(lift ? 5 : 3)).setDuration(140).start();
        tabIndicator.animate().scaleX(1.14f).scaleY(1.14f).setDuration(150).start();
        if (lift) tabRow.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        animateIndicator(x, slot, lift ? 150 : 120, null);
    }

    private void dragIndicatorTo(float fingerX) {
        if (tabRowW <= 0) return;
        if (indAnim != null) {
            ValueAnimator old = indAnim;
            indAnim = null;
            old.cancel();
        }
        float slot = tabRowW / 4f;
        float x = clamp(fingerX - slot / 2f, 0f, tabRowW - slot);
        applyIndicator(x, slot);
        int prospect = Math.max(0, Math.min(3, Math.round(x / slot)));
        if (prospect == tabIndex) {
            hapticIdx = -1;
        } else if (prospect != hapticIdx) {
            hapticIdx = prospect;
            tickHaptic();
        }
    }
    public boolean isTabHapticEnabled() {
        return prefs().getBoolean("tab_haptic", true);
    }
    public void setTabHapticEnabled(boolean on) {
        prefs().edit().putBoolean("tab_haptic", on).apply();
    }
    private void tickHaptic() {
        if (!isTabHapticEnabled()) return;
        try {
            if (vib == null) vib = (Vibrator) getSystemService(VIBRATOR_SERVICE);
            if (vib != null && vib.hasVibrator()) {
                if (Build.VERSION.SDK_INT >= 26) {
                    int amp = vib.hasAmplitudeControl() ? 170 : VibrationEffect.DEFAULT_AMPLITUDE;
                    vib.vibrate(VibrationEffect.createOneShot(26, amp));
                } else {
                    vib.vibrate(26);
                }
                return;
            }
        } catch (Throwable ignored) {
        }
        try {
            tabRow.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY,
                    HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
        } catch (Throwable ignored) {
        }
    }

    private void settleTabs(boolean commit) {
        tabDragging = false;
        if (tabFrame != null) tabFrame.animate().translationY(0f).setDuration(180).start();
        if (tabIndicator != null) tabIndicator.animate().scaleX(1f).scaleY(1f).setDuration(190).start();
        if (tabRowW <= 0) return;
        float slot = tabRowW / 4f;
        int idx = Math.round(indX / slot);
        if (!commit) idx = tabIndex;
        final int target = Math.max(0, Math.min(3, idx));
        animateIndicator(target * slot, slot, 190, () -> setTab(target));
    }

    private void slideIndicatorTo(int i) {
        if (tabRowW <= 0) return;
        float slot = tabRowW / 4f;
        animateIndicator(i * slot, slot, 280, null);
    }

    private void applyIndicator(float x, float w) {
        indX = x;
        indW = w;
        if (tabIndicator == null) return;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) tabIndicator.getLayoutParams();
        int wi = Math.max(1, Math.round(w));
        if (lp.width != wi) {
            lp.width = wi;
            tabIndicator.setLayoutParams(lp);
        }
        tabIndicator.setTranslationX(x);
        paintTabs();
    }

    private void paintTabs() {
        if (tabRowW <= 0) return;
        float slot = tabRowW / 4f;
        for (int i = 0; i < 4; i++) {
            if (tabs[i] == null) continue;
            float a = i * slot;
            float b = a + slot;
            float ov = Math.min(b, indX + indW) - Math.max(a, indX);
            float t = Math.max(0f, Math.min(1f, ov / Math.min(slot, Math.max(1f, indW))));
            if (i == tabIndex) t = Math.max(t, 0.34f);
            tabs[i].icon.setColor(blend(Ui.DIM, Ui.JADE, t));
            tabs[i].icon.setScaleX(0.9f + 0.12f * t);
            tabs[i].icon.setScaleY(0.9f + 0.12f * t);
            tabs[i].label.setTextColor(blend(Ui.DIM, Ui.JADE, t * 0.95f));
            tabs[i].label.setAlpha(0.7f + 0.3f * t);
        }
    }

    private int blend(int c1, int c2, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int r = (int) (Color.red(c1) + (Color.red(c2) - Color.red(c1)) * t);
        int g = (int) (Color.green(c1) + (Color.green(c2) - Color.green(c1)) * t);
        int b = (int) (Color.blue(c1) + (Color.blue(c2) - Color.blue(c1)) * t);
        int a = (int) (Color.alpha(c1) + (Color.alpha(c2) - Color.alpha(c1)) * t);
        return Color.argb(a, r, g, b);
    }

    private float clamp(float v, float lo, float hi) {
        if (hi <= lo) return lo;
        return v < lo ? lo : (v > hi ? hi : v);
    }

    private void animateIndicator(final float tx, final float tw, long dur, final Runnable end) {
        if (indAnim != null) {
            ValueAnimator old = indAnim;
            indAnim = null;
            old.cancel();
        }
        final float sx = indX;
        final float sw = indW;
        if (tabRowW <= 0 || dur <= 0) {
            applyIndicator(tx, tw);
            if (end != null) end.run();
            return;
        }
        final ValueAnimator v = ValueAnimator.ofFloat(0f, 1f);
        v.setDuration(dur);
        v.setInterpolator(new android.view.animation.DecelerateInterpolator(1.7f));
        v.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            applyIndicator(sx + (tx - sx) * t, sw + (tw - sw) * t);
        });
        v.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator a) {
                if (indAnim != v) return;
                indAnim = null;
                if (end != null) end.run();
            }
        });
        indAnim = v;
        v.start();
    }

    private void setTab(int i) {
        boolean changed = tabIndex != i;
        tabIndex = i;
        slideIndicatorTo(i);
        for (int k = 0; k < 4; k++) {
            boolean on = k == i;
            if (on) {
                pages[k].setVisibility(View.VISIBLE);
                if (changed) {
                    pages[k].setAlpha(0f);
                    pages[k].setTranslationY(dp(12));
                    pages[k].animate().alpha(1f).translationY(0f).setDuration(260).start();
                }
            } else {
                pages[k].setVisibility(View.GONE);
            }
        }
        if (i == 2) {
            renderFilter();
            renderLogs();
        }
        updateHeader();
        hideFiles();
        updateStage();
        updateHome();
        updateDrawer();
    }

    // ---------------- 抽屉 ----------------

    private View buildDrawer() {
        LinearLayout holder = colBox();
        holder.setBackgroundColor(0xFF0C1A15);

        LinearLayout head = colBox();
        head.setPadding(dp(22), dp(54), dp(22), dp(18));
        head.setBackground(Ui.grad(this, 0x223BE0A0, 0xFF0C1A15, 0, 0, 0));

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.mipmap.ic_launcher);
        head.addView(logo, new LinearLayout.LayoutParams(dp(56), dp(56)));
        head.addView(Ui.tv(this, "地脉直连", 16, Ui.TEXT, Ui.BOLD), top(10));
        drawerSub = Ui.tv(this, "LEYLINE · v" + VERSION, 10.5f, Ui.MUTED, Ui.MONO);
        head.addView(drawerSub, top(2));

        LinearLayout st = rowBox();
        st.setGravity(Gravity.CENTER_VERTICAL);
        st.setPadding(0, dp(8), 0, 0);
        drawerDot = new Widgets.PulseDot(this, Ui.DIM);
        st.addView(drawerDot, new LinearLayout.LayoutParams(dp(14), dp(14)));
        drawerStatus = Ui.tv(this, "未连接", 11, Ui.MUTED, Ui.MED);
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(WC, WC);
        stlp.leftMargin = dp(6);
        st.addView(drawerStatus, stlp);
        head.addView(st);
        holder.addView(head);

        LinearLayout menu = colBox();
        menu.setPadding(dp(12), dp(4), dp(12), 0);

        TextView[] serverSub = new TextView[1];
        menu.addView(drawerItemEx(IconView.SCAN, "本机节点", "未开启 · 点一下让手机自己当节点",
                this::toggleServer, ServerService.isRunning(), serverSub));
        drawerServerSub = serverSub[0];

        menu.addView(drawerItem(IconView.REFRESH, "扫描局域网", "找找同网段里的其他地脉", this::discover, false));
        menu.addView(drawerItem(IconView.PLUS, "手动地址", "对方没被扫到的时候", this::showManualOverlay, false));
        menu.addView(drawerItem(IconView.LINK, "进入文件站", "打开这台节点的页面", this::showFiles, false));

        View line = new View(this);
        line.setBackgroundColor(Ui.LINE);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(MP, dp(1));
        llp.leftMargin = dp(12);
        llp.rightMargin = dp(12);
        llp.topMargin = dp(8);
        llp.bottomMargin = dp(8);
        line.setLayoutParams(llp);
        menu.addView(line);

        menu.addView(drawerItem(IconView.X, "断开连接", "清掉会话，回到主页", this::disconnect, false));

        holder.addView(menu, new LinearLayout.LayoutParams(MP, 0, 1f));

        TextView foot = Ui.tv(this, "只走局域网，不出公网。", 10, 0xFF3E5346, Ui.SANS);
        foot.setPadding(dp(22), dp(14), dp(22), dp(20));
        holder.addView(foot);
        return holder;
    }

    private View drawerItem(int icon, String title, String sub, final Runnable r, boolean active) {
        return drawerItemEx(icon, title, sub, r, active, null);
    }

    private View drawerItemEx(int icon, String title, String sub, final Runnable r,
                              boolean active, TextView[] outSub) {
        LinearLayout row = rowBox();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(13), dp(11), dp(13), dp(11));
        row.setBackground(Ui.round(this, active ? Ui.JADE_DIM : 0x00000000, dp(12), 0, 0));

        FrameLayout icBox = new FrameLayout(this);
        IconView ic = new IconView(this, icon, active ? Ui.JADE : Ui.MUTED);
        FrameLayout.LayoutParams ip = new FrameLayout.LayoutParams(dp(18), dp(18));
        ip.gravity = Gravity.CENTER;
        icBox.addView(ic, ip);
        row.addView(icBox, new LinearLayout.LayoutParams(dp(24), dp(24)));

        LinearLayout col = colBox();
        col.addView(Ui.tv(this, title, 13, Ui.TEXT, Ui.MED));
        TextView s = Ui.tv(this, sub, 10, Ui.DIM, Ui.SANS);
        s.setPadding(0, dp(1), 0, 0);
        col.addView(s);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, WC, 1f);
        clp.leftMargin = dp(11);
        row.addView(col, clp);
        if (outSub != null && outSub.length > 0) outSub[0] = s;

        row.setOnClickListener(v -> {
            closeDrawer();
            ui.postDelayed(r, 160);
        });
        return row;
    }

    private void openDrawer() {
        if (drawerOpen) return;
        drawerOpen = true;
        int w = panel.getWidth() > 0 ? panel.getWidth()
                : (int) (getResources().getDisplayMetrics().widthPixels * 0.80f);
        panel.setVisibility(View.VISIBLE);
        panel.setTranslationX(-w);
        mask.setVisibility(View.VISIBLE);
        mask.setAlpha(0f);
        panel.animate().translationX(0f).setDuration(220).start();
        mask.animate().alpha(1f).setDuration(220).start();
        updateDrawer();
    }

    private void closeDrawer() {
        if (!drawerOpen) return;
        drawerOpen = false;
        int w = panel.getWidth() > 0 ? panel.getWidth() : dp(280);
        panel.animate().translationX(-w).setDuration(180)
                .withEndAction(() -> panel.setVisibility(View.GONE)).start();
        mask.animate().alpha(0f).setDuration(180)
                .withEndAction(() -> mask.setVisibility(View.GONE)).start();
    }

    private void updateDrawer() {
        if (drawerStatus != null) {
        if (!base.isEmpty()) {
            drawerStatus.setText("守护中 · 已连接 " + hostOf(base));
            drawerStatus.setTextColor(Ui.JADE);
            drawerDot.setColor(Ui.JADE);
            drawerSub.setText("LEYLINE · v" + VERSION + " · " + hostOf(base));
        } else {
            drawerStatus.setText(scanning ? "正在寻找节点…" : "未连接");
            drawerStatus.setTextColor(scanning ? Ui.GOLD : Ui.MUTED);
            drawerDot.setColor(scanning ? Ui.GOLD : Ui.DIM);
            drawerSub.setText("LEYLINE · v" + VERSION);
        }
        }
        if (drawerServerSub != null) {
            if (ServerService.isRunning()) {
                drawerServerSub.setText("守护中 · 端口 " + ServerService.port());
                drawerServerSub.setTextColor(Ui.JADE);
            } else {
                drawerServerSub.setText("未开启 · 点一下让手机自己当节点");
                drawerServerSub.setTextColor(Ui.DIM);
            }
        }
    }

    // ---------------- 状态 ----------------

    private void setState(int s) {
        connState = s;
        if (heroTree != null) heroTree.setState(s);
        if (stageTree != null) stageTree.setState(s);
        if (logTree != null) logTree.setState(s);

        if (heroStatus != null) {
            if (s == ST_CONNECTED) {
                heroStatus.setText("已连接 · LEYLINE ONLINE");
                heroStatus.setTextColor(Ui.JADE);
            } else if (s == ST_CONNECTING) {
                heroStatus.setText("正在接入 · CONNECTING");
                heroStatus.setTextColor(Ui.JADE);
            } else if (s == ST_FAIL) {
                heroStatus.setText("连接失败 · LINK LOST");
                heroStatus.setTextColor(Ui.DANGER);
            } else {
                heroStatus.setText("未连接 · STANDBY");
                heroStatus.setTextColor(Ui.MUTED);
            }
        }
        updateHome();
        updateStage();
        updateDrawer();
    }

    private void updateHome() {
        if (heroName == null) return;
        if (!base.isEmpty()) {
            heroName.setText(isLocal(hostOf(base)) ? "本机地脉" : hostOf(base));
            heroIp.setText(base.replace("http://", "").replace("https://", ""));
        } else {
            heroName.setText("无主节点");
            heroIp.setText(scanning ? "正在扫描局域网…" : "等待地脉应答");
        }
        if (goBtn != null) {
            if (!base.isEmpty()) goBtn.setText("进入文件站");
            else goBtn.setText(scanning ? "扫描中…" : "寻找地脉节点");
        }
        if (disconnectTile != null) {
            boolean on = !base.isEmpty();
            disconnectTile.setEnabled(on);
            disconnectTile.setAlpha(on ? 1f : 0.35f);
            disconnectTile.setOnClickListener(v -> {
                if (base.isEmpty()) {
                    Toast.makeText(this, "还没有连上节点", Toast.LENGTH_SHORT).show();
                } else {
                    disconnect();
                }
            });
        }
        String n = String.valueOf(nodes.size());
        if (statA != null) statA.setText(n);
        if (homeCount != null) homeCount.setText(n + " 个");
        if (nodesCount != null) nodesCount.setText(n + " 个");
        if (aboutNodes != null) aboutNodes.setText(n + " 个");
        if (aboutPerm != null) {
            boolean has = hasAllFiles();
            aboutPerm.setText(has ? "已授予" : "未授予");
            aboutPerm.setTextColor(has ? Ui.JADE : Ui.GOLD);
        }
        if (scanSub != null) {
            scanSub.setText(scanning
                    ? "已探测 " + probedCount + " 个地址 · 找到 " + nodes.size() + " 个节点"
                    : "本机与 /24 网段 · 找到 " + nodes.size() + " 个节点");
        }
        if (scanTitle != null) {
            scanTitle.setText(scanning ? "正在扫描局域网" : (nodes.isEmpty() ? "待机中" : "扫描完成"));
        }
    }

    private void updateStage() {
        if (stageTitle == null) return;
        if (!base.isEmpty()) {
            stageTitle.setText("已接入 " + hostOf(base));
            stageTitle.setTextColor(Ui.JADE);
            stageSub.setText(connState == ST_CONNECTED ? "链路正常 · 可以进入文件站" : "正在接入…");
        } else if (scanning) {
            stageTitle.setText("正在寻找地脉");
            stageTitle.setTextColor(Ui.JADE);
            stageSub.setText("保持屏幕常亮，扫描大约需要 20 秒");
        } else {
            stageTitle.setText("尚未接入");
            stageTitle.setTextColor(Ui.MUTED);
            stageSub.setText("扫描到节点后点一下就能接上");
        }
        updateNodeHero();
    }

    private void toggleOwnNode() {
        if (ServerService.isRunning()) {
            showConfirmOverlay("关闭本机节点？", "关闭后局域网里就看不到这台设备了，正在连着的会话也会断。", "关闭", this::toggleServer);
        } else {
            showConfirmOverlay("开放本机节点？", "开放后，同一局域网内的设备就能在这台手机上浏览 /sdcard。", "开放", this::toggleServer);
        }
    }

    private void updateNodeHero() {
        if (nodePill == null) return;
        if (nodeOpenBtn != null) {
            boolean open = ServerService.isRunning();
            nodeOpenBtn.setText(open ? "已开放" : "未开放");
            nodeOpenBtn.setTextColor(open ? Ui.JADE : Ui.GOLD);
            nodeOpenBtn.setBackground(Ui.round(this, open ? 0x263BE0A0 : 0x1AEFC98A, dp(99),
                    open ? 0x663BE0A0 : 0x44EFC98A, dp(1)));
        }
        if (!base.isEmpty()) {
            boolean ready = connState == ST_CONNECTED;
            nodePill.setText(ready ? "已连接" : "连接中…");
            nodePill.setTextColor(ready ? Ui.JADE : Ui.GOLD);
            String hn = null;
            for (Node n : nodes) { if (n.url.equals(base) && n.name != null && !n.name.isEmpty()) { hn = n.name; break; } }
            nodeNameV.setText(hn != null ? hn : (isLocal(hostOf(base)) ? "本机地脉" : hostOf(base)));
            nodeIpV.setText(base.replace("http://", "").replace("https://", ""));
            Node cur = null;
            for (Node n : nodes) if (n.url.equals(base)) { cur = n; break; }
            nodeLat.setText(cur != null && cur.latency >= 0 ? cur.latency + "ms" : "–");
            nodeSec.setText(ready ? "已加密" : "握手…");
            nodeSrc.setText(isLocal(hostOf(base)) ? "本机" : "局域网");
            if (nodeTree != null) nodeTree.setState(ready ? 1 : 2);
        } else {
            nodePill.setText(scanning ? "扫描中" : "未连接");
            nodePill.setTextColor(scanning ? Ui.GOLD : Ui.MUTED);
            nodeNameV.setText("无主节点");
            nodeIpV.setText(scanning ? "正在扫描局域网…" : "等待地脉应答");
            nodeLat.setText("–");
            nodeSec.setText("–");
            nodeSrc.setText("–");
            if (nodeTree != null) nodeTree.setState(0);
        }
    }

    // ---------------- 节点渲染 ----------------

    private void renderNodes() {
        if (homeList == null) return;
        homeList.removeAllViews();

        if (localList != null) localList.removeAllViews();
        int ln = 0;
        if (nodes.isEmpty()) {
            homeList.addView(emptyHint());
            if (localList != null) localList.addView(emptyHint());
        } else {
            java.util.LinkedHashMap<String, java.util.List<Node>> groups = new java.util.LinkedHashMap<>();
            for (Node n : nodes) {
                String key = (n.device == null || n.device.isEmpty()) ? "h:" + n.host : n.device;
                java.util.List<Node> g = groups.get(key);
                if (g == null) { g = new java.util.ArrayList<>(); groups.put(key, g); }
                boolean dup = false;
                for (int qi = 0; qi < g.size(); qi++) {
                    Node old = g.get(qi);
                    if (old.url.equals(n.url)) {
                        if (n.latency >= 0 && (old.latency < 0 || n.latency < old.latency)) g.set(qi, n);
                        dup = true;
                        break;
                    }
                }
                if (!dup) g.add(n);
            }
            for (java.util.Map.Entry<String, java.util.List<Node>> e : groups.entrySet()) {
                java.util.List<Node> g = e.getValue();
                boolean local = false;
                for (Node n : g) { if (n.local) { local = true; break; } }
                homeList.addView(groupCard(g), top(8));
                if (localList != null) localList.addView(groupCard(g), top(8));
                ln++;
            }
        }
        if (localCount != null) localCount.setText(String.valueOf(ln));
        updateNodeHero();
        updateHome();
    }

    private View groupCard(final java.util.List<Node> g) {
        Node first = g.get(0);
        boolean active = false;
        int best = -1;
        for (Node n : g) {
            if (n.url.equals(base)) active = true;
            if (n.latency >= 0 && (best < 0 || n.latency < best)) best = n.latency;
        }
        LinearLayout card = rowBox();
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(13), dp(11), dp(13), dp(11));
        card.setBackground(Ui.round(this, active ? 0xFF12251D : Ui.SURF, dp(15),
                active ? 0x663BE0A0 : Ui.LINE, dp(1)));
        card.addView(iconSquare(IconView.NODE, 36, Ui.JADE));
        LinearLayout col = colBox();
        String nm = (first.name == null || first.name.isEmpty())
                ? "未命名设备" : first.name;
        TextView name = Ui.tv(this, nm, 14.5f, Ui.TEXT, Ui.BOLD);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(name);
        StringBuilder svcs = new StringBuilder();
        for (Node n : g) {
            String tag = "python".equals(n.engine) ? "Python" : ("java".equals(n.engine) ? "APP" : "未知");
            if (svcs.indexOf(tag) < 0) {
                if (svcs.length() > 0) svcs.append(" + ");
                svcs.append(tag);
            }
        }
        String meta = g.size() + " 个通道";
        if (svcs.length() > 0) meta += " · " + svcs;
        if (active) meta += " · 已连接";
        else if (best >= 0) meta += " · " + best + "ms";
        else meta += " · 待探测";
        TextView sub = Ui.tv(this, meta, 11, active ? Ui.JADE : Ui.MUTED, Ui.MONO);
        sub.setPadding(0, dp(2), 0, 0);
        col.addView(sub);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, WC, 1f);
        clp.leftMargin = dp(11);
        card.addView(col, clp);
        card.addView(new IconView(this, IconView.CHEV, Ui.DIM),
                new LinearLayout.LayoutParams(dp(15), dp(15)));
        card.setOnClickListener(v -> showChannels(nm, g));
        press(card);
        return card;
    }

    private void showChannels(String title, final java.util.List<Node> g) {
        LinearLayout panel = openOverlay(title);
        if (panel == null) return;
        TextView tip = Ui.tv(this, "同一台设备的多个入口，选一个接入", 10.5f, Ui.DIM, Ui.SANS);
        panel.addView(tip);
        for (final Node n : g) {
            LinearLayout row = rowBox();
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(11), dp(11), dp(11), dp(11));
            boolean active = n.url.equals(base);
            row.setBackground(Ui.round(this, active ? 0xFF12251D : Ui.SURF, dp(13),
                    active ? 0x663BE0A0 : Ui.LINE, dp(1)));
            row.addView(iconSquare(n.local ? IconView.HOME : IconView.NODE, 30, Ui.JADE));
            LinearLayout c = colBox();
            c.setPadding(dp(10), 0, 0, 0);
            c.addView(Ui.tv(this, n.host + ":" + n.port, 12.5f, Ui.TEXT, Ui.MED));
            String svc = "python".equals(n.engine) ? "Python 服务"
                    : ("java".equals(n.engine) ? "APP 服务" : "未知服务");
            String meta = svc + (n.local ? " · 本机直连" : " · 局域网");
            meta += n.latency >= 0 ? " · " + n.latency + "ms" : " · 待探测";
            c.addView(Ui.tv(this, meta, 10.5f, active ? Ui.JADE : Ui.MUTED, Ui.MONO));
            row.addView(c, new LinearLayout.LayoutParams(0, WC, 1f));
            if (active) row.addView(Ui.tv(this, "当前", 10.5f, Ui.JADE, Ui.MED));
            row.setOnClickListener(v -> { hideOverlay(); openNode(n); });
            press(row);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(MP, WC);
            rlp.topMargin = dp(8);
            panel.addView(row, rlp);
        }
    }

    private int signalOf(Node n) {
        if (n.latency < 0) return 0;
        if (n.latency < 25) return 4;
        if (n.latency < 60) return 3;
        if (n.latency < 150) return 2;
        return 1;
    }

    private View nodeCard(final Node n) {
        LinearLayout card = rowBox();
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(13), dp(11), dp(13), dp(11));
        boolean active = n.url.equals(base);
        card.setBackground(Ui.round(this, active ? 0xFF12251D : Ui.SURF, dp(15),
                active ? 0x663BE0A0 : Ui.LINE, dp(1)));

        card.addView(iconSquare(IconView.NODE, 36, Ui.JADE));

        LinearLayout col = colBox();
        LinearLayout nameRow = rowBox();
        nameRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = Ui.tv(this, n.host + ":" + n.port, 14.5f, Ui.TEXT, Ui.BOLD);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        nameRow.addView(name);
        if (!n.local) {
            IconView lock = new IconView(this, IconView.LOCK, Ui.GOLD);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(dp(12), dp(12));
            llp.leftMargin = dp(5);
            nameRow.addView(lock, llp);
        }
        col.addView(nameRow);

        String meta = n.local ? "本机地脉" : "局域网节点";
        if (active) meta += " · 已连接";
        else if (n.latency >= 0) meta += " · " + n.latency + "ms";
        else meta += " · 待探测";
        TextView sub = Ui.tv(this, meta, 11, active ? Ui.JADE : Ui.MUTED, Ui.MONO);
        sub.setPadding(0, dp(2), 0, 0);
        col.addView(sub);

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, WC, 1f);
        clp.leftMargin = dp(11);
        card.addView(col, clp);

        LinearLayout right = colBox();
        right.setGravity(Gravity.END);
        TextView lat = Ui.tv(this, n.latency >= 0 ? n.latency + "ms" : "—", 11.5f,
                n.latency >= 0 && n.latency < 60 ? Ui.JADE : Ui.MUTED, Ui.MONO);
        lat.setGravity(Gravity.END);
        lat.setSingleLine(true);
        lat.setLayoutParams(new LinearLayout.LayoutParams(dp(60), WC));
        right.addView(lat);
        Widgets.SignalBars bars = new Widgets.SignalBars(this);
        bars.setLevel(signalOf(n));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(24), dp(15));
        blp.topMargin = dp(4);
        right.addView(bars, blp);
        card.addView(right, new LinearLayout.LayoutParams(WC, WC));

        card.setOnClickListener(v -> openNode(n));
        card.setOnLongClickListener(v -> {
            showNodeMenu(n);
            return true;
        });
        press(card);
        return card;
    }

    private void showNodeMenu(final Node n) {
        LinearLayout card = openOverlay(n.host + ":" + n.port);
        if (card == null) return;

        TextView copy = actionRow("复制地址");
        copy.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("leyline", n.url));
            hideOverlay();
            Toast.makeText(this, "地址已复制", Toast.LENGTH_SHORT).show();
        });
        addBody(card, copy);

        TextView rm = actionRow("从列表移除");
        rm.setTextColor(Ui.DANGER);
        rm.setOnClickListener(v -> {
            hideOverlay();
            nodes.remove(n);
            if (n.url.equals(base)) disconnect();
            saveNodes();
            renderNodes();
            log(2, "移除节点 " + n.host);
        });
        addBody(card, rm);
        addActions(card, "取消", null, null);
    }

    // ---------------- 日志 ----------------

    private void log(int lv, String msg) {
        LogRow r = new LogRow(lv, msg);
        logs.add(r);
        while (logs.size() > 400) logs.remove(0);
        appendDiag(r);
        if (tabIndex == 2 && logList != null) renderLogs();
    }

    private void appendDiag(LogRow r) {
        try {
            File dir = getExternalFilesDir(null);
            if (dir == null) return;
            File f = new File(dir, "leyline_diag.txt");
            FileWriter w = new FileWriter(f, true);
            w.write(FMT.format(new Date(r.t)) + " " + lvName(r.lv) + " " + r.msg + "\n");
            w.close();
        } catch (Exception ignored) {
        }
    }

    private String lvName(int lv) {
        if (lv == 3) return "ERR";
        if (lv == 2) return "WARN";
        return "INFO";
    }

    private int lvColor(int lv) {
        if (lv == 3) return Ui.DANGER;
        if (lv == 2) return Ui.GOLD;
        return Ui.JADE;
    }

    private void renderFilter() {
        if (filterRow == null) return;
        filterRow.removeAllViews();
        String[] names = {"全部", "INFO", "WARN", "ERR"};
        for (int i = 0; i < 4; i++) {
            TextView c = chip(names[i], filter == i, i);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(WC, WC);
            if (i > 0) p.leftMargin = dp(7);
            filterRow.addView(c, p);
        }
    }

    private void renderLogs() {
        if (logList == null) return;
        logList.removeAllViews();
        int start = Math.max(0, logs.size() - 220);
        boolean any = false;
        for (int i = start; i < logs.size(); i++) {
            LogRow r = logs.get(i);
            if (filter != 0 && r.lv != filter) continue;
            logList.addView(logRowView(r));
            any = true;
        }
        if (!any) {
            TextView e = Ui.tv(this, "这里还没有日志。", 11, Ui.DIM, Ui.MONO);
            e.setPadding(0, dp(4), 0, dp(4));
            logList.addView(e);
        }
        if (logScroll != null) {
            logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
        }
    }

    private View logRowView(LogRow r) {
        LinearLayout row = rowBox();
        row.setPadding(0, dp(2), 0, dp(2));
        row.setGravity(Gravity.TOP);

        TextView t = Ui.tv(this, FMT.format(new Date(r.t)), 10, Ui.DIM, Ui.MONO);
        t.setPadding(0, 0, dp(6), 0);
        row.addView(t);

        TextView lv = Ui.tv(this, lvName(r.lv), 10, lvColor(r.lv), Ui.MONO);
        lv.setTypeface(Typeface.create(Ui.MONO, Typeface.BOLD));
        lv.setPadding(0, 0, dp(6), 0);
        row.addView(lv);

        TextView msg = Ui.tv(this, r.msg, 10, 0xFF9DB8AC, Ui.MONO);
        msg.setLineSpacing(dp(2), 1f);
        row.addView(msg, new LinearLayout.LayoutParams(0, WC, 1f));
        return row;
    }

    // ---------------- 弹层 ----------------

    private void hideOverlay() {
        if (overlayLayer == null || overlayLayer.getVisibility() != View.VISIBLE) return;
        final FrameLayout layer = overlayLayer;
        final int seq = overlaySeq;
        layer.animate().cancel();
        layer.animate().alpha(0f).setDuration(150).withEndAction(() -> {
            if (seq != overlaySeq) return;
            layer.removeAllViews();
            layer.setVisibility(View.GONE);
            layer.setAlpha(1f);
        }).start();
    }

    private LinearLayout openOverlay(String title) {
        if (overlayLayer == null) return null;
        overlayLayer.bringToFront();
        overlayLayer.removeAllViews();
        overlayLayer.setVisibility(View.VISIBLE);
        overlayLayer.animate().cancel();
        final int seq = ++overlaySeq;
        overlayLayer.setAlpha(0f);
        overlayLayer.animate().alpha(1f).setDuration(180).start();

        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(20), dp(20), dp(20), dp(20));
        wrap.setOnClickListener(v -> {
        });

        LinearLayout card = colBox();
        card.setBackground(Ui.round(this, Ui.SURF2, dp(20), Ui.LINE_STRONG, dp(1)));
        card.setPadding(dp(20), dp(18), dp(20), dp(14));
        card.setOnClickListener(v -> {
        });
        card.addView(Ui.tv(this, title, 16.5f, Ui.TEXT, Ui.BOLD));

        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(MP, WC);
        clp.gravity = Gravity.CENTER;
        wrap.addView(card, clp);
        card.setAlpha(0f);
        card.setScaleX(0.94f);
        card.setScaleY(0.94f);
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200).start();
        overlayLayer.addView(wrap, new FrameLayout.LayoutParams(MP, MP));
        return card;
    }

    private void addBody(LinearLayout card, View v) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MP, WC);
        p.topMargin = dp(12);
        card.addView(v, p);
    }

    private void addActions(LinearLayout card, String cancelText, String okText, final Runnable onOk) {
        LinearLayout row = rowBox();
        row.setGravity(Gravity.END);
        if (cancelText != null) {
            TextView c = Ui.tv(this, cancelText, 14, Ui.MUTED, Ui.MED);
            c.setPadding(dp(14), dp(12), dp(10), dp(8));
            c.setOnClickListener(v -> hideOverlay());
            row.addView(c);
        }
        if (okText != null) {
            TextView o = Ui.tv(this, okText, 14, Ui.JADE, Ui.MED);
            o.setPadding(dp(14), dp(12), dp(4), dp(8));
            o.setOnClickListener(v -> {
                if (onOk != null) onOk.run();
                else hideOverlay();
            });
            row.addView(o);
        }
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MP, WC);
        p.topMargin = dp(8);
        card.addView(row, p);
    }

    private TextView actionRow(String s) {
        TextView t = Ui.tv(this, s, 14, Ui.TEXT, Ui.MED);
        t.setPadding(dp(2), dp(13), dp(2), dp(13));
        return t;
    }

    private EditText inputBox(String hint, boolean password, boolean mono) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setSingleLine(true);
        e.setTextSize(14);
        e.setTextColor(Ui.TEXT);
        e.setHintTextColor(Ui.DIM);
        if (mono) e.setTypeface(Ui.MONO);
        e.setBackground(Ui.round(this, Ui.BG2, dp(12), Ui.LINE_STRONG, dp(1)));
        e.setPadding(dp(13), dp(11), dp(13), dp(11));
        if (password) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        }
        return e;
    }

    private void showInfoOverlay(String title, String message) {
        LinearLayout card = openOverlay(title);
        if (card == null) return;
        TextView body = Ui.tv(this, message, 13, Ui.MUTED, Ui.SANS);
        body.setLineSpacing(dp(4), 1f);
        addBody(card, body);
        addActions(card, null, "知道了", null);
    }

    private void showConfirmOverlay(String title, String message, String okText, final Runnable onOk) {
        LinearLayout card = openOverlay(title);
        if (card == null) return;
        TextView body = Ui.tv(this, message, 13, Ui.MUTED, Ui.SANS);
        body.setLineSpacing(dp(4), 1f);
        addBody(card, body);
        addActions(card, "取消", okText, () -> {
            hideOverlay();
            onOk.run();
        });
    }

    // ---------------- 连接 ----------------

    public boolean isSkipPassEnabled() {
        return prefs().getBoolean("skip_pass", true);
    }
    public void setSkipPassEnabled(boolean on) {
        prefs().edit().putBoolean("skip_pass", on).apply();
    }
    public String getPassPhrase() {
        String p = prefs().getString("pass_phrase", "世界树");
        return p == null ? "世界树" : p;
    }
    public void setPassPhrase(String p) {
        prefs().edit().putString("pass_phrase", p == null || p.trim().isEmpty() ? "世界树" : p.trim()).apply();
    }
    private void startConnect(final Node n) {
        if (n == null) return;
        if (!isSkipPassEnabled()) {
            showPassOverlay(n);
            return;
        }
        log(1, "跳过口令，自动尝试「" + getPassPhrase() + "」");
        auth(n.url, getPassPhrase(), true);
    }
    private void showPassOverlay(final Node n) {
        LinearLayout card = openOverlay("连接地脉节点");
        if (card == null) return;
        addBody(card, Ui.tv(this, "要连的是 " + n.host + ":" + n.port, 12, Ui.MUTED, Ui.MONO));
        final EditText pw = inputBox("口令", true, false);
        pw.setText(getPassPhrase());
        addBody(card, pw);
        addBody(card, Ui.tv(this, "口令只在本机与节点之间传递。", 10.5f, Ui.DIM, Ui.SANS));
        addActions(card, "取消", "连接", () -> {
            String p = pw.getText().toString().trim();
            if (p.isEmpty()) {
                Toast.makeText(this, "先输入口令", Toast.LENGTH_SHORT).show();
                return;
            }
            hideOverlay();
            auth(n.url, p);
        });
    }

    private void showManualOverlay() {
        LinearLayout card = openOverlay("手动填节点地址");
        if (card == null) return;
        final EditText et = inputBox("192.168.2.210:8080", false, true);
        String last = prefs().getString("last_base", "");
        if (!last.isEmpty()) et.setText(last.replaceFirst("^https?://", ""));
        addBody(card, et);
        addBody(card, Ui.tv(this, "同网段里没被扫到时，直接填对方地址。", 10.5f, Ui.DIM, Ui.SANS));
        addActions(card, "取消", "下一步", () -> {
            String s = et.getText().toString().trim();
            if (s.isEmpty()) {
                Toast.makeText(this, "地址不能空着", Toast.LENGTH_SHORT).show();
                return;
            }
            String u = normalize(s);
            hideOverlay();
            Node exist = findNode(u);
            if (exist == null) {
                exist = new Node(u);
                nodes.add(exist);
                saveNodes();
                renderNodes();
            }
            startConnect(exist);
        });
    }

    private void openNode(final Node n) {
        final String s = sess();
        final boolean same = n.url.equals(prefs().getString("last_base", ""));
        if (!s.isEmpty() && same) {
            setState(ST_CONNECTING);
            log(1, "验证已有会话 " + n.host);
            pool.execute(() -> {
                final long t0 = System.currentTimeMillis();
                String r = http(n.url + "/api/sig?path=", "GET", null, false, s);
                final boolean ok = r != null && r.contains("\"n\"");
                final int ms = (int) (System.currentTimeMillis() - t0);
                ui.post(() -> {
                    if (ok) {
                        n.latency = ms;
                        onConnected(n.url, s);
                    } else {
                        prefs().edit().remove("session").apply();
                        setState(ST_OFF);
                        log(2, "会话已失效，需要重新输入口令");
                        startConnect(n);
                    }
                });
            });
            return;
        }
        startConnect(n);
    }

    private void auth(final String target, final String pass) {
        auth(target, pass, false);
    }
    private void auth(final String target, final String pass, final boolean askOnFail) {
        setState(ST_CONNECTING);
        log(1, "向 " + hostOf(target) + " 发起握手");
        final long t0 = System.currentTimeMillis();
        pool.execute(() -> {
            String hs = http(target + "/api/handshake", "POST", null, true);
            String nonce = jsonField(hs, "challenge");
            if (nonce == null) {
                final String msg = jsonField(hs, "error");
                ui.post(() -> {
                    setState(ST_FAIL);
                    log(3, "握手失败：" + (msg == null ? "对方没有说话" : msg));
                    if (askOnFail) {
                        final Node fn = findNode(target);
                        ui.postDelayed(() -> {
                            if (base.isEmpty()) setState(ST_OFF);
                            if (fn != null) showPassOverlay(fn);
                        }, 700);
                    } else {
                        ui.postDelayed(() -> {
                            if (base.isEmpty()) setState(ST_OFF);
                        }, 2600);
                    }
                });
                return;
            }
            String body = "{\"challenge\":\"" + nonce + "\",\"pass\":\"" + jsonEscape(pass) + "\"}";
            String rs = http(target + "/api/auth", "POST", body, false);
            String s = jsonField(rs, "session");
            final int ms = (int) (System.currentTimeMillis() - t0);
            if (s == null) {
                final String msg = jsonField(rs, "error");
                ui.post(() -> {
                    setState(ST_FAIL);
                    log(3, "口令验证没通过：" + (msg == null ? "未知原因" : msg));
                    if (askOnFail) {
                        final Node fn = findNode(target);
                        ui.postDelayed(() -> {
                            if (base.isEmpty()) setState(ST_OFF);
                            if (fn != null) showPassOverlay(fn);
                        }, 700);
                    } else {
                        ui.postDelayed(() -> {
                            if (base.isEmpty()) setState(ST_OFF);
                        }, 2600);
                    }
                });
                return;
            }
            ui.post(() -> {
                Node n = findNode(target);
                if (n != null) n.latency = ms;
                onConnected(target, s);
            });
        });
    }

    private void tryAutoLogin(final String url, final String s) {
        setState(ST_CONNECTING);
        log(1, "回到上次的地脉 " + hostOf(url));
        pool.execute(() -> {
            final long t0 = System.currentTimeMillis();
            String r = http(url + "/api/sig?path=", "GET", null, false, s);
            final boolean ok = r != null && r.contains("\"n\"");
            final int ms = (int) (System.currentTimeMillis() - t0);
            ui.post(() -> {
                if (ok) {
                    if (findNode(url) == null) {
                        nodes.add(new Node(url));
                        saveNodes();
                    }
                    Node n = findNode(url);
                    if (n != null) n.latency = ms;
                    onConnected(url, s);
                } else {
                    prefs().edit().remove("session").apply();
                    if (findNode(url) == null) {
                        nodes.add(new Node(url));
                        saveNodes();
                    }
                    renderNodes();
                    setState(ST_OFF);
                    log(2, "上次的会话过期了，重新扫描");
                    discover();
                }
            });
        });
    }

    private void onConnected(String url, String s) {
        base = url;
        prefs().edit().putString("last_base", url).putString("session", s).apply();
        if (findNode(url) == null) {
            nodes.add(new Node(url));
            saveNodes();
        }
        setState(ST_CONNECTED);
        renderNodes();
        updateDrawer();
        log(1, "已连接 " + hostOf(url) + "，会话已保存");
        refreshStats();
        Toast.makeText(this, "已接入 " + hostOf(url), Toast.LENGTH_SHORT).show();
    }

    private void disconnect() {
        if (base.isEmpty()) {
            Toast.makeText(this, "现在没有连接", Toast.LENGTH_SHORT).show();
            return;
        }
        String old = hostOf(base);
        base = "";
        prefs().edit().remove("session").apply();
        try {
            CookieManager cm = CookieManager.getInstance();
            cm.removeAllCookies(null);
            cm.flush();
        } catch (Exception ignored) {
        }
        hideFiles();
        if (statB != null) statB.setText("—");
        if (statC != null) statC.setText("—");
        uptimeBase = -1;
        uptimeAt = 0;
        setState(ST_OFF);
        renderNodes();
        log(2, "已断开 " + old);
        Toast.makeText(this, "已断开连接", Toast.LENGTH_SHORT).show();
    }

    // ---------------- 本机服务端 ----------------

    private boolean hasAllFiles() {
        if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
        return true;
    }

    private void openAllFilesSettings() {
        if (Build.VERSION.SDK_INT < 30) return;
        try {
            Intent i = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            } catch (Exception ignored) {
                Toast.makeText(this, "这台机器没有这个设置页", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void showAllFilesGuide() {
        LinearLayout card = openOverlay("允许读取全部文件");
        if (card == null) return;
        TextView body = Ui.tv(this, "服务端要能把 /sdcard 当根目录，需要「所有文件访问权限」。\n\n"
                + "去设置里打开后回来，开关会自动继续。", 13, Ui.MUTED, Ui.SANS);
        body.setLineSpacing(dp(4), 1f);
        addBody(card, body);
        addActions(card, "稍后", "去设置", () -> {
            hideOverlay();
            openAllFilesSettings();
        });
    }

    private void toggleServer() {
        if (ServerService.isRunning()) {
            int p = ServerService.port();
            stopService(new Intent(this, ServerService.class));
            log(2, "本机服务端已停止");
            java.util.Iterator<Node> it = nodes.iterator();
            while (it.hasNext()) {
                Node n = it.next();
                if (n.local && n.port == p) it.remove();
            }
            if (base.endsWith(":" + p)) disconnect();
            saveNodes();
            renderNodes();
            updateNodeHero();
            updateDrawer();
            Toast.makeText(this, "本机节点已停止", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!hasAllFiles()) {
            wantServer = true;
            showAllFilesGuide();
            return;
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 2001);
        }
        Intent svc = new Intent(this, ServerService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc);
        else startService(svc);
        log(1, "正在启动本机服务端…");
        updateDrawer();
        ui.postDelayed(this::afterServerStart, 1100);
    }

    private void afterServerStart() {
        if (ServerService.isRunning()) {
            int p = ServerService.port();
            String ip = wifiIp();
            String host = (ip == null || ip.isEmpty()) ? "127.0.0.1" : ip;
            String url = "http://" + host + ":" + p;
            String dev = deviceId();
            log(1, "本机服务端运行在端口 " + p + " · " + host);
            File sd = Environment.getExternalStorageDirectory();
            boolean can = sd.listFiles() != null;
            log(can ? 1 : 3, can ? "存储可读 · " + sd.getAbsolutePath()
                    : "存储不可读，所有文件访问权限可能没生效");
            Node n = findNode(url);
            if (n == null) {
                for (Node x : nodes) {
                    if (x.local && x.port == p && !x.url.equals(url)) {
                        n = x;
                        break;
                    }
                }
            }
            if (n == null) {
                n = new Node(url);
                nodes.add(n);
            }
            n.url = url;
            n.host = host;
            n.port = p;
            n.device = dev;
            n.local = true;
            n.engine = "java";
            n.name = android.os.Build.MODEL;
            saveNodes();
            renderNodes();
            if (!url.equals(base)) auth(url, CloudServer.PASS);
        } else {
            String e = ServerService.error();
            log(3, "服务端没起来：" + (e == null || e.isEmpty() ? "未知原因" : e));
            Toast.makeText(this, "服务端没起来：" + e, Toast.LENGTH_LONG).show();
        }
        updateDrawer();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateDrawer();
        boolean has = hasAllFiles();
        if (has && !permOk) {
            permOk = true;
            if (ServerService.isRunning()) restartServer();
        } else if (!has) {
            permOk = false;
        }
        if (wantServer && has) {
            wantServer = false;
            toggleServer();
        }
        startLive();
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopLive();
    }

    private void restartServer() {
        log(1, "存储权限已就绪，重启服务端");
        stopService(new Intent(this, ServerService.class));
        ServerService.forget();
        ui.postDelayed(this::toggleServer, 700);
    }

    private void refreshStats() {
        final String url = base;
        final String s = sess();
        if (url.isEmpty() || s.isEmpty()) return;
        pool.execute(() -> {
            String info = http(url + "/api/info", "GET", null, false, s);
            String sig = http(url + "/api/sig?path=", "GET", null, false, s);
            final int uptime = jsonInt(info, "uptime", -1);
            final int count = jsonInt(sig, "n", -1);
            final long size = jsonLong(sig, "s", -1);
            ui.post(() -> {
                if (!url.equals(base)) return;
                if (count >= 0) statB.setText(fmtCount(count));
                if (uptime >= 0) { statC.setText(fmtUptime(uptime)); uptimeBase = uptime; uptimeAt = SystemClock.elapsedRealtime(); }
                if (count >= 0) log(1, "节点统计：文件 " + count + " 个 / " + fmtSize(size));
            });
        });
    }

    private String fmtCount(int n) {
        if (n < 1000) return String.valueOf(n);
        return String.format(Locale.US, "%.1fk", n / 1000f);
    }

    private String fmtUptime(int sec) {
        if (sec < 60) return sec + "s";
        if (sec < 3600) return (sec / 60) + "m";
        if (sec < 86400) return (sec / 3600) + "h " + ((sec % 3600) / 60) + "m";
        return (sec / 86400) + "d";
    }

    private String fmtSize(long b) {
        if (b < 0) return "—";
        if (b < 1024) return b + "B";
        if (b < 1024 * 1024) return (b / 1024) + "KB";
        if (b < 1024L * 1024 * 1024) return (b / 1024 / 1024) + "MB";
        return String.format(Locale.US, "%.1fGB", b / 1024.0 / 1024 / 1024);
    }

    // ---------------- 发现 ----------------

    private void discover() {
        if (scanning) return;
        scanning = true;
        probed.clear();
        probedCount = 0;
        myIpCache = null;
        if (base.isEmpty()) setState(ST_CONNECTING);
        updateDrawer();
        updateStage();
        updateHome();
        log(1, "开始扫描本机与局域网");

        Set<String> hosts = new LinkedHashSet<>();
        hosts.add("127.0.0.1");
        String ip = wifiIp();
        if (ip != null) hosts.add(ip);
        hosts.add("localhost");
        String last = prefs().getString("last_base", "");
        if (!last.isEmpty()) hosts.add(hostOf(last));

        for (String h : hosts) {
            for (int p : PORTS) {
                probe("http://" + h + ":" + p);
            }
        }
        ui.postDelayed(this::scanSubnets, 1500);
        ui.postDelayed(() -> {
            scanning = false;
            java.util.Iterator<Node> it2 = nodes.iterator();
            while (it2.hasNext()) {
                Node n = it2.next();
                if (!n.url.equals(base) && n.latency < 0) it2.remove();
            }
            saveNodes();
            renderNodes();
            if (base.isEmpty()) setState(ST_OFF);
            log(nodes.isEmpty() ? 2 : 1,
                    nodes.isEmpty() ? "没有找到节点，检查一下守护进程" : "扫描完成，共 " + nodes.size() + " 个节点");
            updateHome();
            updateStage();
            updateDrawer();
        }, 20000);
    }

    private void probe(final String u) {
        if (probed.contains(u)) return;
        probed.add(u);
        probedCount++;
        pool.execute(() -> {
            final long t0 = System.currentTimeMillis();
            String r = http(u + "/api/ping", "GET", null, true);
            if (r != null && "voidcloud".equals(jsonField(r, "app"))) {
                final int ms = (int) (System.currentTimeMillis() - t0);
                final String dev = jsonField(r, "device");
                final String nm = jsonField(r, "name");
                final String en = jsonField(r, "engine");
                ui.post(() -> {
                    Node n = findNode(u);
                    boolean added = false;
                    if (n == null) {
                        Node twin = null;
                        if (isLocal(hostOf(u))) {
                            int port = portOfUrl(u);
                            for (Node x : nodes) {
                                if (x.local && x.port == port) {
                                    twin = x;
                                    break;
                                }
                            }
                        }
                        if (twin != null) {
                            n = twin;
                        } else {
                            n = new Node(u);
                            n.device = dev == null ? "" : dev;
                            n.local = isLocal(n.host);
                            nodes.add(n);
                            added = true;
                        }
                    }
                    if (n != null && isLoopback(n.host) && !isLoopback(hostOf(u))) {
                        n.url = u;
                        n.host = hostOf(u);
                        n.port = portOfUrl(u);
                    }
                    if (n != null) {
                        if (dev != null && !dev.isEmpty()) n.device = dev;
                        if (nm != null && !nm.isEmpty()) n.name = nm;
                        if (en != null && !en.isEmpty()) n.engine = en;
                        n.latency = ms;
                        n.local = isLocal(n.host);
                    }
                    saveNodes();
                    renderNodes();
                    if (added) {
                        log(1, "发现节点 " + hostOf(u) + " · " + ms + "ms");
                        updateHome();
                    }
                });
            }
        });
    }

    private void scanSubnets() {
        Set<String> prefixes = new LinkedHashSet<>();
        String ip = wifiIp();
        if (ip != null && ip.lastIndexOf('.') > 0) {
            prefixes.add(ip.substring(0, ip.lastIndexOf('.') + 1));
        }
        String gw = gatewayIp();
        if (gw != null && gw.lastIndexOf('.') > 0) {
            prefixes.add(gw.substring(0, gw.lastIndexOf('.') + 1));
        }
        if (prefixes.isEmpty()) {
            log(2, "拿不到本机网段，只能扫本机");
            return;
        }
        for (final String prefix : prefixes) {
            log(1, "展开网段 " + prefix + "0/24");
            for (int i = 1; i < 255; i++) {
                probe("http://" + prefix + i + ":8080");
            }
        }
    }

    private void onRefresh() {
        if (tabIndex == 1) {
            discover();
        } else if (tabIndex == 2) {
            renderLogs();
            log(1, "刷新日志视图");
        } else if (!base.isEmpty()) {
            refreshStats();
            Toast.makeText(this, "已刷新节点状态", Toast.LENGTH_SHORT).show();
        } else {
            discover();
        }
    }

    // ---------------- 文件站 ----------------

    private void showFiles() {
        if (base.isEmpty()) {
            Toast.makeText(this, "先连接一个节点", Toast.LENGTH_SHORT).show();
            return;
        }
        if (filesPage == null) buildFilesPage();
        filesPage.bringToFront();
        slideIn(filesPage);
        hideTabBar();
        try {
            CookieManager cm = CookieManager.getInstance();
            cm.setAcceptCookie(true);
            cm.setCookie(base, "vc=" + sess() + "; path=/");
            cm.flush();
        } catch (Exception ignored) {
        }
        web.loadUrl(base + "/");
    }

    private void hideFiles() {
        if (filesPage != null && filesPage.getVisibility() == View.VISIBLE) {
            slideOut(filesPage, null);
        }
        boolean busy = subVisible()
                || (downloadsPage != null && downloadsPage.getVisibility() == View.VISIBLE);
        if (!busy) showTabBar();
    }

    private boolean filesVisible() {
        return filesPage != null && filesPage.getVisibility() == View.VISIBLE;
    }

    private void buildFilesPage() {
        filesPage = new FrameLayout(this);
        filesPage.setBackgroundColor(Ui.BG);

        LinearLayout col = colBox();
        View statusPad = new View(this);
        col.addView(statusPad, new LinearLayout.LayoutParams(MP, statusBarHeight()));

        LinearLayout bar = rowBox();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(14), dp(8), dp(14), dp(8));

        fileBackBtn = iconButton(IconView.BACK, this::fileBack);
        fileBackBtn.setVisibility(View.GONE);
        bar.addView(fileBackBtn, new LinearLayout.LayoutParams(dp(38), dp(38)));

        fileSideLbl = Ui.tv(this, "左", 10, Ui.DIM, Ui.MONO);
        fileSideLbl.setPadding(dp(6), dp(3), dp(6), dp(3));
        bar.addView(fileSideLbl);
        filePathTitle = Ui.tv(this, "文件站", 14, Ui.TEXT, Ui.BOLD);
        filePathTitle.setSingleLine(true);
        filePathTitle.setEllipsize(TextUtils.TruncateAt.START);
        filePathTitle.setPadding(dp(8), 0, dp(8), 0);
        bar.addView(filePathTitle, new LinearLayout.LayoutParams(0, WC, 1f));

        bar.addView(iconButton(IconView.REFRESH, () -> {
            if (web != null) web.reload();
        }), new LinearLayout.LayoutParams(dp(38), dp(38)));
        TextView moreTv = Ui.tv(this, "⋯", 20, Ui.MUTED, Ui.MED);
        moreTv.setGravity(Gravity.CENTER);
        moreTv.setOnClickListener(v -> showFileMore());
        bar.addView(moreTv, new LinearLayout.LayoutParams(dp(38), dp(38)));
        col.addView(bar);
        View fline = new View(this);
        fline.setBackgroundColor(Ui.LINE);
        col.addView(fline, new LinearLayout.LayoutParams(MP, dp(1)));

        web = new WebView(this);
        setupWeb();
        web.addJavascriptInterface(new JsBridge(), "VoidApp");
        col.addView(web, new LinearLayout.LayoutParams(MP, 0, 1f));

        filesPage.addView(col, new FrameLayout.LayoutParams(MP, MP));
        root.addView(filesPage, new FrameLayout.LayoutParams(MP, MP));
        filesPage.setVisibility(View.GONE);
    }

    private void setupWeb() {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        web.setBackgroundColor(Ui.BG);

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, true);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView v, String url) {
                boolean root = base != null && !base.isEmpty()
                        && (url.equals(base) || url.equals(base + "/"));
                setPreviewMode(!root);
                if (root) {
                    web.evaluateJavascript("try{VC.where()}catch(e){}", null);
                }
            }
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                return handleUrl(req.getUrl() == null ? "" : req.getUrl().toString());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, String url) {
                return handleUrl(url);
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = cb;
                try {
                    Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("*/*");
                    boolean multi = params != null && params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE;
                    i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multi);
                    startActivityForResult(Intent.createChooser(i, "选择文件"), REQ_FILE);
                    return true;
                } catch (Exception e) {
                    fileCallback = null;
                    return false;
                }
            }
        });

        web.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String ua, String cd, String mime, long len) {
                try {
                    String name = URLUtil.guessFileName(url, cd, mime);
                    DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
                    r.setTitle(name);
                    r.setDescription("来自地脉直连");
                    r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                    r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
                    ((DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE)).enqueue(r);
                    Toast.makeText(MainActivity.this, "开始下载：" + name, Toast.LENGTH_SHORT).show();
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "下载失败：" + e.getMessage(), Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    private void fileBack() {
        if (previewMode) {
            js("VC.closePreview()");
            return;
        }
        if (web != null && web.canGoBack()) {
            web.goBack();
            return;
        }
        hideFiles();
    }
    private void js(String code) {
        if (web == null) return;
        web.evaluateJavascript("try{" + code + "}catch(e){}", null);
    }
    private void setPreviewMode(boolean on) {
        previewMode = on;
        if (fileBackBtn != null) fileBackBtn.setVisibility(on ? View.VISIBLE : View.GONE);
    }
    private void showFileMore() {
        LinearLayout card = openOverlay("文件站");
        if (card == null) return;
        card.addView(drawerItem(IconView.LINK, "下载管理", "查看并打开 App 下载的文件", () -> {
            hideOverlay();
            showDownloadsPage();
        }, false));
        card.addView(drawerItem(IconView.SCAN, "搜索", "在当前目录里找文件", () -> {
            hideOverlay();
            js("VC.search()");
        }, false));
        card.addView(drawerItem(IconView.PLUS, "新建 / 上传", "建文件夹、空文件或传文件上来", () -> {
            hideOverlay();
            js("VC.neu()");
        }, false));
        card.addView(drawerItem(IconView.CHEV, "同步到另一栏", "把这一栏的目录带到另一边", () -> {
            hideOverlay();
            js("VC.sync()");
        }, false));
        card.addView(drawerItem(IconView.HOME, "快捷目录", "常用路径一键跳转", () -> {
            hideOverlay();
            js("VC.shortcut()");
        }, false));
        card.addView(drawerItem(IconView.BACK, "退出文件站", "回到 App 主页", () -> {
            hideOverlay();
            hideFiles();
        }, false));
        addActions(card, "关闭", "更多", () -> {
            hideOverlay();
            js("VC.more()");
        });
    }
    private void showDownloadsPage() {
        if (downloadsPage == null) buildDownloadsPage();
        renderDownloads();
        downloadsPage.bringToFront();
        slideIn(downloadsPage);
        hideTabBar();
    }
    private void hideDownloadsPage() {
        slideOut(downloadsPage, null);
        boolean busy = subVisible()
                || (filesPage != null && filesPage.getVisibility() == View.VISIBLE);
        if (!busy) showTabBar();
    }
    private void buildDownloadsPage() {
        downloadsPage = new FrameLayout(this);
        downloadsPage.setElevation(dp(30));
        downloadsPage.setBackgroundColor(Ui.BG);
        LinearLayout col = colBox();
        View pad = new View(this);
        col.addView(pad, new LinearLayout.LayoutParams(MP, statusBarHeight()));
        LinearLayout bar = rowBox();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(14), dp(8), dp(14), dp(8));
        bar.addView(iconButton(IconView.BACK, this::hideDownloadsPage),
                new LinearLayout.LayoutParams(dp(38), dp(38)));
        TextView t = Ui.tv(this, "下载管理", 14, Ui.TEXT, Ui.BOLD);
        t.setPadding(dp(10), 0, 0, 0);
        bar.addView(t, new LinearLayout.LayoutParams(0, WC, 1f));
        bar.addView(iconButton(IconView.REFRESH, this::renderDownloads),
                new LinearLayout.LayoutParams(dp(38), dp(38)));
        col.addView(bar);
        View dline2 = new View(this);
        dline2.setBackgroundColor(Ui.LINE);
        col.addView(dline2, new LinearLayout.LayoutParams(MP, dp(1)));
        ScrollView sc = new ScrollView(this);
        downloadsList = colBox();
        downloadsList.setPadding(dp(12), dp(6), dp(12), dp(24));
        sc.addView(downloadsList, new FrameLayout.LayoutParams(MP, WC));
        col.addView(sc, new LinearLayout.LayoutParams(MP, 0, 1f));
        downloadsPage.addView(col, new FrameLayout.LayoutParams(MP, MP));
        root.addView(downloadsPage, new FrameLayout.LayoutParams(MP, MP));
        downloadsPage.setVisibility(View.GONE);
    }
    private void renderDownloads() {
        if (downloadsList == null) return;
        downloadsList.removeAllViews();
        final DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
        int count = 0;
        try {
            Cursor c = dm.query(new DownloadManager.Query().setFilterByStatus(
                    DownloadManager.STATUS_RUNNING | DownloadManager.STATUS_PENDING | DownloadManager.STATUS_PAUSED
                            | DownloadManager.STATUS_SUCCESSFUL | DownloadManager.STATUS_FAILED));
            while (c != null && c.moveToNext()) {
                final long id = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID));
                String nm = c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE));
                int st = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                long done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                long total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
                String state = st == DownloadManager.STATUS_SUCCESSFUL ? "已完成"
                        : st == DownloadManager.STATUS_RUNNING ? "下载中 " + fmtSize(done) + " / " + fmtSize(total)
                        : st == DownloadManager.STATUS_FAILED ? "失败" : "等待中";
                downloadsList.addView(drawerItem(IconView.LINK, nm == null ? "文件" : nm, state,
                        () -> openDownloaded(dm, id, st), false));
                count++;
            }
            if (c != null) c.close();
        } catch (Exception ignored) {
        }
        if (count == 0) {
            TextView e = Ui.tv(this, "还没有下载过文件。", 12, Ui.DIM, Ui.SANS);
            e.setPadding(dp(10), dp(26), dp(10), dp(26));
            downloadsList.addView(e);
        }
    }
    private void showDownloads() {
        LinearLayout card = openOverlay("下载管理");
        if (card == null) return;
        final DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
        int count = 0;
        try {
            Cursor c = dm.query(new DownloadManager.Query().setFilterByStatus(
                    DownloadManager.STATUS_RUNNING | DownloadManager.STATUS_PENDING | DownloadManager.STATUS_PAUSED
                            | DownloadManager.STATUS_SUCCESSFUL | DownloadManager.STATUS_FAILED));
            while (c != null && c.moveToNext()) {
                final long id = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID));
                String nm = c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE));
                int st = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                long done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                long total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
                String state = st == DownloadManager.STATUS_SUCCESSFUL ? "已完成"
                        : st == DownloadManager.STATUS_RUNNING ? "下载中 " + fmtSize(done) + " / " + fmtSize(total)
                        : st == DownloadManager.STATUS_FAILED ? "失败" : "等待中";
                card.addView(drawerItem(IconView.LINK, nm == null ? "文件" : nm, state,
                        () -> openDownloaded(dm, id, st), false));
                count++;
            }
            if (c != null) c.close();
        } catch (Exception ignored) {
        }
        if (count == 0) {
            TextView e = Ui.tv(this, "还没有下载过文件。", 12, Ui.DIM, Ui.SANS);
            e.setPadding(dp(6), dp(16), dp(6), dp(16));
            card.addView(e);
        }
        addActions(card, "关闭", "刷新", () -> {
            hideOverlay();
            showDownloads();
        });
    }
    private void openDownloaded(DownloadManager dm, long id, int status) {
        if (status != DownloadManager.STATUS_SUCCESSFUL) {
            Toast.makeText(this, "还没下载完", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Uri u = dm.getUriForDownloadedFile(id);
            if (u == null) {
                Toast.makeText(this, "文件已被移动或删除", Toast.LENGTH_SHORT).show();
                return;
            }
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(u, dm.getMimeTypeForDownloadedFile(id));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "没有能打开它的应用", Toast.LENGTH_SHORT).show();
        }
    }
    public class JsBridge {
        @JavascriptInterface
        public void setPath(final String p) {
            runOnUiThread(() -> {
                if (filePathTitle != null) filePathTitle.setText(p == null || p.isEmpty() ? "/" : p);
            });
        }
        @JavascriptInterface
        public void toast(final String s) {
            runOnUiThread(() -> Toast.makeText(MainActivity.this, s == null ? "" : s, Toast.LENGTH_SHORT).show());
        }
        @JavascriptInterface
        public void previewClosed() {
            runOnUiThread(() -> {
                setPreviewMode(false);
                if (web != null) web.evaluateJavascript("try{VC.where()}catch(e){}", null);
            });
        }
        @JavascriptInterface
        public void setSide(final int side) {
            runOnUiThread(() -> {
                if (fileSideLbl != null) fileSideLbl.setText(side == 1 ? "右" : "左");
            });
        }
        @JavascriptInterface
        public void preview(final String path) {
            runOnUiThread(() -> {
                setPreviewMode(true);
                if (filePathTitle == null) return;
                String t = path == null ? "" : path;
                int k = t.lastIndexOf('/');
                if (k >= 0) t = t.substring(k + 1);
                filePathTitle.setText(t);
            });
        }
    }
    private boolean handleUrl(String url) {
        if (url == null || url.isEmpty()) return false;
        // 同一台节点上的链接交给 WebView 自己处理：它带 Cookie，
        // /dl/ 会走 onDownloadStart → DownloadManager 直接落到「下载」目录。
        if (!base.isEmpty() && url.startsWith(base)) return false;
        if (url.contains("/dl/") || url.contains("/raw?")) {
            try {
                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
            } catch (Exception e) {
                Toast.makeText(this, "没有可用的浏览器打开它", Toast.LENGTH_SHORT).show();
            }
            return true;
        }
        return false;
    }

    // ---------------- 网络工具 ----------------

    private String http(String url, String method, String body, boolean probe) {
        return http(url, method, body, probe, null);
    }

    private String http(String url, String method, String body, boolean probe, String sess) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(900);
            c.setReadTimeout(2500);
            c.setRequestMethod(method);
            c.setRequestProperty("X-VoidCloud-Device", deviceId());
            if (probe) c.setRequestProperty("X-VoidCloud-Probe", PROBE);
            if (sess != null && !sess.isEmpty()) c.setRequestProperty("X-VoidCloud-Session", sess);
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                OutputStream os = c.getOutputStream();
                os.write(body.getBytes("UTF-8"));
                os.flush();
                os.close();
            }
            int code = c.getResponseCode();
            InputStream is = (code >= 400) ? c.getErrorStream() : c.getInputStream();
            if (is == null) return "";
            BufferedReader r = new BufferedReader(new InputStreamReader(is, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            r.close();
            return sb.toString();
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private String jsonField(String json, String key) {
        if (json == null) return null;
        String k = "\"" + key + "\"";
        int i = json.indexOf(k);
        if (i < 0) return null;
        int c = json.indexOf(':', i + k.length());
        if (c < 0) return null;
        int q1 = json.indexOf('"', c + 1);
        if (q1 < 0) return null;
        int q2 = json.indexOf('"', q1 + 1);
        if (q2 < 0) return null;
        return json.substring(q1 + 1, q2);
    }

    private int jsonInt(String json, String key, int def) {
        if (json == null) return def;
        String k = "\"" + key + "\"";
        int i = json.indexOf(k);
        if (i < 0) return def;
        int c = json.indexOf(':', i + k.length());
        if (c < 0) return def;
        int e = c + 1;
        while (e < json.length() && "-0123456789".indexOf(json.charAt(e)) < 0) e++;
        int f = e;
        while (f < json.length() && "-0123456789".indexOf(json.charAt(f)) >= 0) f++;
        if (f <= e) return def;
        try {
            return Integer.parseInt(json.substring(e, f));
        } catch (Exception ex) {
            return def;
        }
    }

    private long jsonLong(String json, String key, long def) {
        if (json == null) return def;
        String k = "\"" + key + "\"";
        int i = json.indexOf(k);
        if (i < 0) return def;
        int c = json.indexOf(':', i + k.length());
        if (c < 0) return def;
        int e = c + 1;
        while (e < json.length() && "-0123456789".indexOf(json.charAt(e)) < 0) e++;
        int f = e;
        while (f < json.length() && "-0123456789".indexOf(json.charAt(f)) >= 0) f++;
        if (f <= e) return def;
        try {
            return Long.parseLong(json.substring(e, f));
        } catch (Exception ex) {
            return def;
        }
    }

    private String jsonEscape(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    // ---------------- 节点数据 ----------------

    private Node findNode(String url) {
        String u = normalize(url);
        for (Node n : nodes) if (n.url.equals(u)) return n;
        return null;
    }

    private boolean isLocal(String host) {
        if ("127.0.0.1".equals(host) || "localhost".equals(host)) return true;
        String ip = myIp();
        return ip != null && ip.equals(host);
    }

    private String myIp() {
        if (myIpCache == null) myIpCache = wifiIp();
        return myIpCache;
    }

    private void saveNodes() {
        StringBuilder sb = new StringBuilder();
        for (Node n : nodes) {
            sb.append(n.url).append('\t').append(n.local ? 1 : 0).append('\t')
                    .append(n.device == null ? "" : n.device).append('\t')
                    .append(n.name == null ? "" : n.name).append('\t')
                    .append(n.engine == null ? "" : n.engine).append('\n');
        }
        prefs().edit().putString("node_list", sb.toString()).apply();
    }

    private void loadNodes() {
        String raw = prefs().getString("node_list", "");
        if (raw == null || raw.isEmpty()) return;
        for (String line : raw.split("\n")) {
            String s = line.trim();
            if (s.isEmpty()) continue;
            String[] p = s.split("\t");
            String u = normalize(p[0]);
            if (findNode(u) != null) continue;
            Node n = new Node(u);
            n.local = p.length > 1 ? "1".equals(p[1]) : isLocal(n.host);
            n.device = p.length > 2 ? p[2] : "";
            n.name = p.length > 3 ? p[3] : "";
            n.engine = p.length > 4 ? p[4] : "";
            if (n.local) {
                boolean twin = false;
                for (Node x : nodes) {
                    if (x.local && x.port == n.port) {
                        twin = true;
                        break;
                    }
                }
                if (twin) continue;
            }
            nodes.add(n);
        }
    }

    private String normalize(String u) {
        String s = u.trim();
        if (!s.startsWith("http://") && !s.startsWith("https://")) s = "http://" + s;
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    private String hostOf(String url) {
        try {
            return new URL(url).getHost();
        } catch (Exception e) {
            return "";
        }
    }

    private int portOfUrl(String u) {
        try {
            int p = new URL(u).getPort();
            return p > 0 ? p : 80;
        } catch (Exception e) {
            return 8080;
        }
    }

    private boolean isLoopback(String host) {
        return "127.0.0.1".equals(host) || "localhost".equals(host) || "::1".equals(host);
    }

    private String gatewayIp() {
        try {
            android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager)
                    getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            android.net.DhcpInfo info = wm.getDhcpInfo();
            int gw = info.gateway;
            if (gw == 0) return null;
            return (gw & 0xFF) + "." + ((gw >> 8) & 0xFF) + "." + ((gw >> 16) & 0xFF) + "." + ((gw >> 24) & 0xFF);
        } catch (Exception e) {
            return null;
        }
    }

    private String wifiIp() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                    InetAddress a = ia.getAddress();
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) {
                        return a.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    // ---------------- 生命周期 ----------------

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == REQ_FILE && fileCallback != null) {
            Uri[] out = null;
            if (res == RESULT_OK && data != null) {
                if (data.getClipData() != null) {
                    int n = data.getClipData().getItemCount();
                    out = new Uri[n];
                    for (int i = 0; i < n; i++) out[i] = data.getClipData().getItemAt(i).getUri();
                } else if (data.getData() != null) {
                    out = new Uri[]{data.getData()};
                }
            }
            fileCallback.onReceiveValue(out);
            fileCallback = null;
            return;
        }
        super.onActivityResult(req, res, data);
    }

    @Override
    public void onBackPressed() {
        if (overlayLayer != null && overlayLayer.getVisibility() == View.VISIBLE) {
            hideOverlay();
            return;
        }
        if (subVisible()) {
            closeSubPage();
            return;
        }
        if (drawerOpen) {
            closeDrawer();
            return;
        }
        if (downloadsPage != null && downloadsPage.getVisibility() == View.VISIBLE) {
            hideDownloadsPage();
            return;
        }
        if (filesVisible()) {
            if (previewMode) {
                js("VC.closePreview()");
                return;
            }
            if (web != null && web.canGoBack()) web.goBack();
            else hideFiles();
            return;
        }
        if (tabIndex != 0) {
            setTab(0);
            return;
        }
        confirmExit();
    }

    private void confirmExit() {
        showConfirmOverlay("离开地脉直连？", "会话会保留，下次进来不用再输一次口令。", "退出", this::finish);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent e) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            onBackPressed();
            return true;
        }
        return super.onKeyDown(keyCode, e);
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            try {
                web.destroy();
            } catch (Exception ignored) {
            }
        }
        pool.shutdownNow();
        super.onDestroy();
    }
}