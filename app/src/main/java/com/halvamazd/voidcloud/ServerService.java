package com.halvamazd.voidcloud;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/** 把地脉服务端常驻在后台：前台服务 + 唤醒锁。 */
public class ServerService extends Service {

    private static final String CHANNEL = "leyline_server";
    private static final int NOTIFY_ID = 1001;

    private static volatile CloudServer server;
    private static volatile boolean running = false;
    private static volatile String lastError = "";

    private PowerManager.WakeLock lock;

    public static boolean isRunning() {
        return running;
    }

    public static int port() {
        return server == null ? 0 : server.getPort();
    }

    public static long uptime() {
        return server == null ? 0 : server.getUptime();
    }

    public static String error() {
        return lastError;
    }

    public static void forget() {
        running = false;
        server = null;
        lastError = "";
    }

    public static java.util.List<CloudServer.SessionInfo> sessions() {
        CloudServer s = server;
        return s == null ? new java.util.ArrayList<CloudServer.SessionInfo>() : s.sessionList();
    }

    public static java.util.List<CloudServer.AuditRow> audit() {
        CloudServer s = server;
        return s == null ? new java.util.ArrayList<CloudServer.AuditRow>() : s.auditList();
    }

    public static boolean kick(String sid) {
        CloudServer s = server;
        return s != null && s.kickSession(sid);
    }

    public static int kickAll(String reason) {
        CloudServer s = server;
        return s == null ? 0 : s.kickAllSessions(reason);
    }

    public static void onNetworkChanged() {
        CloudServer s = server;
        if (s != null) s.onNetworkChanged();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "地脉守护",
                    NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("本机节点运行状态");
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(NOTIFY_ID, build("正在启动服务端…", false));

        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null && lock == null) {
            lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "leyline:server");
            lock.setReferenceCounted(false);
            lock.acquire();
        }

        if (server == null) server = new CloudServer(this, null);
        if (!running) {
            new Thread(() -> {
                try {
                    int p = server.start(8080);
                    running = true;
                    lastError = "";
                    notify(build("守护中 · 端口 " + p, true));
                } catch (Exception e) {
                    lastError = e.getMessage() == null ? "启动失败" : e.getMessage();
                    running = false;
                    notify(build("启动失败：" + lastError, false));
                }
            }, "leyline-boot").start();
        }
        return START_STICKY;
    }

    private Notification build(String text, boolean ok) {
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) b = new Notification.Builder(this, CHANNEL);
        else b = new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.stat_sys_upload)
                .setContentTitle("地脉直连")
                .setContentText(text)
                .setOngoing(true)
                .setShowWhen(false);
        if (Build.VERSION.SDK_INT >= 21) b.setColor(ok ? 0xFF1E8F68 : 0xFFFF7A7A);
        return b.build();
    }

    private void notify(Notification n) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(NOTIFY_ID, n);
    }

    @Override
    public void onDestroy() {
        if (server != null) {
            server.stop();
            server = null;
        }
        running = false;
        if (lock != null && lock.isHeld()) lock.release();
        lock = null;
        stopForeground(true);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}