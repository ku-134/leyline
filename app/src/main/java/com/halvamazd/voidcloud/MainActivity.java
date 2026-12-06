package com.halvamazd.voidcloud;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private static final int REQ_FILE = 1001;
    private static final int[] PORTS = {8080, 8081, 8000, 5000, 8765, 9000, 3000};
    private static final String PROBE = "nahida";
    private static final String VERSION = "2.3";

    private static final int C_BG = 0xFF0E1811;
    private static final int C_BAR = 0xFF14211A;
    private static final int C_CARD = 0xFF182620;
    private static final int C_LINE = 0xFF23342B;
    private static final int C_ACCENT = 0xFF7FD18A;
    private static final int C_TEXT = 0xFFDFEADF;
    private static final int C_DIM = 0xFF6B7A6D;
    private static final int C_BLUE = 0xFF8AA6C0;

    private static class Node {
        String url;
        String host;
        int port;
        boolean local;
    }

    private WebView web;
    private TextView titleText;
    private TextView statusLine;
    private LinearLayout nodeListLocal;
    private LinearLayout nodeListOther;
    private LinearLayout homePage;
    private View mask;
    private View panel;
    private boolean drawerOpen = false;
    private float edgeDownX = 0;
    private boolean edgeDragging = false;
    private FrameLayout overlayLayer;

    private ValueCallback<Uri[]> fileCallback;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newFixedThreadPool(32);

    private final List<Node> nodes = new ArrayList<>();
    private String base = "";
    private boolean scanning = false;
    private String myIpCache = null;

    // ---------------- 基础工具 ----------------

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private SharedPreferences prefs() {
        return getSharedPreferences("leyline", MODE_PRIVATE);
    }

    private TextView tv(String text, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    private GradientDrawable round(int color, int radiusDp, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0) g.setStroke(dp(1), strokeColor);
        return g;
    }

    private Button iconBtn(String label, int sp) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(sp);
        b.setTextColor(C_TEXT);
        b.setBackgroundColor(0x00000000);
        b.setPadding(dp(10), 0, dp(10), 0);
        b.setMinWidth(dp(46));
        b.setMinimumWidth(dp(46));
        b.setAllCaps(false);
        return b;
    }

    private LinearLayout.LayoutParams wrapLP(int topMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(topMargin);
        return lp;
    }

    // ---------------- 入口 ----------------

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        loadNodes();
        buildUi();
        String last = prefs().getString("last_base", "");
        String sess = prefs().getString("session", "");
        if (!last.isEmpty() && !sess.isEmpty()) {
            tryAutoLogin(last, sess);
        } else {
            if (!last.isEmpty() && !hasNode(last)) addNode(last);
            updateTitle();
            ui.postDelayed(this::discover, 250);
        }
    }

    // ---------------- 界面骨架 ----------------

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(C_BG);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(C_BAR);
        bar.setPadding(dp(4), dp(4), dp(4), dp(4));

        Button menuBtn = iconBtn("☰", 20);
        menuBtn.setOnClickListener(v -> openDrawer());
        bar.addView(menuBtn);

        titleText = tv("未连接", 14, C_TEXT);
        titleText.setSingleLine(true);
        titleText.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        titleText.setGravity(Gravity.CENTER);
        bar.addView(titleText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button reload = iconBtn("⟳", 19);
        reload.setOnClickListener(v -> onRefresh());
        bar.addView(reload);

        page.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout content = new FrameLayout(this);

        web = new WebView(this);
        setupWeb();
        web.setVisibility(View.GONE);
        content.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        homePage = buildHomeShell();
        content.addView(homePage, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        page.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(page, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        mask = new View(this);
        mask.setBackgroundColor(0x99000000);
        mask.setVisibility(View.GONE);
        mask.setOnClickListener(v -> closeDrawer());
        root.addView(mask, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        panel = buildDrawer();
        int pw = (int) (getResources().getDisplayMetrics().widthPixels * 0.78f);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(pw, ViewGroup.LayoutParams.MATCH_PARENT);
        plp.gravity = Gravity.START;
        panel.setVisibility(View.GONE);
        root.addView(panel, plp);

        View edge = new View(this);
        edge.setBackgroundColor(0x00000000);
        FrameLayout.LayoutParams elp = new FrameLayout.LayoutParams(dp(18), ViewGroup.LayoutParams.MATCH_PARENT);
        elp.gravity = Gravity.START;
        edge.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    edgeDownX = e.getRawX();
                    edgeDragging = true;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (edgeDragging && e.getRawX() - edgeDownX > dp(36)) {
                        edgeDragging = false;
                        openDrawer();
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    edgeDragging = false;
                    return true;
                default:
                    return false;
            }
        });
        root.addView(edge, elp);

        overlayLayer = new FrameLayout(this);
        overlayLayer.setBackgroundColor(0x99000000);
        overlayLayer.setVisibility(View.GONE);
        overlayLayer.setOnClickListener(v -> hideOverlay());
        root.addView(overlayLayer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(root);
    }

    private LinearLayout buildHomeShell() {
        LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.VERTICAL);

        ScrollView sc = new ScrollView(this);
        sc.setBackgroundColor(C_BG);
        sc.setFillViewport(true);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(16), dp(18), dp(28));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setBackground(round(C_CARD, 16, C_LINE));
        head.setPadding(dp(18), dp(16), dp(18), dp(16));

        TextView t1 = tv("地脉节点", 20, C_TEXT);
        head.addView(t1);

        statusLine = tv("正在寻找…", 12, C_DIM);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(6);
        head.addView(statusLine, slp);

        box.addView(head, wrapLP(0));

        box.addView(sectionTitle("本机地脉"), wrapLP(20));
        nodeListLocal = new LinearLayout(this);
        nodeListLocal.setOrientation(LinearLayout.VERTICAL);
        box.addView(nodeListLocal, wrapLP(8));

        box.addView(sectionTitle("局域网中的其他地脉"), wrapLP(20));
        nodeListOther = new LinearLayout(this);
        nodeListOther.setOrientation(LinearLayout.VERTICAL);
        box.addView(nodeListOther, wrapLP(8));

        LinearLayout acts = new LinearLayout(this);
        acts.setOrientation(LinearLayout.HORIZONTAL);

        Button find = new Button(this);
        find.setText("重新寻找");
        find.setAllCaps(false);
        find.setTextSize(13);
        find.setTextColor(C_BG);
        find.setBackground(round(C_ACCENT, 12, 0));
        find.setOnClickListener(v -> discover());
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        flp.rightMargin = dp(10);
        acts.addView(find, flp);

        Button manual = new Button(this);
        manual.setText("手动地址");
        manual.setAllCaps(false);
        manual.setTextSize(13);
        manual.setTextColor(C_ACCENT);
        manual.setBackground(round(0x00000000, 12, C_LINE));
        manual.setOnClickListener(v -> showManualOverlay());
        acts.addView(manual, new LinearLayout.LayoutParams(0, dp(44), 1f));

        box.addView(acts, wrapLP(22));

        TextView tip = tv("点一个节点就能进去；切换节点、断开连接在左上角菜单里。", 11, C_DIM);
        tip.setLineSpacing(dp(3), 1f);
        box.addView(tip, wrapLP(14));

        sc.addView(box, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        holder.addView(sc, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return holder;
    }

    private TextView sectionTitle(String s) {
        return tv(s, 13, C_ACCENT);
    }

    // ---------------- 抽屉 ----------------

    private View buildDrawer() {
        LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.VERTICAL);
        holder.setBackgroundColor(0xFF101C15);

        ScrollView sc = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(18), dp(30), dp(18), dp(20));

        android.widget.ImageView logo = new android.widget.ImageView(this);
        logo.setImageResource(R.mipmap.ic_launcher);
        logo.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        head.addView(logo, new LinearLayout.LayoutParams(dp(48), dp(48)));

        LinearLayout headCol = new LinearLayout(this);
        headCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        hlp.leftMargin = dp(12);
        TextView appName = tv("地脉直连", 19, C_TEXT);
        TextView appSub = tv("Leyline · v" + VERSION, 11, C_DIM);
        headCol.addView(appName);
        headCol.addView(appSub);
        head.addView(headCol, hlp);

        box.addView(head);

        box.addView(drawerItem("⌂", "主页", "节点列表与连接状态", v -> goHome()));

        box.addView(drawerItem("◎", "切换节点", "本机与局域网里的地脉", v -> showNodeListOverlay()));

        box.addView(drawerItem("＋", "手动地址", "对方没被扫到的时候", v -> showManualOverlay()));

        box.addView(drawerItem("⏻", "断开连接", "清掉会话，回到主页", v -> disconnect()));

        box.addView(divider());

        box.addView(drawerItem("❤", "诊断日志", "leyline_diag.txt", v -> showDiag()));

        box.addView(drawerItem("ℹ", "关于", "地脉直连 · 局域网私有通道", v -> showAbout()));

        TextView foot = tv("只走局域网，不出公网。", 10, 0xFF3E5346);
        foot.setPadding(dp(20), dp(24), dp(20), dp(24));
        box.addView(foot);

        sc.addView(box);
        holder.addView(sc, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return holder;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(C_LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        lp.leftMargin = dp(18);
        lp.rightMargin = dp(18);
        lp.topMargin = dp(8);
        lp.bottomMargin = dp(8);
        v.setLayoutParams(lp);
        return v;
    }

    private View drawerItem(String icon, String title, String sub, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(20), dp(14), dp(20), dp(14));

        TextView ic = tv(icon, 17, C_ACCENT);
        ic.setGravity(Gravity.CENTER);
        row.addView(ic, new LinearLayout.LayoutParams(dp(30), ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = dp(10);
        TextView t = tv(title, 15, C_TEXT);
        col.addView(t);
        if (sub != null) {
            TextView s = tv(sub, 11, C_DIM);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = dp(2);
            col.addView(s, slp);
        }
        row.addView(col, clp);

        row.setOnClickListener(v -> {
            closeDrawer();
            ui.postDelayed(() -> click.onClick(v), 170);
        });
        return row;
    }

    private void openDrawer() {
        if (drawerOpen) return;
        drawerOpen = true;
        int w = panel.getWidth() > 0 ? panel.getWidth() : (int) (getResources().getDisplayMetrics().widthPixels * 0.78f);
        panel.setVisibility(View.VISIBLE);
        panel.setTranslationX(-w);
        mask.setVisibility(View.VISIBLE);
        mask.setAlpha(0f);
        panel.animate().translationX(0f).setDuration(220).start();
        mask.animate().alpha(1f).setDuration(220).start();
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

    // ---------------- 主页节点列表 ----------------

    private void refreshNodes() {
        if (nodeListLocal == null) return;
        nodeListLocal.removeAllViews();
        nodeListOther.removeAllViews();
        int nl = 0, no = 0;
        for (Node n : nodes) {
            View row = nodeRow(n);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(8);
            if (n.local) {
                nodeListLocal.addView(row, lp);
                nl++;
            } else {
                nodeListOther.addView(row, lp);
                no++;
            }
        }
        if (nl == 0) nodeListLocal.addView(emptyRow("本机还没有地脉服务在应答"));
        if (no == 0) nodeListOther.addView(emptyRow("同网段暂时没有别的节点"));
        updateTitle();
    }

    private View emptyRow(String s) {
        TextView t = tv(s, 12, 0xFF4C6152);
        t.setPadding(dp(6), dp(4), dp(6), dp(10));
        return t;
    }

    private View nodeRow(final Node n) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(13), dp(14), dp(13));
        row.setBackground(round(C_CARD, 14, C_LINE));

        View dot = new View(this);
        GradientDrawable dg = new GradientDrawable();
        dg.setShape(GradientDrawable.OVAL);
        dg.setColor(n.local ? C_ACCENT : C_BLUE);
        dot.setBackground(dg);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(8), dp(8));
        dlp.rightMargin = dp(12);
        row.addView(dot, dlp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        String name = n.host + ":" + n.port;
        TextView main = tv(name, 15, C_TEXT);
        main.setSingleLine(true);
        main.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        col.addView(main);

        StringBuilder sb = new StringBuilder(n.local ? "本机地脉" : "局域网节点");
        if (n.url.equals(base)) sb.append(" · 已连接");
        if (n.url.equals(prefs().getString("last_base", ""))) sb.append(" · 上次用过");
        TextView sub = tv(sb.toString(), 11, n.url.equals(base) ? C_ACCENT : C_DIM);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(3);
        col.addView(sub, slp);

        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView arrow = tv("›", 20, C_DIM);
        row.addView(arrow);

        row.setOnClickListener(v -> openNode(n));
        row.setOnLongClickListener(v -> {
            showNodeMenu(n);
            return true;
        });
        return row;
    }

    private void removeNode(Node n) {
        nodes.remove(n);
        if (n.url.equals(base)) disconnect();
        saveNodes();
        refreshNodes();
        setStatus("已从列表移除 " + n.host);
    }

    // ---------------- 节点数据 ----------------

    private boolean hasNode(String url) {
        String u = normalize(url);
        for (Node n : nodes) if (n.url.equals(u)) return true;
        return false;
    }

    private boolean addNode(String url) {
        String u = normalize(url);
        for (Node n : nodes) {
            if (n.url.equals(u)) {
                return false;
            }
        }
        Node n = new Node();
        n.url = u;
        n.host = hostOf(u);
        n.port = portOf(u);
        n.local = isLocal(n.host);
        nodes.add(n);
        saveNodes();
        refreshNodes();
        return true;
    }

    private String normalize(String u) {
        String s = u.trim();
        if (!s.startsWith("http://") && !s.startsWith("https://")) s = "http://" + s;
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    private int portOf(String u) {
        try {
            URL url = new URL(u);
            return url.getPort() > 0 ? url.getPort() : 80;
        } catch (Exception e) {
            return 8080;
        }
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
            sb.append(n.url).append('\t').append(n.local ? 1 : 0).append('\n');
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
            if (hasNode(u)) continue;
            Node n = new Node();
            n.url = u;
            n.host = hostOf(u);
            n.port = portOf(u);
            n.local = p.length > 1 ? "1".equals(p[1]) : isLocal(n.host);
            nodes.add(n);
        }
    }

    // ---------------- 连接流程 ----------------

    private void openNode(final Node n) {
        final String sess = prefs().getString("session", "");
        final boolean same = n.url.equals(prefs().getString("last_base", ""));
        if (!sess.isEmpty() && same) {
            setStatus("正在验证会话…");
            pool.execute(() -> {
                String r = http(n.url + "/api/sig?path=", "GET", null, false, sess);
                final boolean ok = r != null && r.contains("\"n\"");
                ui.post(() -> {
                    if (ok) applyCookieAndLoad(n.url, sess);
                    else {
                        prefs().edit().remove("session").apply();
                        showPassOverlay(n);
                    }
                });
            });
            return;
        }
        showPassOverlay(n);
    }

    private void showPassOverlay(final Node n) {
        LinearLayout card = openOverlay("连接地脉节点");
        if (card == null) return;
        addBody(card, tv("要连的是 " + n.host + ":" + n.port, 12, C_DIM));
        final EditText pw = inputBox("口令", true);
        addBody(card, pw);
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
        final EditText et = inputBox("192.168.2.210:8080", false);
        String last = prefs().getString("last_base", "");
        if (!last.isEmpty()) et.setText(last.replaceFirst("^https?://", ""));
        addBody(card, et);
        addActions(card, "取消", "下一步", () -> {
            String s = et.getText().toString().trim();
            if (s.isEmpty()) {
                Toast.makeText(this, "地址不能空着", Toast.LENGTH_SHORT).show();
                return;
            }
            String u = normalize(s);
            addNode(u);
            hideOverlay();
            for (Node n : nodes) {
                if (n.url.equals(u)) {
                    showPassOverlay(n);
                    return;
                }
            }
        });
    }

    private void auth(final String target, final String pass) {
        setStatus("正在与 " + hostOf(target) + " 握手…");
        Toast.makeText(this, "正在握手…", Toast.LENGTH_SHORT).show();
        pool.execute(() -> {
            String hs = http(target + "/api/handshake", "POST", null, true);
            String nonce = jsonField(hs, "challenge");
            if (nonce == null) {
                String e = jsonField(hs, "error");
                final String msg = e == null ? "对方没有说话" : e;
                ui.post(() -> {
                    setStatus("握手失败：" + msg);
                    Toast.makeText(this, "握手失败：" + msg, Toast.LENGTH_LONG).show();
                });
                return;
            }
            String body = "{\"challenge\":\"" + nonce + "\",\"pass\":\"" + jsonEscape(pass) + "\"}";
            String rs = http(target + "/api/auth", "POST", body, false);
            String sess = jsonField(rs, "session");
            if (sess == null) {
                String e = jsonField(rs, "error");
                final String msg = e == null ? "未知原因" : e;
                ui.post(() -> {
                    setStatus("验证没通过：" + msg);
                    Toast.makeText(this, "验证没通过：" + msg, Toast.LENGTH_LONG).show();
                });
                return;
            }
            prefs().edit().putString("last_base", target).putString("session", sess).apply();
            if (!hasNode(target)) addNode(target);
            ui.post(() -> applyCookieAndLoad(target, sess));
        });
    }

    private void tryAutoLogin(final String url, final String sess) {
        setStatus("正在回到上次的地脉…");
        pool.execute(() -> {
            String r = http(url + "/api/sig?path=", "GET", null, false, sess);
            final boolean ok = r != null && r.contains("\"n\"");
            ui.post(() -> {
                if (ok) {
                    addNode(url);
                    applyCookieAndLoad(url, sess);
                } else {
                    prefs().edit().remove("session").apply();
                    addNode(url);
                    goHome();
                    discover();
                }
            });
        });
    }

    private void applyCookieAndLoad(String baseUrl, String session) {
        base = baseUrl;
        try {
            CookieManager cm = CookieManager.getInstance();
            cm.setAcceptCookie(true);
            cm.setCookie(baseUrl, "vc=" + session + "; path=/");
            cm.flush();
        } catch (Exception ignored) {
        }
        homePage.setVisibility(View.GONE);
        web.setVisibility(View.VISIBLE);
        updateTitle();
        refreshNodes();
        setStatus("已连接到 " + hostOf(baseUrl));
        web.loadUrl(baseUrl + "/");
    }

    private void disconnect() {
        base = "";
        prefs().edit().remove("session").apply();
        try {
            CookieManager cm = CookieManager.getInstance();
            cm.removeAllCookies(null);
            cm.flush();
        } catch (Exception ignored) {
        }
        try {
            web.loadUrl("about:blank");
        } catch (Exception ignored) {
        }
        goHome();
        refreshNodes();
        Toast.makeText(this, "已断开连接", Toast.LENGTH_SHORT).show();
    }

    private void goHome() {
        web.setVisibility(View.GONE);
        homePage.setVisibility(View.VISIBLE);
        updateTitle();
    }

    private void onRefresh() {
        if (base != null && !base.isEmpty() && web.getVisibility() == View.VISIBLE) {
            web.reload();
        } else {
            discover();
        }
    }

    private void updateTitle() {
        if (titleText == null) return;
        if (!base.isEmpty()) {
            titleText.setText(hostOf(base) + ":" + portOf(base));
        } else if (scanning) {
            titleText.setText("正在寻找地脉…");
        } else {
            titleText.setText("未连接");
        }
    }

    private void setStatus(String s) {
        if (statusLine != null) statusLine.setText(s);
        updateTitle();
    }

    // ---------------- 发现 ----------------

    private void discover() {
        if (scanning) return;
        scanning = true;
        diag("=== discover " + new java.util.Date());
        setStatus(nodes.isEmpty() ? "正在扫描本机与局域网…" : "正在再找一次，已有 " + nodes.size() + " 个节点");
        myIpCache = null;

        String ip = wifiIp();
        Set<String> hosts = new LinkedHashSet<>();
        hosts.add("127.0.0.1");
        if (ip != null) hosts.add(ip);
        hosts.add("localhost");
        String lastBase = prefs().getString("last_base", "");
        if (!lastBase.isEmpty()) {
            String h = hostOf(lastBase);
            if (!h.isEmpty()) hosts.add(h);
        }
        for (String h : hosts) {
            for (int p : PORTS) {
                probe("http://" + h + ":" + p);
            }
        }
        ui.postDelayed(this::scanSubnets, 1800);
        ui.postDelayed(() -> {
            scanning = false;
            flushDiag();
            if (nodes.isEmpty()) {
                setStatus("没找到节点。检查一下守护是否在跑，或手动填地址。");
            } else {
                setStatus("找到 " + nodes.size() + " 个节点");
            }
            updateTitle();
        }, 22000);
    }

    private void probe(final String u) {
        pool.execute(() -> {
            String r = http(u + "/api/ping", "GET", null, true);
            if ("voidcloud".equals(jsonField(r, "app"))) {
                ui.post(() -> {
                    if (addNode(u)) {
                        diag("hit " + u);
                        setStatus("找到 " + nodes.size() + " 个节点");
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
            diag("scan: no prefix");
            return;
        }
        for (final String prefix : prefixes) {
            diag("scan " + prefix + "x:8080");
            for (int i = 1; i < 255; i++) {
                final String host = prefix + i;
                pool.execute(() -> {
                    String r = http("http://" + host + ":8080/api/ping", "GET", null, true);
                    if ("voidcloud".equals(jsonField(r, "app"))) {
                        final String u = "http://" + host + ":8080";
                        ui.post(() -> {
                            if (addNode(u)) {
                                diag("scan hit " + host);
                                setStatus("找到 " + nodes.size() + " 个节点");
                            }
                        });
                    }
                });
            }
        }
    }

    private void showNodeListOverlay() {
        if (nodes.isEmpty()) {
            Toast.makeText(this, "还没有节点，先找一次或手动填地址", Toast.LENGTH_SHORT).show();
            return;
        }
        LinearLayout card = openOverlay("切换地脉节点");
        if (card == null) return;
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        for (final Node n : nodes) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(6), dp(11), dp(6), dp(11));
            row.addView(tv(n.host + ":" + n.port, 14, n.url.equals(base) ? C_ACCENT : C_TEXT));
            StringBuilder sb = new StringBuilder(n.local ? "本机地脉" : "局域网节点");
            if (n.url.equals(base)) sb.append(" ·已连接");
            if (n.url.equals(prefs().getString("last_base", ""))) sb.append(" ·上次用过");
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = dp(3);
            row.addView(tv(sb.toString(), 11, C_DIM), slp);
            row.setOnClickListener(v -> {
                hideOverlay();
                openNode(n);
            });
            list.addView(row);
        }
        ScrollView sc = new ScrollView(this);
        sc.addView(list, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(250));
        slp.topMargin = dp(10);
        card.addView(sc, slp);
        addActions(card, "收起", null, null);
    }

    // ---------------- 诊断与关于 ----------------

    // ---------------- 内联弹层 ----------------

    private void hideOverlay() {
        if (overlayLayer != null) {
            overlayLayer.removeAllViews();
            overlayLayer.setVisibility(View.GONE);
        }
    }

    private LinearLayout openOverlay(String title) {
        if (overlayLayer == null) return null;
        overlayLayer.removeAllViews();
        overlayLayer.setVisibility(View.VISIBLE);

        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(22), dp(22), dp(22), dp(22));
        wrap.setOnClickListener(v -> {
        });

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(C_CARD, 18, C_LINE));
        card.setPadding(dp(20), dp(18), dp(20), dp(12));
        card.setOnClickListener(v -> {
        });

        card.addView(tv(title, 17, C_TEXT));

        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.gravity = Gravity.CENTER;
        wrap.addView(card, clp);
        overlayLayer.addView(wrap, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return card;
    }

    private void addBody(LinearLayout card, View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        card.addView(v, lp);
    }

    private void addActions(LinearLayout card, String cancelText, String okText, final Runnable onOk) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.END);

        if (cancelText != null) {
            TextView c = tv(cancelText, 14, C_DIM);
            c.setPadding(dp(14), dp(12), dp(14), dp(8));
            c.setOnClickListener(v -> hideOverlay());
            row.addView(c);
        }
        if (okText != null) {
            TextView o = tv(okText, 14, C_ACCENT);
            o.setPadding(dp(16), dp(12), dp(6), dp(8));
            o.setOnClickListener(v -> {
                if (onOk != null) onOk.run();
                else hideOverlay();
            });
            row.addView(o);
        }

        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(10);
        card.addView(row, rlp);
    }

    private EditText inputBox(String hint, boolean password) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setSingleLine(true);
        e.setTextSize(14);
        e.setTextColor(C_TEXT);
        e.setHintTextColor(C_DIM);
        e.setBackground(round(0xFF101C15, 10, C_LINE));
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        if (password) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        }
        return e;
    }

    private void showInfoOverlay(String title, String message) {
        LinearLayout card = openOverlay(title);
        if (card == null) return;
        TextView body = tv(message, 13, C_DIM);
        body.setLineSpacing(dp(3), 1f);
        addBody(card, body);
        addActions(card, null, "知道了", null);
    }

    private void showConfirmOverlay(String title, String message, String okText, final Runnable onOk) {
        LinearLayout card = openOverlay(title);
        if (card == null) return;
        TextView body = tv(message, 13, C_DIM);
        body.setLineSpacing(dp(3), 1f);
        addBody(card, body);
        addActions(card, "取消", okText, () -> {
            hideOverlay();
            onOk.run();
        });
    }

    private TextView actionRow(String s) {
        TextView t = tv(s, 14, C_TEXT);
        t.setPadding(dp(6), dp(13), dp(6), dp(13));
        return t;
    }

    private void showNodeMenu(final Node n) {
        LinearLayout card = openOverlay(n.host + ":" + n.port);
        if (card == null) return;
        TextView copy = actionRow("复制地址");
        copy.setOnClickListener(v -> {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("leyline", n.url));
            hideOverlay();
            Toast.makeText(this, "地址已复制", Toast.LENGTH_SHORT).show();
        });
        addBody(card, copy);
        TextView rm = actionRow("从列表移除");
        rm.setTextColor(0xFFE08A7A);
        rm.setOnClickListener(v -> {
            hideOverlay();
            removeNode(n);
        });
        addBody(card, rm);
        addActions(card, "取消", null, null);
    }

    // ---------------- 诊断与关于 ----------------

    private void showDiag() {
        StringBuilder sb = new StringBuilder();
        try {
            java.io.File dir = getExternalFilesDir(null);
            if (dir != null) {
                java.io.File f = new java.io.File(dir, "leyline_diag.txt");
                if (f.exists()) {
                    BufferedReader r = new BufferedReader(new java.io.FileReader(f));
                    String line;
                    List<String> all = new ArrayList<>();
                    while ((line = r.readLine()) != null) all.add(line);
                    r.close();
                    int from = Math.max(0, all.size() - 40);
                    for (int i = from; i < all.size(); i++) sb.append(all.get(i)).append('\n');
                }
            }
        } catch (Exception e) {
            sb.append("读不到日志：").append(e.getMessage());
        }
        if (sb.length() == 0) sb.append("日志还是空的。");

        LinearLayout card = openOverlay("诊断日志");
        if (card == null) return;
        TextView body = tv(sb.toString(), 12, C_DIM);
        body.setLineSpacing(dp(3), 1f);
        ScrollView sc = new ScrollView(this);
        sc.addView(body, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(320));
        lp.topMargin = dp(12);
        card.addView(sc, lp);
        addActions(card, null, "知道了", null);
    }

    private void showAbout() {
        showInfoOverlay("地脉直连 v" + VERSION,
                "把手机变成只认专属客户端的局域网文件站。\n\n本机是节点时标绿点，局域网里别的机器标蓝点。只走局域网，不出公网。");
    }

    // ---------------- WebView ----------------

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
        web.setBackgroundColor(C_BG);

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, true);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                return handleUrl(req.getUrl() == null ? "" : req.getUrl().toString());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, String url) {
                return handleUrl(url);
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                if (url != null && (url.startsWith("http://") || url.startsWith("https://"))) {
                    updateTitle();
                }
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (fileCallback != null) {
                    fileCallback.onReceiveValue(null);
                }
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

    private boolean handleUrl(String url) {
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

    private String jsonEscape(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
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

    private String hostOf(String baseUrl) {
        try {
            return new URL(baseUrl).getHost();
        } catch (Exception e) {
            return "";
        }
    }

    private final List<String> diagLines = Collections.synchronizedList(new ArrayList<String>());

    private void diag(String s) {
        if (diagLines.size() < 800) diagLines.add(s);
    }

    private void flushDiag() {
        try {
            java.io.File dir = getExternalFilesDir(null);
            if (dir == null) return;
            java.io.File f = new java.io.File(dir, "leyline_diag.txt");
            java.io.FileWriter w = new java.io.FileWriter(f, true);
            synchronized (diagLines) {
                for (String s : diagLines) w.write(s + "\n");
                diagLines.clear();
            }
            w.close();
        } catch (Exception ignored) {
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
        if (drawerOpen) {
            closeDrawer();
            return;
        }
        if (web != null && web.getVisibility() == View.VISIBLE) {
            if (web.canGoBack()) {
                web.goBack();
            } else {
                goHome();
            }
            return;
        }
        confirmExit();
    }

    private void confirmExit() {
        showConfirmOverlay("离开地脉直连？", "会话会保留，下次进来不用重新输入口令。", "退出", new Runnable() {
            @Override
            public void run() {
                finish();
            }
        });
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
        try {
            web.destroy();
        } catch (Exception ignored) {
        }
        pool.shutdownNow();
        super.onDestroy();
    }
}