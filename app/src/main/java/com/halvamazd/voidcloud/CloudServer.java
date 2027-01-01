package com.halvamazd.voidcloud;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.os.Environment;
import android.util.Base64;
import android.webkit.MimeTypeMap;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * 地脉服务端（Java 版）。零第三方依赖，只认地脉直连客户端。
 * 与 cloud_server.py 的接口、口令、HMAC 口径保持一致。
 */
public class CloudServer {

    public static final String PASS = "世界树";
    private static final String PROBE_HEADER = "x-voidcloud-probe";
    private static final String PROBE_VALUE = "nahida";
    private static final long SESSION_TTL = 7L * 24 * 3600 * 1000;
    private static final long DL_TTL = 6L * 3600 * 1000;
    // 读请求头的超时：短请求 10s 足够；上传慢，由上传池单独放宽到 60s。
    private static final int HEAD_TIMEOUT = 10000;
    private static final int UPLOAD_TIMEOUT = 60000;

    public interface Log {
        void onLog(String msg);
    }

    private final Context ctx;
    private final File root;
    private final File cache;
    private final byte[] secret;
    private final String deviceId;
    private String deviceName() {
        String m = Build.MODEL == null ? "地脉设备" : Build.MODEL;
        return m.replace("\"", "");
    }
    // 线程池分工：控制面 / 数据流 / 上传面各走各的，
    // 免得一个大文件的上传或下载把握手、列表这些短请求堵死。
    private static final int CTRL_THREADS = 4;
    private static final int STREAM_THREADS = 4;
    private static final int UPLOAD_THREADS = 2;

    private final ExecutorService controlPool = namedPool("leyline-ctrl", CTRL_THREADS);
    private final ExecutorService streamPool = namedPool("leyline-stream", STREAM_THREADS);
    private final ExecutorService uploadPool = namedPool("leyline-upload", UPLOAD_THREADS);
    private final Map<String, Long> challenges = new ConcurrentHashMap<>();
    private final Map<String, String> htmlCache = new HashMap<>();

    // ---------------- 会话注册表 / 审计 / 广播 ----------------

    /** 一个在线会话：sid 由 token 派生，连接句柄挂在 sockets 上，踢人时能直接关。 */
    public static class SessionInfo {
        public String id = "";
        public String dev = "";
        public String ip = "";
        public long created = 0;
        public long lastSeen = 0;
        public int ops = 0;
        public String lastOp = "";
        final Set<Socket> sockets = Collections.newSetFromMap(new ConcurrentHashMap<Socket, Boolean>());
    }

    /** 一条服务操作记录：谁（sid）在哪个请求（req）里做了什么。 */
    public static class AuditRow {
        public long t;
        public String sid = "";
        public String req = "";
        public String action = "";
        public String target = "";
        public String result = "";
    }

    private static class Ctx {
        String sid = "";
        String req = "";
    }

    private final Map<String, SessionInfo> sessions = new LinkedHashMap<>();
    private final Set<String> revoked = new HashSet<>();
    private final Set<Socket> allSockets = Collections.newSetFromMap(new ConcurrentHashMap<Socket, Boolean>());
    private final ArrayDeque<AuditRow> auditRing = new ArrayDeque<>();
    private final ThreadLocal<Ctx> CTX = new ThreadLocal<>();
    private static volatile Log appLog;
    private final MdnsBeacon mdns;
    private final UdpBeacon udp;
    private final String appVersion;

    private static ExecutorService namedPool(String name, int n) {
        ThreadFactory tf = new ThreadFactory() {
            private int seq = 0;

            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, name + "-" + (++seq));
                t.setDaemon(true);
                return t;
            }
        };
        // 有界队列 + 满了直接拒绝：宁可回 503，也不要把请求堆在内存里。
        return new ThreadPoolExecutor(n, n, 30L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(n * 8), tf, new ThreadPoolExecutor.AbortPolicy());
    }

    private volatile boolean running = false;
    private ServerSocket socket;
    private int port = 8080;
    private long startedAt = 0;
    private Log logger;

    public CloudServer(Context c, Log l) {
        ctx = c.getApplicationContext();
        logger = l;
        root = Environment.getExternalStorageDirectory();
        cache = new File(ctx.getCacheDir(), "leyline");
        if (!cache.exists()) cache.mkdirs();
        secret = loadSecret();
        deviceId = loadDevice();
        appVersion = readVersion();
        mdns = new MdnsBeacon(ctx, this::log);
        udp = new UdpBeacon(this::log);
        try {
            Set<String> rv = ctx.getSharedPreferences("leyline", Context.MODE_PRIVATE)
                    .getStringSet("revoked_sessions", null);
            if (rv != null) revoked.addAll(rv);
        } catch (Exception ignored) {
        }
    }

    /** App 侧（日志页）的后台日志入口，服务端线程里的事也写进同一份日志。 */
    public static void setAppLog(Log l) {
        appLog = l;
    }

    private String readVersion() {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return pi.versionName == null ? "?" : pi.versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    public String getDeviceId() {
        return deviceId;
    }

    public String getVersion() {
        return appVersion;
    }

    private String loadDevice() {
        SharedPreferences p = ctx.getSharedPreferences("leyline", Context.MODE_PRIVATE);
        String d = p.getString("device_id", "");
        if (!d.isEmpty()) return d;
        byte[] b = new byte[8];
        new SecureRandom().nextBytes(b);
        d = hex(b);
        p.edit().putString("device_id", d).apply();
        return d;
    }

    private byte[] loadSecret() {
        SharedPreferences p = ctx.getSharedPreferences("leyline", Context.MODE_PRIVATE);
        String s = p.getString("server_secret", "");
        if (!s.isEmpty()) {
            try {
                return Base64.decode(s, Base64.NO_WRAP);
            } catch (Exception ignored) {
            }
        }
        byte[] b = new byte[32];
        new SecureRandom().nextBytes(b);
        p.edit().putString("server_secret", Base64.encodeToString(b, Base64.NO_WRAP)).apply();
        return b;
    }

    private void log(String m) {
        if (logger != null) logger.onLog(m);
        Log sink = appLog;
        if (sink != null) {
            try {
                sink.onLog(m);
            } catch (Exception ignored) {
            }
        }
    }

    public boolean isRunning() {
        return running;
    }

    public int getPort() {
        return port;
    }

    public long getUptime() {
        return startedAt == 0 ? 0 : (System.currentTimeMillis() - startedAt) / 1000;
    }

    public File getRoot() {
        return root;
    }

    // ---------------- 生命周期 ----------------

    public synchronized int start(int want) throws IOException {
        if (running) return port;
        ServerSocket ss = null;
        for (int i = 0; i < 20; i++) {
            int p = want + i;
            try {
                ss = new ServerSocket(p);
                port = p;
                break;
            } catch (IOException ignored) {
            }
        }
        if (ss == null) throw new IOException("8080 起的端口都被占用了");
        socket = ss;
        running = true;
        startedAt = System.currentTimeMillis();
        Thread t = new Thread(() -> {
            while (running) {
                try {
                    Socket s = socket.accept();
                    // 先由控制面接住，读完请求头再分流到对应池。
                    try {
                        controlPool.execute(new Conn(s));
                    } catch (RejectedExecutionException e) {
                        try {
                            s.close();
                        } catch (Exception ignored) {
                        }
                    }
                } catch (IOException e) {
                    if (!running) break;
                } catch (Exception ignored) {
                }
            }
        }, "leyline-http");
        t.setDaemon(true);
        t.start();
        restartBeacons();
        log("服务端已启动：" + port + " · 根目录 " + root.getAbsolutePath()
                + " · 线程 ctrl" + CTRL_THREADS + " / stream" + STREAM_THREADS + " / upload" + UPLOAD_THREADS
                + " · device " + shortId(deviceId) + " · v" + appVersion);
        return port;
    }

    private void restartBeacons() {
        mdns.start(deviceId, appVersion, port);
        udp.start(deviceId, appVersion, port);
    }

    /** 网络换了：用同一个 device_id 重新广播，让客户端按身份而不是 IP 找回我们。 */
    public synchronized void onNetworkChanged() {
        if (!running) return;
        log("网络变化 · 以同一个 device_id 重新广播 · " + shortId(deviceId));
        restartBeacons();
    }

    public synchronized void stop() {
        running = false;
        try {
            mdns.stop();
            udp.stop();
        } catch (Exception ignored) {
        }
        try {
            if (socket != null) socket.close();
        } catch (Exception ignored) {
        }
        socket = null;
        startedAt = 0;
        log("服务端已停止");
    }

    // ---------------- 会话 / 审计 ----------------

    private static String shortId(String id) {
        if (id == null || id.isEmpty()) return "--";
        return id.length() <= 8 ? id : id.substring(0, 8);
    }

    private String sidOf(String tok) {
        return sha1("sid|" + tok).substring(0, 8);
    }

    private synchronized SessionInfo touchSession(String tok, Socket sock, String dev) {
        String id = sidOf(tok);
        SessionInfo si = sessions.get(id);
        if (si == null) {
            si = new SessionInfo();
            si.id = id;
            si.created = System.currentTimeMillis();
            si.dev = dev == null ? "" : dev;
            sessions.put(id, si);
            log("会话 " + id + " 上线 · " + (si.dev.isEmpty() ? "未知设备" : shortId(si.dev)));
        } else if (dev != null && !dev.isEmpty() && !dev.equals(si.dev)) {
            si.dev = dev;
        }
        si.lastSeen = System.currentTimeMillis();
        if (sock != null) {
            try {
                if (sock.getInetAddress() != null) si.ip = sock.getInetAddress().getHostAddress();
                si.sockets.add(sock);
            } catch (Exception ignored) {
            }
        }
        return si;
    }

    private void dropSocket(Socket s) {
        synchronized (this) {
            for (SessionInfo si : sessions.values()) si.sockets.remove(s);
        }
    }

    public synchronized List<SessionInfo> sessionList() {
        List<SessionInfo> list = new ArrayList<>(sessions.values());
        Collections.sort(list, new Comparator<SessionInfo>() {
            @Override
            public int compare(SessionInfo a, SessionInfo b) {
                return Long.compare(b.lastSeen, a.lastSeen);
            }
        });
        return list;
    }

    public synchronized boolean kickSession(String id) {
        if (id == null || id.isEmpty()) return false;
        SessionInfo si = sessions.remove(id);
        if (si == null) return false;
        revoked.add(id);
        persistRevoked();
        for (Socket s : si.sockets) {
            try {
                s.close();
            } catch (Exception ignored) {
            }
        }
        log("会话 " + id + " 已被踢下线 · 连接 " + si.sockets.size() + " 个已关闭");
        return true;
    }

    /** 网络没了：把所有会话踢掉，并把还挂着的连接全部关掉。 */
    public synchronized int kickAllSessions(String reason) {
        int n = sessions.size();
        for (SessionInfo si : sessions.values()) {
            revoked.add(si.id);
            for (Socket s : si.sockets) {
                try {
                    s.close();
                } catch (Exception ignored) {
                }
            }
        }
        sessions.clear();
        persistRevoked();
        int closed = 0;
        for (Socket s : new ArrayList<>(allSockets)) {
            try {
                s.close();
                closed++;
            } catch (Exception ignored) {
            }
        }
        log("已踢掉全部会话 " + n + " 个 · " + reason + " · 关闭连接 " + closed + " 个");
        return n;
    }

    private void persistRevoked() {
        try {
            while (revoked.size() > 300) {
                Iterator<String> it = revoked.iterator();
                if (it.hasNext()) it.remove();
                else break;
            }
            ctx.getSharedPreferences("leyline", Context.MODE_PRIVATE)
                    .edit().putStringSet("revoked_sessions", new HashSet<>(revoked)).apply();
        } catch (Exception ignored) {
        }
    }

    private Ctx ctx() {
        Ctx c = CTX.get();
        if (c == null) {
            c = new Ctx();
            CTX.set(c);
        }
        return c;
    }

    /** 操作上下文里的身份标签，如 "sid a1b2c3d4 · req 9f2a"。 */
    private String tag() {
        Ctx c = CTX.get();
        if (c == null) return "";
        StringBuilder sb = new StringBuilder();
        if (!c.sid.isEmpty()) sb.append("sid ").append(c.sid);
        if (!c.req.isEmpty()) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append("req ").append(c.req);
        }
        return sb.toString();
    }

    private void record(String action, String target, String result) {
        Ctx c = CTX.get();
        AuditRow a = new AuditRow();
        a.t = System.currentTimeMillis();
        a.sid = c == null ? "" : c.sid;
        a.req = c == null ? "" : c.req;
        a.action = action == null ? "" : action;
        a.target = target == null ? "" : target;
        a.result = result == null ? "" : result;
        synchronized (auditRing) {
            auditRing.addLast(a);
            while (auditRing.size() > 200) auditRing.removeFirst();
        }
        SessionInfo si = null;
        if (!a.sid.isEmpty()) {
            synchronized (this) {
                si = sessions.get(a.sid);
            }
        }
        if (si != null) {
            si.ops++;
            si.lastOp = a.action + (a.target.isEmpty() ? "" : " " + a.target);
        }
        String t = tag();
        log("操作 " + a.action + (a.target.isEmpty() ? "" : " " + a.target)
                + (a.result.isEmpty() ? "" : " · " + a.result) + (t.isEmpty() ? "" : " · " + t));
    }

    public synchronized List<AuditRow> auditList() {
        List<AuditRow> list = new ArrayList<>();
        synchronized (auditRing) {
            for (AuditRow a : auditRing) list.add(a);
        }
        return list;
    }

    // ---------------- 请求处理 ----------------

    private class Conn implements Runnable {
        private final Socket s;

        Conn(Socket s) {
            this.s = s;
        }

        @Override
        public void run() {
            boolean handedOff = false;
            try {
                allSockets.add(s);
                s.setSoTimeout(HEAD_TIMEOUT);
                InputStream in = new BufferedInputStream(s.getInputStream());
                String line = readLine(in);
                if (line == null) return;
                String[] first = line.split(" ");
                if (first.length < 3) return;
                String method = first[0].toUpperCase(Locale.US);
                String target = first[1];
                Map<String, String> heads = new HashMap<>();
                String h;
                int guard = 0;
                while ((h = readLine(in)) != null && !h.isEmpty() && guard++ < 100) {
                    int i = h.indexOf(':');
                    if (i > 0) heads.put(h.substring(0, i).trim().toLowerCase(Locale.US), h.substring(i + 1).trim());
                }
                String path = target;
                String query = "";
                int qi = target.indexOf('?');
                if (qi >= 0) {
                    path = target.substring(0, qi);
                    query = target.substring(qi + 1);
                }
                Map<String, String> q = parseQuery(query);
                OutputStream out = new BufferedOutputStream(s.getOutputStream());

                // 按路由把活儿丢给对应的池：长任务不占控制面。
                ExecutorService tp = poolFor(method, path);
                if (tp != controlPool) {
                    // 换线程读 body，socket 超时也要跟着换。
                    s.setSoTimeout(isUpload(method, path) ? UPLOAD_TIMEOUT : HEAD_TIMEOUT);
                    final String fMethod = method;
                    final String fPath = path;
                    final Map<String, String> fQ = q;
                    final Map<String, String> fHeads = heads;
                    final InputStream fIn = in;
                    final OutputStream fOut = out;
                    try {
                        tp.execute(() -> serveConn(fMethod, fPath, fQ, fHeads, fIn, fOut));
                        handedOff = true;
                    } catch (RejectedExecutionException e) {
                        json(out, 503, "{\"error\":\"服务繁忙，请稍后再试\"}");
                        out.flush();
                    }
                    return;
                }
                serveConn(method, path, q, heads, in, out);
            } catch (Exception ignored) {
            } finally {
                if (!handedOff) {
                    allSockets.remove(s);
                    try {
                        s.close();
                    } catch (Exception ignored) {
                    }
                }
            }
        }

        private void serveConn(String method, String path, Map<String, String> q,
                               Map<String, String> heads, InputStream in, OutputStream out) {
            try {
                handle(method, path, q, heads, in, out, s);
                out.flush();
            } catch (Exception ignored) {
            } finally {
                allSockets.remove(s);
                dropSocket(s);
                CTX.remove();
                try {
                    s.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static boolean isUpload(String method, String path) {
        return path.equals("/api/upload") && method.equals("PUT");
    }

    /** 决定这次请求该由哪个线程池处理。 */
    private ExecutorService poolFor(String method, String path) {
        if (isUpload(method, path)) return uploadPool;
        if (path.startsWith("/dl/") || path.startsWith("/dlz/") || path.equals("/raw")
                || path.equals("/thumb") || path.equals("/api/dlzip")) {
            return streamPool;
        }
        return controlPool;
    }

    private void handle(String method, String path, Map<String, String> q,
                        Map<String, String> h, InputStream in, OutputStream out, Socket sock) throws IOException {

        Ctx c0 = new Ctx();
        c0.req = randomHex(2);
        String qs = q.get("s");
        if (qs != null && qs.matches("[0-9a-f]{4,16}")) c0.sid = qs; // 下载直链带来的会话线索
        CTX.set(c0);

        boolean cachedPage = path.equals("/") || path.equals("/index.html");

        // 探针与认证
        if (path.equals("/api/ping")) {
            if (!PROBE_VALUE.equals(h.get(PROBE_HEADER))) {
                json(out, 404, "{\"error\":\"not found\"}");
                return;
            }
            json(out, 200, "{\"app\":\"voidcloud\",\"name\":\"" + deviceName()
                    + "\",\"api\":2,\"engine\":\"java\",\"version\":\"" + appVersion
                    + "\",\"device\":\"" + deviceId + "\"}");
            return;
        }
        if (path.equals("/api/handshake")) {
            if (!PROBE_VALUE.equals(h.get(PROBE_HEADER))) {
                json(out, 404, "{\"error\":\"not found\"}");
                return;
            }
            String nonce = randomHex(8);
            challenges.put(nonce, System.currentTimeMillis() + 180000);
            json(out, 200, "{\"ok\":true,\"challenge\":\"" + nonce + "\"}");
            return;
        }
        if (path.equals("/api/auth")) {
            String body = new String(readBody(in, h), StandardCharsets.UTF_8);
            String nonce = field(body, "challenge");
            String pw = field(body, "pass");
            Long exp = nonce == null ? null : challenges.remove(nonce);
            if (exp == null || exp < System.currentTimeMillis()) {
                json(out, 400, "{\"error\":\"挑战已过期，请重新握手\"}");
                return;
            }
            if (!PASS.equals(pw) && !"nahida".equalsIgnoreCase(pw)) {
                json(out, 403, "{\"error\":\"口令不对\"}");
                return;
            }
            String tok = sessionToken();
            String cdev = field(body, "device");
            SessionInfo nsi = touchSession(tok, sock, cdev);
            ctx().sid = nsi.id;
            String head = "Set-Cookie: vc=" + tok + "; Path=/; Max-Age=" + (SESSION_TTL / 1000)
                    + "; HttpOnly; SameSite=Lax\r\n";
            json(out, 200, "{\"ok\":true,\"session\":\"" + tok + "\"}", head);
            record("登录", "口令认证", "通过");
            return;
        }

        boolean needAuth = !(path.startsWith("/dl/") || path.startsWith("/dlz/"));
        String sess = sessionOf(h);
        if (needAuth && sess == null) {
            deny(out);
            return;
        }
        if (sess != null) {
            SessionInfo si = touchSession(sess, sock, null);
            ctx().sid = si.id;
        }

        if (cachedPage) {
            byte[] page = pageHtml();
            if (page == null) {
                json(out, 500, "{\"error\":\"页面缺失\"}");
                return;
            }
            head(out, 200, "text/html; charset=utf-8", page.length, false, null);
            if (!method.equals("HEAD")) out.write(page);
            return;
        }

        if (path.equals("/api/info")) {
            boolean readable = root.listFiles() != null;
            json(out, 200, "{\"root\":\"" + esc(root.getAbsolutePath()) + "\",\"port\":" + port
                    + ",\"uptime\":" + getUptime() + ",\"engine\":\"java\",\"files\":" + readable
                    + ",\"device\":\"" + deviceId + "\",\"version\":\"" + appVersion + "\"}");
            return;
        }

        if (path.equals("/api/sessions")) {
            List<SessionInfo> sl = sessionList();
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < sl.size(); i++) {
                SessionInfo si = sl.get(i);
                if (i > 0) sb.append(',');
                sb.append("{\"id\":\"").append(esc(si.id))
                        .append("\",\"dev\":\"").append(esc(si.dev))
                        .append("\",\"ip\":\"").append(esc(si.ip))
                        .append("\",\"created\":").append(si.created / 1000)
                        .append(",\"last\":").append(si.lastSeen / 1000)
                        .append(",\"ops\":").append(si.ops)
                        .append(",\"lastOp\":\"").append(esc(si.lastOp)).append("\"}");
            }
            sb.append(']');
            json(out, 200, sb.toString());
            return;
        }

        if (path.equals("/api/kick") && method.equals("POST")) {
            String body = new String(readBody(in, h), StandardCharsets.UTF_8);
            String id = field(body, "id");
            boolean ok = kickSession(id);
            json(out, ok ? 200 : 404, ok ? "{\"ok\":true}" : "{\"error\":\"会话不在线\"}");
            record("踢下线", "会话 " + (id == null ? "?" : id), ok ? "已作废" : "不在线");
            return;
        }

        if (path.equals("/api/audit")) {
            List<AuditRow> al = auditList();
            int from = Math.max(0, al.size() - 60);
            StringBuilder sb = new StringBuilder("[");
            for (int i = from; i < al.size(); i++) {
                AuditRow a = al.get(i);
                if (i > from) sb.append(',');
                sb.append("{\"t\":").append(a.t / 1000)
                        .append(",\"sid\":\"").append(esc(a.sid))
                        .append("\",\"req\":\"").append(esc(a.req))
                        .append("\",\"action\":\"").append(esc(a.action))
                        .append("\",\"target\":\"").append(esc(a.target))
                        .append("\",\"result\":\"").append(esc(a.result)).append("\"}");
            }
            sb.append(']');
            json(out, 200, sb.toString());
            return;
        }

        if (path.equals("/api/list")) {
            File d = abs(q.get("path"));
            if (d == null || !d.isDirectory()) {
                json(out, 404, "{\"error\":\"不是文件夹\"}");
                return;
            }
            String list = listJson(d);
            if (list == null) {
                json(out, 500, "{\"error\":\"没有文件访问权限，请在系统设置里授予「所有文件访问权限」\"}");
                return;
            }
            json(out, 200, list);
            return;
        }

        if (path.equals("/api/search")) {
            File d = abs(q.get("path"));
            String kw = q.get("q");
            if (d == null || kw == null || kw.trim().isEmpty()) {
                json(out, 200, "[]");
                return;
            }
            json(out, 200, searchJson(d, kw.trim().toLowerCase(Locale.US)));
            return;
        }

        if (path.equals("/api/sig")) {
            File d = abs(q.get("path"));
            if (d == null) {
                json(out, 200, "{\"n\":0,\"s\":0,\"m\":0}");
                return;
            }
            int n = 0;
            long total = 0;
            long mx = 0;
            File[] fs = d.listFiles();
            if (fs != null) {
                for (File f : fs) {
                    n++;
                    total += f.length();
                    mx = Math.max(mx, f.lastModified() / 1000);
                }
            }
            json(out, 200, "{\"n\":" + n + ",\"s\":" + total + ",\"m\":" + mx + "}");
            return;
        }

        if (path.equals("/api/resolve")) {
            String rel = q.get("path");
            if (rel == null) rel = "";
            String valid = "";
            String missing = "";
            for (String seg : rel.replace('\\', '/').split("/")) {
                if (seg.isEmpty() || seg.equals(".") || seg.equals("..")) continue;
                File cand = new File(root, valid.isEmpty() ? seg : valid + "/" + seg);
                if (cand.isDirectory()) valid = valid.isEmpty() ? seg : valid + "/" + seg;
                else {
                    missing = seg;
                    break;
                }
            }
            json(out, 200, "{\"ok\":" + missing.isEmpty() + ",\"valid\":\"" + esc(valid)
                    + "\",\"missing\":\"" + esc(missing) + "\"}");
            return;
        }

        if (path.equals("/api/stat")) {
            File f = abs(q.get("path"));
            if (f == null || !f.exists()) {
                json(out, 404, "{\"error\":\"不存在\"}");
                return;
            }
            StringBuilder sb = new StringBuilder();
            sb.append("{\"name\":\"").append(esc(f.getName().isEmpty() ? "/sdcard" : f.getName()))
                    .append("\",\"path\":\"").append(esc(rel(f)))
                    .append("\",\"is_dir\":").append(f.isDirectory())
                    .append(",\"size\":").append(f.length())
                    .append(",\"mtime\":").append(f.lastModified() / 1000)
                    .append(",\"mode\":\"0o").append(Integer.toOctalString(0))
                    .append("\"");
            if (f.isDirectory()) {
                String[] ls = f.list();
                sb.append(",\"count\":").append(ls == null ? -1 : ls.length);
            }
            sb.append("}");
            json(out, 200, sb.toString());
            return;
        }

        if (path.equals("/api/dl")) {
            String rel = q.get("path");
            File f = abs(rel);
            if (f == null || !f.isFile()) {
                json(out, 404, "{\"error\":\"文件不存在\"}");
                return;
            }
            boolean inline = "1".equals(q.get("inline"));
            long exp = System.currentTimeMillis() + DL_TTL;
            String tok = exp + "." + sign("dl|" + rel + "|" + (inline ? 1 : 0) + "|" + exp);
            String url = "/dl/" + tok + "/" + enc(f.getName()) + "?p=" + enc(rel) + (inline ? "&i=1" : "");
            Ctx dc = ctx();
            if (!dc.sid.isEmpty()) url += "&s=" + dc.sid;
            json(out, 200, "{\"ok\":true,\"url\":\"" + esc(url) + "\",\"name\":\"" + esc(f.getName())
                    + "\",\"size\":" + f.length() + ",\"exp\":" + (exp / 1000) + "}");
            record("下载票据", rel, f.getName());
            return;
        }

        if (path.startsWith("/dl/")) {
            // 注意：Java 的 split(sep, limit) 的 limit 是「最多几个元素」，
            // 所以要用 4 才能把 /dl/<票据>/<文件名> 切成 ["", "dl", 票据, 文件名]。
            // 用 3 会把文件名并进票据里，签名一验就对不上，下载全部 403。
            String[] seg = path.split("/", 4);
            String tok = seg.length >= 3 ? seg[2] : "";
            String rel = q.get("p");
            boolean inline = "1".equals(q.get("i"));
            if (rel == null || !dlVerify(tok, rel, inline)) {
                deny2(out, "下载链接已过期，请回到文件站重新点一次");
                return;
            }
            File f = abs(rel);
            if (f == null || !f.isFile()) {
                json(out, 404, "{\"error\":\"文件不存在\"}");
                return;
            }
            record("下载", rel, fmtSize(f.length()));
            sendFile(out, f, inline, h.get("range"), method.equals("HEAD"));
            return;
        }

        if (path.startsWith("/dlz/")) {
            String[] seg = path.split("/", 4);
            String toksig = seg.length >= 3 ? seg[2] : "";
            int dot = toksig.indexOf('.');
            long exp = 0;
            String sig = "";
            if (dot > 0) {
                try {
                    exp = Long.parseLong(toksig.substring(0, dot));
                } catch (Exception ignored) {
                }
                sig = toksig.substring(dot + 1);
            }
            String name = q.get("t");
            if (name == null || exp < System.currentTimeMillis()
                    || !sig.equals(sign("zip|" + name + "|" + exp))) {
                deny2(out, "打包链接已过期，请重新打包");
                return;
            }
            File z = new File(cache, "zip_" + name + ".zip");
            if (!z.isFile()) {
                json(out, 404, "{\"error\":\"压缩包不在了\"}");
                return;
            }
            sendFile(out, z, false, h.get("range"), method.equals("HEAD"));
            return;
        }

        if (path.equals("/thumb")) {
            String rel = q.get("path");
            int w = 200;
            try {
                w = Integer.parseInt(q.getOrDefault("w", "200"));
            } catch (Exception ignored) {
            }
            w = Math.max(64, Math.min(w, 640));
            File f = abs(rel);
            if (f == null || !f.isFile()) {
                json(out, 404, "{\"error\":\"no thumb\"}");
                return;
            }
            File tp = f.getName().toLowerCase(Locale.US).endsWith(".apk")
                    ? apkIcon(f, w) : imageThumb(f, w);
            if (tp == null) {
                json(out, 404, "{\"error\":\"no thumb\"}");
                return;
            }
            byte[] data = readAll(tp);
            head(out, 200, tp.getName().endsWith(".png") ? "image/png" : "image/jpeg",
                    data.length, true, null);
            if (!method.equals("HEAD")) out.write(data);
            return;
        }

        if (path.equals("/raw")) {
            File f = abs(q.get("path"));
            if (f == null || !f.isFile()) {
                json(out, 404, "{\"error\":\"文件不存在\"}");
                return;
            }
            sendFile(out, f, !q.containsKey("dl"), h.get("range"), method.equals("HEAD"));
            return;
        }

        if (path.equals("/api/upload") && method.equals("PUT")) {
            String rel = q.get("path");
            String name = safeName(q.get("name"));
            File d = abs(rel);
            if (d == null || !d.isDirectory() || name.isEmpty()) {
                json(out, 400, "{\"error\":\"目标目录不存在\"}");
                return;
            }
            long len = parseLong(h.get("content-length"), 0);
            File tmp = new File(d, name + ".part");
            File target = new File(d, name);
            try (FileOutputStream fo = new FileOutputStream(tmp)) {
                copyN(in, fo, len);
                fo.flush();
            }
            if (target.exists()) {
                String base = name;
                String ext = "";
                int dot = name.lastIndexOf('.');
                if (dot > 0) {
                    base = name.substring(0, dot);
                    ext = name.substring(dot);
                }
                int k = 1;
                while (target.exists()) {
                    target = new File(d, base + " (" + k + ")" + ext);
                    k++;
                }
            }
            if (!tmp.renameTo(target)) {
                json(out, 500, "{\"error\":\"写入失败\"}");
                return;
            }
            json(out, 200, "{\"ok\":true,\"name\":\"" + esc(target.getName())
                    + "\",\"size\":" + target.length() + "}");
            record("上传", (rel == null ? "" : rel) + "/" + target.getName(), fmtSize(target.length()));
            return;
        }

        if (path.equals("/api/mkdir") && method.equals("POST")) {
            File d = abs(q.get("path"));
            String name = safeName(q.get("name"));
            if (d == null || !d.isDirectory() || name.isEmpty()) {
                json(out, 400, "{\"error\":\"目标目录不存在\"}");
                return;
            }
            File nd = new File(d, name);
            boolean mdok = nd.mkdirs() || nd.isDirectory();
            record("新建文件夹", (q.get("path") == null ? "" : q.get("path")) + "/" + name,
                    mdok ? "完成" : "失败");
            json(out, mdok ? 200 : 500,
                    nd.isDirectory() ? "{\"ok\":true}" : "{\"error\":\"建不了\"}");
            return;
        }

        if (path.equals("/api/dlzip") && method.equals("POST")) {
            String body = new String(readBody(in, h), StandardCharsets.UTF_8);
            List<String> paths = stringArray(body);
            if (paths.isEmpty()) {
                json(out, 400, "{\"error\":\"没选东西\"}");
                return;
            }
            if (paths.size() > 200) paths = paths.subList(0, 200);
            String name = randomHex(6);
            File zf = new File(cache, "zip_" + name + ".zip");
            try {
                zip(paths, zf);
            } catch (Exception e) {
                json(out, 500, "{\"error\":\"打包失败：" + esc(e.getMessage()) + "\"}");
                return;
            }
            long exp = System.currentTimeMillis() + 3600000;
            String sig = sign("zip|" + name + "|" + exp);
            String dl = "地脉选中_" + name + ".zip";
            String url = "/dlz/" + exp + "." + sig + "/" + enc(dl) + "?t=" + name;
            json(out, 200, "{\"ok\":true,\"url\":\"" + esc(url) + "\",\"count\":" + paths.size()
                    + ",\"size\":" + zf.length() + "}");
            record("打包下载", paths.size() + " 项", fmtSize(zf.length()));
            return;
        }

        if (method.equals("POST") && (path.equals("/api/newfile") || path.equals("/api/rename")
                || path.equals("/api/delete") || path.equals("/api/copy") || path.equals("/api/move")
                || path.equals("/api/write"))) {
            actions(path, q, h, in, out);
            return;
        }

        json(out, 404, "{\"error\":\"not found\"}");
    }

    private void actions(String path, Map<String, String> q, Map<String, String> h,
                         InputStream in, OutputStream out) throws IOException {
        String action = path.substring(path.lastIndexOf('/') + 1);
        String rel = q.getOrDefault("path", "");
        String name = safeName(q.get("name"));
        File p = abs(rel);
        if (action.equals("write")) {
            if (p == null || !p.isFile()) {
                json(out, 404, "{\"error\":\"文件不存在\"}");
                return;
            }
            byte[] body = readBody(in, h);
            try (FileOutputStream fo = new FileOutputStream(p)) {
                fo.write(body);
            }
            record("写入", rel, body.length + "B");
            json(out, 200, "{\"ok\":true,\"size\":" + body.length + "}");
            return;
        }
        if (action.equals("newfile")) {
            File d = p;
            if (d == null || !d.isDirectory() || name.isEmpty()) {
                json(out, 400, "{\"error\":\"缺少名字\"}");
                return;
            }
            File f = new File(d, name);
            if (f.exists()) {
                json(out, 409, "{\"error\":\"同名已存在\"}");
                return;
            }
            boolean ok = f.createNewFile();
            record("新建文件", rel + "/" + name, ok ? "完成" : "失败");
            json(out, ok ? 200 : 500, ok ? "{\"ok\":true,\"name\":\"" + esc(name) + "\"}"
                    : "{\"error\":\"建不了\"}");
            return;
        }
        if (p == null || !p.exists()) {
            json(out, 404, "{\"error\":\"源不存在\"}");
            return;
        }
        if (action.equals("rename")) {
            if (name.isEmpty()) {
                json(out, 400, "{\"error\":\"缺少名字\"}");
                return;
            }
            File np = new File(p.getParentFile(), name);
            boolean ok = p.renameTo(np);
            record("重命名", rel + " → " + name, ok ? "完成" : "失败");
            json(out, ok ? 200 : 500, ok ? "{\"ok\":true,\"name\":\"" + esc(name) + "\"}"
                    : "{\"error\":\"改不了\"}");
            return;
        }
        if (action.equals("delete")) {
            if (p.getAbsolutePath().equals(root.getAbsolutePath())) {
                json(out, 400, "{\"error\":\"不能删根目录\"}");
                return;
            }
            boolean ok = deleteRec(p);
            record("删除", rel, ok ? "完成" : "失败");
            json(out, ok ? 200 : 500, ok ? "{\"ok\":true}" : "{\"error\":\"删不掉\"}");
            return;
        }
        if (action.equals("copy") || action.equals("move")) {
            File src = abs(q.get("src"));
            File dst = abs(q.get("dst"));
            if (src == null || dst == null || !src.exists() || !dst.isDirectory()) {
                json(out, 400, "{\"error\":\"目标不是文件夹\"}");
                return;
            }
            File target = new File(dst, src.getName());
            if (target.getAbsolutePath().equals(src.getAbsolutePath())) {
                json(out, 200, "{\"ok\":true,\"name\":\"" + esc(src.getName()) + "\"}");
                return;
            }
            int k = 1;
            String base = src.getName();
            String ext = "";
            int dot = base.lastIndexOf('.');
            if (dot > 0) {
                ext = base.substring(dot);
                base = base.substring(0, dot);
            }
            while (target.exists()) {
                target = new File(dst, base + " (" + k + ")" + ext);
                k++;
            }
            boolean ok;
            if (action.equals("copy")) ok = copyRec(src, target);
            else ok = src.renameTo(target);
            record(action.equals("copy") ? "复制" : "移动", src.getName() + " → " + dst.getName(),
                    ok ? "完成" : "失败");
            json(out, ok ? 200 : 500, ok ? "{\"ok\":true,\"name\":\"" + esc(target.getName()) + "\"}"
                    : "{\"error\":\"操作失败\"}");
            return;
        }
        json(out, 404, "{\"error\":\"not found\"}");
    }

    // ---------------- 文件工具 ----------------

    private File abs(String rel) {
        if (rel == null) rel = "";
        rel = rel.replace('\\', '/');
        while (rel.startsWith("/")) rel = rel.substring(1);
        try {
            File f = new File(root, rel);
            String cp = f.getCanonicalPath();
            String rp = root.getCanonicalPath();
            if (!cp.equals(rp) && !cp.startsWith(rp + File.separator)) return null;
            return f;
        } catch (Exception e) {
            return null;
        }
    }

    private String rel(File f) {
        try {
            String cp = f.getCanonicalPath();
            String rp = root.getCanonicalPath();
            if (cp.equals(rp)) return "";
            if (cp.startsWith(rp + File.separator)) return cp.substring(rp.length() + 1);
            return f.getName();
        } catch (Exception e) {
            return f.getName();
        }
    }

    private String safeName(String n) {
        if (n == null) return "";
        n = n.replace('\\', '/');
        int i = n.lastIndexOf('/');
        if (i >= 0) n = n.substring(i + 1);
        return n.trim();
    }

    private boolean deleteRec(File f) {
        if (f.isDirectory() && !isLink(f)) {
            File[] fs = f.listFiles();
            if (fs != null) for (File c : fs) if (!deleteRec(c)) return false;
        }
        return f.delete();
    }

    private boolean isLink(File f) {
        try {
            return !f.getCanonicalPath().equals(f.getAbsolutePath());
        } catch (Exception e) {
            return false;
        }
    }

    private boolean copyRec(File s, File d) {
        try {
            if (s.isDirectory()) {
                if (!d.mkdirs() && !d.isDirectory()) return false;
                File[] fs = s.listFiles();
                if (fs != null) for (File c : fs) if (!copyRec(c, new File(d, c.getName()))) return false;
                return true;
            }
            try (FileInputStream fi = new FileInputStream(s); FileOutputStream fo = new FileOutputStream(d)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = fi.read(buf)) > 0) fo.write(buf, 0, n);
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private String listJson(File d) {
        File[] fs = d.listFiles();
        if (fs == null) return null;
        List<File> items = new ArrayList<>();
        for (File f : fs) {
            if (f.getName().equals(".leyline_tmp")) continue;
            items.add(f);
        }
        Collections.sort(items, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
                return a.getName().toLowerCase(Locale.US).compareTo(b.getName().toLowerCase(Locale.US));
            }
        });
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < items.size(); i++) {
            File f = items.get(i);
            if (i > 0) sb.append(',');
            sb.append("{\"n\":\"").append(esc(f.getName()))
                    .append("\",\"d\":").append(f.isDirectory())
                    .append(",\"s\":").append(f.length())
                    .append(",\"m\":").append(f.lastModified() / 1000).append('}');
        }
        sb.append(']');
        return sb.toString();
    }

    private String searchJson(File base, String kw) {
        List<String> out = new ArrayList<>();
        walk(base, kw, out, 0, new int[]{0});
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < out.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(out.get(i));
        }
        sb.append(']');
        return sb.toString();
    }

    private void walk(File dir, String kw, List<String> out, int depth, int[] scanned) {
        if (depth > 6 || out.size() >= 300 || scanned[0] > 60000) return;
        File[] fs = dir.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (f.getName().startsWith(".")) continue;
            scanned[0]++;
            if (f.isDirectory()) {
                walk(f, kw, out, depth + 1, scanned);
            } else if (f.getName().toLowerCase(Locale.US).contains(kw)) {
                out.add("{\"n\":\"" + esc(f.getName()) + "\",\"p\":\"" + esc(rel(f))
                        + "\",\"s\":" + f.length() + ",\"m\":" + (f.lastModified() / 1000) + "}");
                if (out.size() >= 300) return;
            }
            if (scanned[0] > 60000) return;
        }
    }

    private void zip(List<String> paths, File out) throws IOException {
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(out))) {
            zos.setLevel(6);
            for (String rel : paths) {
                File f = abs(rel);
                if (f == null || !f.exists()) continue;
                addZip(zos, f, f.getName(), 0);
            }
        }
    }

    private void addZip(ZipOutputStream zos, File f, String entry, int depth) throws IOException {
        if (depth > 8) return;
        if (f.isDirectory()) {
            File[] fs = f.listFiles();
            if (fs == null) return;
            for (File c : fs) {
                if (c.getName().equals(".leyline_tmp")) continue;
                addZip(zos, c, entry + "/" + c.getName(), depth + 1);
            }
            return;
        }
        zos.putNextEntry(new ZipEntry(entry));
        try (FileInputStream fi = new FileInputStream(f)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = fi.read(buf)) > 0) zos.write(buf, 0, n);
        }
        zos.closeEntry();
    }

    private File imageThumb(File f, int w) {
        try {
            String key = sha1(f.getAbsolutePath() + "|" + f.lastModified() + "|" + f.length() + "|" + w);
            File out = new File(cache, "t_" + key + ".jpg");
            if (out.isFile()) return out;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            if (o.outWidth <= 0) return null;
            int sample = 1;
            while (o.outWidth / (sample * 2) >= w) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            Bitmap bmp = BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
            if (bmp == null) return null;
            int nw = w;
            int nh = Math.max(1, (int) (bmp.getHeight() * (w / (float) bmp.getWidth())));
            Bitmap scaled = Bitmap.createScaledBitmap(bmp, nw, nh, true);
            try (FileOutputStream fo = new FileOutputStream(out)) {
                scaled.compress(Bitmap.CompressFormat.JPEG, 82, fo);
            }
            if (scaled != bmp) bmp.recycle();
            scaled.recycle();
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    private File apkIcon(File apk, int w) {
        try {
            String key = sha1(apk.getAbsolutePath() + "|" + apk.lastModified() + "|" + w);
            File out = new File(cache, "a_" + key + ".png");
            if (out.isFile()) return out;
            ZipFile zf = new ZipFile(apk);
            ZipEntry best = null;
            long bestSize = 0;
            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                String n = e.getName().toLowerCase(Locale.US);
                if (n.endsWith(".png") && (n.contains("ic_launcher") || n.contains("icon"))) {
                    if (e.getSize() > bestSize) {
                        bestSize = e.getSize();
                        best = e;
                    }
                }
            }
            if (best == null) {
                zf.close();
                return null;
            }
            Bitmap bmp;
            try (InputStream is = zf.getInputStream(best)) {
                bmp = BitmapFactory.decodeStream(is);
            }
            zf.close();
            if (bmp == null) return null;
            Bitmap scaled = Bitmap.createScaledBitmap(bmp, w, w, true);
            try (FileOutputStream fo = new FileOutputStream(out)) {
                scaled.compress(Bitmap.CompressFormat.PNG, 100, fo);
            }
            if (scaled != bmp) bmp.recycle();
            scaled.recycle();
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    // ---------------- 传输 ----------------

    private void sendFile(OutputStream out, File f, boolean inline, String range, boolean headOnly) throws IOException {
        long size = f.length();
        long start = 0, end = size - 1;
        int code = 200;
        if (range != null && range.startsWith("bytes=")) {
            String r = range.substring(6).trim();
            int dash = r.indexOf('-');
            if (dash >= 0 && r.indexOf(',') < 0 && size > 0) {
                String a = r.substring(0, dash).trim();
                String b = r.substring(dash + 1).trim();
                try {
                    long from;
                    long to;
                    if (a.isEmpty()) {
                        long tail = Long.parseLong(b);
                        from = Math.max(0, size - tail);
                        to = size - 1;
                    } else {
                        from = Long.parseLong(a);
                        to = b.isEmpty() ? size - 1 : Math.min(Long.parseLong(b), size - 1);
                    }
                    if (from < 0 || from >= size || from > to) {
                        head(out, 416, "text/plain", 0, false, "Content-Range: bytes */" + size + "\r\n");
                        return;
                    }
                    start = from;
                    end = to;
                    code = 206;
                } catch (Exception ignored) {
                }
            }
        }
        long len = end - start + 1;
        String type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext(f.getName()));
        if (type == null) type = "application/octet-stream";
        if (type.startsWith("text/") || type.contains("json") || type.contains("javascript"))
            type += "; charset=utf-8";
        StringBuilder extra = new StringBuilder();
        extra.append("Accept-Ranges: bytes\r\n");
        extra.append("Content-Disposition: ").append(inline ? "inline" : "attachment")
                .append("; filename*=UTF-8''").append(enc(f.getName())).append("\r\n");
        if (code == 206) extra.append("Content-Range: bytes ").append(start).append('-').append(end)
                .append('/').append(size).append("\r\n");
        head(out, code, type, len, false, extra.toString());
        if (headOnly) return;
        try (FileInputStream fi = new FileInputStream(f)) {
            long skipped = 0;
            while (skipped < start) {
                long k = fi.skip(start - skipped);
                if (k <= 0) break;
                skipped += k;
            }
            byte[] buf = new byte[131072];
            long left = len;
            while (left > 0) {
                int n = fi.read(buf, 0, (int) Math.min(buf.length, left));
                if (n <= 0) break;
                out.write(buf, 0, n);
                left -= n;
            }
        }
    }

    private void head(OutputStream o, int code, String type, long len, boolean cache, String extra) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("HTTP/1.1 ").append(code).append(' ').append(code == 200 ? "OK"
                : code == 206 ? "Partial Content" : code == 404 ? "Not Found"
                : code == 403 ? "Forbidden" : code == 400 ? "Bad Request"
                : code == 416 ? "Range Not Satisfiable" : code == 500 ? "Internal Server Error"
                : "Error").append("\r\n");
        sb.append("Content-Type: ").append(type).append("\r\n");
        sb.append("Content-Length: ").append(len).append("\r\n");
        sb.append("Cache-Control: ").append(cache ? "max-age=604800" : "no-store").append("\r\n");
        sb.append("Connection: close\r\n");
        if (extra != null) sb.append(extra);
        sb.append("\r\n");
        o.write(sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    private void json(OutputStream o, int code, String s) throws IOException {
        json(o, code, s, null);
    }

    private void json(OutputStream o, int code, String s, String extra) throws IOException {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        head(o, code, "application/json; charset=utf-8", b.length, false, extra);
        o.write(b);
    }

    private void deny(OutputStream o) throws IOException {
        deny2(o, "需要地脉直连客户端");
    }

    private void deny2(OutputStream o, String msg) throws IOException {
        String html = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><title>未授权</title></head>"
                + "<body style=\"background:#0e1811;color:#dfeadf;font-family:sans-serif;padding:40px 24px;line-height:1.8\">"
                + "<h3 style=\"color:#7fd18a\">地脉直连</h3><p>" + esc(msg) + "</p></body></html>";
        byte[] b = html.getBytes(StandardCharsets.UTF_8);
        head(o, 403, "text/html; charset=utf-8", b.length, false, null);
        o.write(b);
    }

    private byte[] pageHtml() {
        String cached = htmlCache.get("page");
        if (cached != null) return cached.getBytes(StandardCharsets.UTF_8);
        try (InputStream in = ctx.getAssets().open("cloud_page.html")) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            String s = bo.toString("UTF-8");
            htmlCache.put("page", s);
            return s.getBytes(StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    // ---------------- 认证 ----------------

    private String sessionOf(Map<String, String> h) {
        String ck = h.get("cookie");
        if (ck != null) {
            for (String part : ck.split(";")) {
                String t = part.trim();
                if (t.startsWith("vc=")) {
                    String tk = t.substring(3);
                    if (sessionOk(tk)) return tk;
                    if (revoked.contains(sidOf(tk))) log("拒绝：会话 " + sidOf(tk) + " 已被踢下线");
                }
            }
        }
        String x = h.get("x-voidcloud-session");
        if (x != null) {
            if (sessionOk(x)) return x;
            if (revoked.contains(sidOf(x))) log("拒绝：会话 " + sidOf(x) + " 已被踢下线");
        }
        return null;
    }

    private String sessionToken() {
        long exp = System.currentTimeMillis() + SESSION_TTL;
        String nonce = randomHex(4);
        return exp + "." + nonce + "." + sign("sess|" + exp + "|" + nonce);
    }

    private boolean sessionOk(String tok) {
        if (tok == null) return false;
        if (revoked.contains(sidOf(tok))) return false;
        int dot = tok.indexOf('.');
        if (dot <= 0) return false;
        try {
            long exp = Long.parseLong(tok.substring(0, dot));
            if (exp < System.currentTimeMillis()) return false;
            String rest = tok.substring(dot + 1);
            int dot2 = rest.indexOf('.');
            if (dot2 > 0) {
                // 新格式：exp.nonce.sign —— 每个会话一个独立 id
                String nonce = rest.substring(0, dot2);
                return eq(sign("sess|" + exp + "|" + nonce), rest.substring(dot2 + 1));
            }
            // 旧格式：exp.sign（升级前发出去的 cookie 继续认）
            return eq(sign("sess|" + exp), rest);
        } catch (Exception e) {
            return false;
        }
    }

    private boolean dlVerify(String tok, String rel, boolean inline) {
        int dot = tok.indexOf('.');
        if (dot <= 0) return false;
        try {
            long exp = Long.parseLong(tok.substring(0, dot));
            if (exp < System.currentTimeMillis()) return false;
            String want = sign("dl|" + rel + "|" + (inline ? 1 : 0) + "|" + exp);
            return eq(want, tok.substring(dot + 1));
        } catch (Exception e) {
            return false;
        }
    }

    private String sign(String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return hex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return "";
        }
    }

    private static boolean eq(String a, String b) {
        if (a == null || b == null || a.length() != b.length()) return false;
        int r = 0;
        for (int i = 0; i < a.length(); i++) r |= a.charAt(i) ^ b.charAt(i);
        return r == 0;
    }

    // ---------------- 杂项 ----------------

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\n') break;
            if (c != '\r') bo.write(c);
            if (bo.size() > 8192) break;
        }
        if (c < 0 && bo.size() == 0) return null;
        return bo.toString("UTF-8");
    }

    private static Map<String, String> parseQuery(String q) {
        Map<String, String> m = new HashMap<>();
        if (q == null || q.isEmpty()) return m;
        for (String kv : q.split("&")) {
            int i = kv.indexOf('=');
            if (i < 0) m.put(dec(kv), "");
            else m.put(dec(kv.substring(0, i)), dec(kv.substring(i + 1)));
        }
        return m;
    }

    private static String dec(String s) {
        try {
            return URLDecoder.decode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8").replace("+", "%20");
        } catch (Exception e) {
            return "";
        }
    }

    private static String field(String json, String key) {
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

    private static List<String> stringArray(String json) {
        List<String> out = new ArrayList<>();
        if (json == null) return out;
        int i = json.indexOf("\"paths\"");
        if (i < 0) return out;
        int a = json.indexOf('[', i);
        int b = json.indexOf(']', a < 0 ? 0 : a);
        if (a < 0 || b < 0) return out;
        String seg = json.substring(a + 1, b);
        int p = 0;
        while (true) {
            int q1 = seg.indexOf('"', p);
            if (q1 < 0) break;
            StringBuilder sb = new StringBuilder();
            int k = q1 + 1;
            while (k < seg.length()) {
                char c = seg.charAt(k);
                if (c == '\\' && k + 1 < seg.length()) {
                    sb.append(seg.charAt(k + 1));
                    k += 2;
                    continue;
                }
                if (c == '"') break;
                sb.append(c);
                k++;
            }
            out.add(sb.toString());
            p = k + 1;
        }
        return out;
    }

    private static byte[] readBody(InputStream in, Map<String, String> h) throws IOException {
        long len = parseLong(h.get("content-length"), 0);
        if (len <= 0) return new byte[0];
        ByteArrayOutputStream bo = new ByteArrayOutputStream((int) Math.min(len, 1 << 20));
        copyN(in, bo, len);
        return bo.toByteArray();
    }

    private static void copyN(InputStream in, OutputStream out, long len) throws IOException {
        byte[] buf = new byte[65536];
        long left = len;
        while (left > 0) {
            int n = in.read(buf, 0, (int) Math.min(buf.length, left));
            if (n <= 0) break;
            out.write(buf, 0, n);
            left -= n;
        }
    }

    private static String fmtSize(long b) {
        if (b < 0) return "—";
        if (b < 1024) return b + "B";
        if (b < 1024 * 1024) return (b / 1024) + "KB";
        if (b < 1024L * 1024 * 1024) return (b / 1024 / 1024) + "MB";
        return String.format(Locale.US, "%.1fGB", b / 1024.0 / 1024 / 1024);
    }

    private static long parseLong(String s, long def) {
        try {
            return Long.parseLong(s);
        } catch (Exception e) {
            return def;
        }
    }

    private static byte[] readAll(File f) throws IOException {
        try (FileInputStream fi = new FileInputStream(f)) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = fi.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toByteArray();
        }
    }

    private static String ext(String name) {
        int i = name.lastIndexOf('.');
        return i < 0 ? "" : name.substring(i + 1).toLowerCase(Locale.US);
    }

    private static String randomHex(int bytes) {
        byte[] b = new byte[bytes];
        new SecureRandom().nextBytes(b);
        return hex(b);
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format(Locale.US, "%02x", x & 0xFF));
        return sb.toString();
    }

    private static String sha1(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            return hex(md.digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode());
        }
    }

    private static String esc(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(String.format(Locale.US, "\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        return sb.toString();
    }
}