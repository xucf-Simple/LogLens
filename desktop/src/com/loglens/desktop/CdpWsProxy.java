package com.loglens.desktop;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lightweight loopback TCP/HTTP-Upgrade relay that strips the browser's `Origin:` header
 * before forwarding CDP WebSocket connections to Android WebView / Chrome ADB-forwarded ports.
 *
 * Chromium 111+ Android WebView rejects WebSocket upgrades carrying `Origin: devtools://devtools`
 * with HTTP 403 unless the remote process was launched with --remote-allow-origins=*.
 * Stripping `Origin:` in this local loopback bridge matches how Desktop Chrome's native
 * chrome://inspect connects over ADB, while streaming raw WebSocket frames at wire speed.
 */
final class CdpWsProxy {
    private ServerSocket server;
    private volatile boolean running;
    private int port;
    private final ExecutorService pool = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "loglens-cdp-relay");
        t.setDaemon(true);
        return t;
    });

    synchronized int ensureStarted() throws IOException {
        if (running && server != null && !server.isClosed() && port > 0) {
            return port;
        }
        server = new ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"));
        server.setReuseAddress(true);
        port = server.getLocalPort();
        running = true;
        pool.submit(this::acceptLoop);
        return port;
    }

    int port() {
        return port;
    }

    /**
     * Converts a raw ADB-forwarded ws target (e.g. "127.0.0.1:58995/devtools/page/ABC")
     * into a proxy ws param ("127.0.0.1:<proxyPort>/fwd/58995/devtools/page/ABC").
     */
    String rewriteWsParam(int adbLocalPort, String wsParam) throws IOException {
        int proxyPort = ensureStarted();
        String path = wsParam == null ? "" : wsParam.trim();
        int slash = path.indexOf('/');
        String targetPath = slash >= 0 ? path.substring(slash) : "/" + path;
        if (!targetPath.startsWith("/")) targetPath = "/" + targetPath;
        return "127.0.0.1:" + proxyPort + "/fwd/" + adbLocalPort + targetPath;
    }

    private void acceptLoop() {
        while (running) {
            try {
                Socket client = server.accept();
                pool.submit(() -> handleClient(client));
            } catch (IOException ex) {
                if (!running) break;
            }
        }
    }

    private void handleClient(Socket client) {
        Socket upstream = null;
        try {
            client.setTcpNoDelay(true);
            client.setSoTimeout(5000);
            InputStream cin = client.getInputStream();
            ByteArrayOutputStream headerBuf = new ByteArrayOutputStream(1024);
            int matched = 0;
            int b;
            while ((b = cin.read()) != -1) {
                headerBuf.write(b);
                if (headerBuf.size() > 65536) {
                    sendError(client, 431, "Header Too Large");
                    return;
                }
                if ((matched == 0 || matched == 2) && b == '\r') matched++;
                else if ((matched == 1 || matched == 3) && b == '\n') matched++;
                else matched = (b == '\r') ? 1 : 0;
                if (matched == 4) break;
            }
            if (matched != 4) return;

            String rawHeaders = new String(headerBuf.toByteArray(), StandardCharsets.ISO_8859_1);
            String[] lines = rawHeaders.split("\r\n");
            if (lines.length == 0) return;

            // Parse request line: GET /fwd/<port>/<realPath> HTTP/1.1
            String[] reqParts = lines[0].split(" ", 3);
            if (reqParts.length < 3 || !reqParts[1].startsWith("/fwd/")) {
                sendError(client, 400, "Bad Proxy Path");
                return;
            }
            String rest = reqParts[1].substring("/fwd/".length());
            int slash = rest.indexOf('/');
            if (slash <= 0) {
                sendError(client, 400, "Missing Target Path");
                return;
            }
            int targetPort;
            try {
                targetPort = Integer.parseInt(rest.substring(0, slash));
            } catch (NumberFormatException e) {
                sendError(client, 400, "Invalid Target Port");
                return;
            }
            if (targetPort <= 0 || targetPort > 65535) {
                sendError(client, 400, "Out of Range Port");
                return;
            }
            String realPath = rest.substring(slash);

            // Rebuild HTTP upgrade headers without Origin and with rewritten Host
            StringBuilder rebuilt = new StringBuilder();
            rebuilt.append(reqParts[0]).append(' ').append(realPath).append(' ').append(reqParts[2]).append("\r\n");
            for (int i = 1; i < lines.length; i++) {
                String line = lines[i];
                if (line.isEmpty()) continue;
                int colon = line.indexOf(':');
                if (colon <= 0) continue;
                String name = line.substring(0, colon).trim();
                if (name.equalsIgnoreCase("Origin")) continue;
                if (name.equalsIgnoreCase("Host")) {
                    rebuilt.append("Host: 127.0.0.1:").append(targetPort).append("\r\n");
                } else {
                    rebuilt.append(line).append("\r\n");
                }
            }
            rebuilt.append("\r\n");

            upstream = new Socket();
            upstream.connect(new InetSocketAddress("127.0.0.1", targetPort), 3000);
            upstream.setTcpNoDelay(true);
            client.setSoTimeout(0);

            OutputStream uout = upstream.getOutputStream();
            uout.write(rebuilt.toString().getBytes(StandardCharsets.ISO_8859_1));
            uout.flush();

            final Socket cSock = client;
            final Socket uSock = upstream;
            Thread upToClient = new Thread(() -> pipe(uSock, cSock), "loglens-cdp-u2c");
            upToClient.setDaemon(true);
            upToClient.start();
            pipe(cSock, uSock);
            try { upToClient.join(1500); } catch (InterruptedException ignored) {}
        } catch (IOException ignored) {
            try { sendError(client, 502, "Upstream Connection Closed"); } catch (Exception ignored2) {}
        } finally {
            closeQuiet(upstream);
            closeQuiet(client);
        }
    }

    private static void pipe(Socket src, Socket dst) {
        try {
            InputStream in = src.getInputStream();
            OutputStream out = dst.getOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
                out.flush();
            }
        } catch (IOException ignored) {
        } finally {
            try { dst.shutdownOutput(); } catch (IOException ignored) {}
        }
    }

    private static void sendError(Socket s, int code, String msg) {
        try {
            byte[] body = msg.getBytes(StandardCharsets.UTF_8);
            String hdr = "HTTP/1.1 " + code + " " + msg + "\r\nContent-Length: " + body.length + "\r\nConnection: close\r\n\r\n";
            OutputStream out = s.getOutputStream();
            out.write(hdr.getBytes(StandardCharsets.ISO_8859_1));
            out.write(body);
            out.flush();
        } catch (IOException ignored) {
        }
    }

    private static void closeQuiet(Socket s) {
        if (s != null) {
            try { s.close(); } catch (IOException ignored) {}
        }
    }

    synchronized void close() {
        running = false;
        if (server != null) {
            try { server.close(); } catch (IOException ignored) {}
            server = null;
        }
        port = 0;
        pool.shutdownNow();
    }
}
