package com.halvamazd.voidcloud;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;

import java.nio.charset.StandardCharsets;

/**
 * 服务端的 mDNS / DNS-SD 广播。
 * TXT 只放两样东西：device_id 与 version —— 名字什么都不代表，身份只认 device_id。
 */
public class MdnsBeacon {

    public static final String SERVICE_TYPE = "_leyline._tcp.";
    private static final String PREFIX = "LEYLINE-";

    public interface Log {
        void onLog(String msg);
    }

    private final Context ctx;
    private final Log log;
    private NsdManager nsd;
    private NsdManager.RegistrationListener listener;
    private String deviceId = "";
    private String version = "";
    private int port = 0;
    private boolean running = false;

    public MdnsBeacon(Context c, Log l) {
        ctx = c.getApplicationContext();
        log = l;
    }

    public synchronized void start(String deviceId, String version, int port) {
        stop();
        this.deviceId = deviceId == null ? "" : deviceId;
        this.version = version == null ? "" : version;
        this.port = port;
        try {
            nsd = (NsdManager) ctx.getSystemService(Context.NSD_SERVICE);
            if (nsd == null) {
                emit("mDNS 不可用：系统没有 NsdManager");
                return;
            }
            NsdServiceInfo info = new NsdServiceInfo();
            String tail = this.deviceId.length() > 6
                    ? this.deviceId.substring(this.deviceId.length() - 6) : this.deviceId;
            info.setServiceName(PREFIX + tail);
            info.setServiceType(SERVICE_TYPE);
            info.setPort(port);
            info.setAttribute("device_id", this.deviceId);
            info.setAttribute("version", this.version);

            listener = new NsdManager.RegistrationListener() {
                @Override
                public void onServiceRegistered(NsdServiceInfo svc) {
                    synchronized (MdnsBeacon.this) {
                        if (!running) return;
                    }
                    emit("mDNS 广播已启动 · " + (svc == null ? PREFIX : svc.getServiceName())
                            + " · device " + shortId(MdnsBeacon.this.deviceId)
                            + " · v" + MdnsBeacon.this.version + " · 端口 " + MdnsBeacon.this.port);
                }

                @Override
                public void onRegistrationFailed(NsdServiceInfo svc, int code) {
                    synchronized (MdnsBeacon.this) {
                        running = false;
                    }
                    emit("mDNS 广播失败（" + code + "），改用 UDP 广播兜底");
                }

                @Override
                public void onServiceUnregistered(NsdServiceInfo svc) {
                    emit("mDNS 广播已停止");
                }

                @Override
                public void onUnregistrationFailed(NsdServiceInfo svc, int code) {
                    emit("mDNS 停止失败（" + code + "）");
                }
            };
            running = true;
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener);
        } catch (Exception e) {
            running = false;
            emit("mDNS 广播启动异常：" + e.getMessage());
        }
    }

    public synchronized void stop() {
        boolean was = running;
        running = false;
        if (nsd != null && listener != null) {
            try {
                nsd.unregisterService(listener);
            } catch (Exception ignored) {
            }
        }
        listener = null;
        if (was) emit("mDNS 广播已收起");
    }

    public synchronized boolean isRunning() {
        return running;
    }

    private void emit(String msg) {
        if (log != null) log.onLog(msg);
    }

    private static String shortId(String id) {
        if (id == null || id.isEmpty()) return "--";
        return id.length() <= 8 ? id : id.substring(0, 8);
    }
}
