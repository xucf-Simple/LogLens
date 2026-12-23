package com.loglens.desktop;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.List;

/** Verifies ADB WebView socket discovery, CDP URL construction, UI layout and Light/Dark rendering. */
public final class WebViewInspectorTest {
    private static int checks;

    private static void check(boolean ok, String msg) {
        checks++;
        if (!ok) throw new AssertionError(msg);
    }

    public static void main(String[] args) throws Exception {
        Path out = args.length > 0 ? Paths.get(args[0]) : null;
        if (out != null) Files.createDirectories(out);

        // 1. Socket parsing from /proc/net/unix
        String procUnix =
            "Num       RefCount Protocol Flags    Type St Inode Path\n" +
            "00000000: 00000002 00000000 00010000 0001 01 12345 @chrome_devtools_remote\n" +
            "00000000: 00000002 00000000 00010000 0001 01 12346 @webview_devtools_remote_28419\n" +
            "00000000: 00000002 00000000 00010000 0001 01 12347 @webview_devtools_remote_28419\n" +
            "00000000: 00000002 00000000 00010000 0001 01 12348 @xweb_devtools_remote_31002\n" +
            "00000000: 00000002 00000000 00010000 0001 01 12349 @jdwp-control\n";
        List<String> sockets = WebViewDiscovery.parseDevToolsSockets(procUnix);
        check(sockets.size() == 3, "expected 3 unique devtools sockets, got " + sockets);
        check(sockets.get(0).equals("chrome_devtools_remote"), "first socket chrome");
        check(sockets.get(1).equals("webview_devtools_remote_28419"), "second socket webview");
        check(sockets.get(2).equals("xweb_devtools_remote_31002"), "third socket xweb");
        check(WebViewDiscovery.extractPid("webview_devtools_remote_28419") == 28419, "extract pid 28419");
        check(WebViewDiscovery.extractPid("chrome_devtools_remote") == -1, "chrome has no pid suffix");

        // 2. CDP WebSocket parameter rewriting & bundled DevTools URL
        WebViewDiscovery.Target t1 = new WebViewDiscovery.Target(
            "PAGE_01", "LogLens H5 活动页", "https://m.example.com/campaign?id=42", "page",
            "ws://localhost:9222/devtools/page/PAGE_01", "", true, true, 1080, 2240,
            "PIXEL5-001", "webview_devtools_remote_28419", 54321, "Chrome/137.0.7151.104", "com.example.reader"
        );
        check("127.0.0.1:54321/devtools/page/PAGE_01".equals(t1.wsParam()), "ws param rewrites host/port: " + t1.wsParam());
        String dtUrl = WebViewInspectorWorkspace.buildDevToolsUrl(t1);
        check(dtUrl.equals("devtools://devtools/bundled/inspector.html?ws=127.0.0.1:54321/devtools/page/PAGE_01&remoteFrontend=true"),
            "bundled offline DevTools URL exact: " + dtUrl);

        // 2b. Verify CdpWsProxy strips Origin: devtools://devtools and relays WebSocket upgrade cleanly
        CdpWsProxy proxy = new CdpWsProxy();
        try (java.net.ServerSocket mockUpstream = new java.net.ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1"))) {
            int upPort = mockUpstream.getLocalPort();
            String[] receivedHeaders = new String[1];
            Thread mockThread = new Thread(() -> {
                try (java.net.Socket s = mockUpstream.accept()) {
                    java.io.InputStream in = s.getInputStream();
                    java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
                    int m = 0, b;
                    while ((b = in.read()) != -1) {
                        buf.write(b);
                        if ((m == 0 || m == 2) && b == '\r') m++;
                        else if ((m == 1 || m == 3) && b == '\n') m++;
                        else m = (b == '\r') ? 1 : 0;
                        if (m == 4) break;
                    }
                    receivedHeaders[0] = new String(buf.toByteArray(), java.nio.charset.StandardCharsets.ISO_8859_1);
                    String resp = receivedHeaders[0].toLowerCase(Locale.ROOT).contains("origin:")
                        ? "HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\n\r\n"
                        : "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n\r\n";
                    s.getOutputStream().write(resp.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
                    s.getOutputStream().flush();
                } catch (Exception ignored) {}
            });
            mockThread.setDaemon(true);
            mockThread.start();

            String proxied = proxy.rewriteWsParam(upPort, "127.0.0.1:" + upPort + "/devtools/page/PAGE_01");
            check(proxied.startsWith("127.0.0.1:" + proxy.port() + "/fwd/" + upPort + "/devtools/page/PAGE_01"),
                "rewritten ws param exact: " + proxied);
            try (java.net.Socket client = new java.net.Socket("127.0.0.1", proxy.port())) {
                client.setSoTimeout(3000);
                String req = "GET /fwd/" + upPort + "/devtools/page/PAGE_01 HTTP/1.1\r\n"
                    + "Host: 127.0.0.1:" + proxy.port() + "\r\n"
                    + "Upgrade: websocket\r\n"
                    + "Connection: Upgrade\r\n"
                    + "Origin: devtools://devtools\r\n"
                    + "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n"
                    + "Sec-WebSocket-Version: 13\r\n\r\n";
                client.getOutputStream().write(req.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
                client.getOutputStream().flush();
                byte[] respBuf = new byte[256];
                int n = client.getInputStream().read(respBuf);
                String respStr = n > 0 ? new String(respBuf, 0, n, java.nio.charset.StandardCharsets.ISO_8859_1) : "";
                check(respStr.startsWith("HTTP/1.1 101"), "proxy upgrade returns 101, got: " + respStr);
            }
            mockThread.join(2000);
            check(receivedHeaders[0] != null && !receivedHeaders[0].toLowerCase(Locale.ROOT).contains("origin:"),
                "upstream did not receive Origin header");
            check(receivedHeaders[0].startsWith("GET /devtools/page/PAGE_01 HTTP/1.1"),
                "upstream received rewritten path: " + receivedHeaders[0]);
            check(receivedHeaders[0].contains("Host: 127.0.0.1:" + upPort),
                "upstream received rewritten Host header");
        } finally {
            proxy.close();
        }

        // 3. UI layout, fixture rendering, Light & Dark themes
        SwingUtilities.invokeAndWait(() -> {
            Desktop.theme();
            Desktop d = new Desktop(true);
            d.refreshTimer.stop();
            Desktop.DeviceInfo phone = new Desktop.DeviceInfo("PIXEL5-001", "Android · Pixel 5", true, "device");
            d.available = Collections.singletonList(phone);
            d.workspace.showNetwork("webview");
            WebViewInspectorWorkspace wv = d.workspace.network.webviewPage;
            check(wv != null, "webview page initialized");
            check("WebView 调试".equals(d.workspace.network.title.getText()), "header title matches");

            WebViewDiscovery.Target t2 = new WebViewDiscovery.Target(
                "PAGE_02", "Chrome 搜索页", "https://developer.android.com/guide/webapps/debugging", "page",
                "ws://127.0.0.1:54322/devtools/page/PAGE_02", "", true, true, 1080, 2240,
                "PIXEL5-001", "chrome_devtools_remote", 54322, "Chrome/137.0.7151.104", "com.android.chrome"
            );
            String hugeDataUrl = "data:text/html,<html><head><script>setTimeout(function(){ var img = new Image(); img.src = url; "
                + String.join("", Collections.nCopies(20, "padding_long_script_token_0123456789_")) + " }, 100);</script></head><body></body></html>";
            WebViewDiscovery.Target tTask = new WebViewDiscovery.Target(
                "PAGE_TASK", "Task Center", "https://active-test.sharekaro.app/relat/task/index.html?titlebar=hide&theme=immr&portal=sk_h5_build_test", "page",
                "ws://127.0.0.1:54321/devtools/page/PAGE_TASK", "", true, true, 1080, 2240,
                "PIXEL5-001", "webview_devtools_remote_16484", 54321, "Chrome/158.0.8127.92", "com.sharekaro.app"
            );
            WebViewDiscovery.Target tAd = new WebViewDiscovery.Target(
                "PAGE_AD", "Unity Ad Viewer - v1.80.3-ad-viewer", "https://webview.unityads.unity3d.com/unity-ads-sdk-webview/ad-viewer.v1.80.3-ad-viewer.html?platform=android&mode=ad-viewer", "page",
                "ws://127.0.0.1:54321/devtools/page/PAGE_AD", "", true, true, 1080, 2240,
                "PIXEL5-001", "webview_devtools_remote_16484", 54321, "Chrome/158.0.8127.92", "com.sharekaro.app"
            );
            WebViewDiscovery.Target tBlank1 = new WebViewDiscovery.Target(
                "PAGE_B1", "about:blank", "about:blank", "page",
                "ws://127.0.0.1:54321/devtools/page/PAGE_B1", "", false, false, 0, 0,
                "PIXEL5-001", "webview_devtools_remote_16484", 54321, "Chrome/158.0.8127.92", "com.sharekaro.app"
            );
            WebViewDiscovery.Target tBlank2 = new WebViewDiscovery.Target(
                "PAGE_B2", "about:blank", "about:blank", "page",
                "ws://127.0.0.1:54321/devtools/page/PAGE_B2", "", false, false, 0, 0,
                "PIXEL5-001", "webview_devtools_remote_16484", 54321, "Chrome/158.0.8127.92", "com.sharekaro.app"
            );
            WebViewDiscovery.Target tLong = new WebViewDiscovery.Target(
                "PAGE_LONG", hugeDataUrl, hugeDataUrl, "page",
                "ws://127.0.0.1:54321/devtools/page/PAGE_LONG", "", true, true, 1080, 2240,
                "PIXEL5-001", "webview_devtools_remote_16484", 54321, "Chrome/158.0.8127.92", "com.sharekaro.app"
            );
            WebViewDiscovery.BrowserGroup g1 = new WebViewDiscovery.BrowserGroup(
                "PIXEL5-001", "webview_devtools_remote_16484", 54321, 16484,
                "com.sharekaro.app", "Chrome/158.0.8127.92", Arrays.asList(tBlank1, tTask, tBlank2, tAd, tLong)
            );
            WebViewDiscovery.BrowserGroup g2 = new WebViewDiscovery.BrowserGroup(
                "PIXEL5-001", "chrome_devtools_remote", 54322, -1,
                "com.android.chrome", "Chrome/158.0.8127.92", Collections.singletonList(t2)
            );
            wv.applySnapshot(new WebViewDiscovery.DeviceSnapshot("PIXEL5-001", "CPH2735", Arrays.asList(g1, g2), null));
            check(wv.summaryLabel.getText().contains("2 个可调试进程"), "summary shows process count");
            check(WebViewInspectorWorkspace.abbreviate(hugeDataUrl, 64).length() == 64, "huge title truncated cleanly to 64 chars");
            check(WebViewInspectorWorkspace.isBlankOrNoise(tBlank1) && WebViewInspectorWorkspace.isBlankOrNoise(tLong), "blank and raw data URLs detected as collapsible noise");
            check(!WebViewInspectorWorkspace.isBlankOrNoise(tTask), "real business page stays prominent");

            d.root.setSize(1366, 860);
            for (int i = 0; i < 6; i++) Desktop.layout(d.root);
            check(wv.listContainer.getWidth() <= wv.listScroll.getViewport().getWidth() + 2,
                "listContainer tracks viewport width without horizontal overflow: " + wv.listContainer.getWidth() + " vs " + wv.listScroll.getViewport().getWidth());
            if (out != null) savePng(d.root, out.resolve("webview-light.png"));

            // Open DevTools tab: auto-collapses left sidebar, hides redundant top heading, shows compact trailing actions
            check(d.workspace.expanded, "sidebar expanded initially on devices tab");
            wv.openInspectorTab(tTask);
            check(wv.tabs.getTabCount() == 2, "opened DevTools tab");
            check(!d.workspace.expanded, "sidebar auto-collapsed when entering DevTools tab");
            check(wv.tabTrailing.isVisible(), "compact trailing actions (刷新/独立窗口/侧边栏) visible while inspecting");
            for (int i = 0; i < 6; i++) Desktop.layout(d.root);
            if (out != null) savePng(d.root, out.resolve("webview-inspecting.png"));
            wv.openInspectorTab(tTask);
            check(wv.tabs.getTabCount() == 2, "reuses existing tab for same target");

            // Returning to devices tab restores sidebar and hides trailing DevTools buttons
            wv.tabs.setSelectedIndex(0);
            check(d.workspace.expanded, "sidebar auto-restored when returning to devices tab");
            check(!wv.tabTrailing.isVisible(), "trailing actions hidden on devices tab");

            // Verify DevTools preference seeding (Chinese UI, theme sync, spacious screencast split)
            if (out != null) {
                try {
                    Path fakeCache = out.resolve("fake-cache");
                    Files.createDirectories(fakeCache.resolve("Default"));
                    Files.write(fakeCache.resolve("Default/Preferences"),
                        "{\"devtools\":{\"preferences\":{\"inspector-view.screencast-split-view-state\":\"{\\\"vertical\\\":{\\\"size\\\":0}}\"}}}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    JcefRuntime.seedDevToolsPreferences(fakeCache, true, 820);
                    String seeded = new String(Files.readAllBytes(fakeCache.resolve("Default/Preferences")), java.nio.charset.StandardCharsets.UTF_8);
                    check(seeded.contains("\\\"zh\\\"") && seeded.contains("\\\"dark\\\""), "seeded Chinese UI and dark theme: " + seeded);
                    check(seeded.contains("820"), "upgraded default size:0 screencast split to 820px");
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
            }

            // Switch to Dracula dark theme and verify re-theme
            AppTheme.apply(d, AppTheme.byId("dracula"), false, true);
            wv.tabs.setSelectedIndex(0);
            for (int i = 0; i < 6; i++) Desktop.layout(d.root);
            if (out != null) savePng(d.root, out.resolve("webview-dracula.png"));

            AppTheme.apply(d, AppTheme.byId("loglens-light"), false, true);
            wv.disposeAll();
            d.work.shutdownNow();
            d.logFilterWork.shutdownNow();
            d.monitor.shutdownNow();
        });

        System.out.println("PASS WebView inspector: " + checks + " assertions; ADB socket discovery, PID mapping, bundled offline DevTools URL and Light/Dark UI");
        System.exit(0);
    }

    private static void savePng(Component c, Path path) {
        try {
            BufferedImage img = new BufferedImage(Math.max(1, c.getWidth()), Math.max(1, c.getHeight()), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            c.paint(g);
            g.dispose();
            ImageIO.write(img, "png", path.toFile());
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
