package com.halvamazd.voidcloud;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * UDP 广播兜底：有些路由会吃掉 mDNS 组播，那就喊一嗓子。
 * 请求 HEAD，应答里带 device_id / version / 真正的 HTTP 端口。
 */
public class UdpBeacon {

    public static final int PORT_BASE = 8765;
    public static final int PORT_TRIES = 10;
    public static final String REQ_HEAD = "LEYLINE_DISCOVER_V1";
    public static final String RESP_HEAD = "LEYLINE_NODE_V1";

    public interface Log {
        void onLog(String msg);
    }

    private final Log log;
    private DatagramSocket socket;
    private Thread thread;
    private volatile boolean running = false;
    private int port = 0;

    public UdpBeacon(Log l) {
        log = l;
    }

    public synchronized int start(String deviceId, String version, int httpPort) {
        stop();
        for (int i = 0; i < PORT_TRIES; i++) {
            try {
                DatagramSocket s = new DatagramSocket(null);
                s.setReuseAddress(true);
                s.bind(new java.net.InetSocketAddress(PORT_BASE + i));
                s.setBroadcast(true);
                socket = s;
                port = PORT_BASE + i;
                break;
            } catch (Exception ignored) {
            }
        }
        if (socket == null) {
            emit("UDP 广播端口全被占用，启用失败");
            return 0;
        }
        final String did = deviceId == null ? "" : deviceId;
        final String ver = version == null ? "" : version;
        final String resp = RESP_HEAD + "|device_id=" + did + "|version=" + ver
                + "|port=" + httpPort;
        running = true;
        thread = new Thread(() -> {
            byte[] buf = new byte[1024];
            while (running) {
                try {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    socket.receive(p);
                    String msg = new String(p.getData(), p.getOffset(), p.getLength(),
                            StandardCharsets.UTF_8).trim();
                    if (!msg.startsWith(REQ_HEAD)) continue;
                    byte[] out = resp.getBytes(StandardCharsets.UTF_8);
                    DatagramPacket r = new DatagramPacket(out, out.length,
                            p.getAddress(), p.getPort());
                    socket.send(r);
                } catch (SocketTimeoutException ignored) {
                } catch (Exception e) {
                    if (!running) break;
                }
            }
        }, "leyline-udp-beacon");
        thread.setDaemon(true);
        thread.start();
        emit("UDP 广播应答已就绪 · 端口 " + port + " · device "
                + (did.length() > 8 ? did.substring(0, 8) : did) + " · v" + ver);
        return port;
    }

    public synchronized void stop() {
        running = false;
        if (socket != null) {
            try {
                socket.close();
            } catch (Exception ignored) {
            }
        }
        socket = null;
        port = 0;
    }

    public int getPort() {
        return port;
    }

    private void emit(String msg) {
        if (log != null) log.onLog(msg);
    }

    /** 客户端：把请求发去广播地址。 */
    public static String request(String clientDevice) {
        return REQ_HEAD + "|" + (clientDevice == null ? "" : clientDevice);
    }
}