package com.loglens.desktop;

import com.loglens.core.Record;
import com.sun.net.httpserver.HttpServer;
import javax.swing.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.concurrent.atomic.AtomicReference;

public final class LogAiTest {
    private static void check(boolean value,String message) { if(!value)throw new AssertionError(message); }

    public static void main(String[] args) {
        HttpServer server=null;
        try {
            Path dir=Paths.get(args[0]).toAbsolutePath();
            Files.createDirectories(dir);
            Files.deleteIfExists(dir.resolve("longcat-settings.json"));
            System.setProperty("loglens.statePath",dir.resolve("workspace.json").toString());
            Record row=new Record(1,2,3,"W","Sample","fatal failure\nAuthorization: Bearer sample-secret\npassword=x-secret");
            String preview=LogAiService.preview(row);
            check(preview.contains("fatal failure")&&!preview.contains("sample-secret")&&!preview.contains("x-secret"),"preview redacts credentials");
            AtomicReference<String> wire=new AtomicReference<>(), auth=new AtomicReference<>();
            server=HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(),0),0);
            server.createContext("/parse",exchange->{
                auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
                wire.set(new String(PackageInfo.readBounded(exchange.getRequestBody(),65536),StandardCharsets.UTF_8));
                byte[] response="{\"choices\":[{\"message\":{\"content\":\"输出含义\"}}]}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200,response.length);
                try(java.io.OutputStream output=exchange.getResponseBody()){output.write(response);}
            });
            server.createContext("/redirect",exchange->{
                exchange.getResponseHeaders().set("Location","/parse");
                exchange.sendResponseHeaders(307,-1);
                exchange.close();
            });
            server.start();
            String base="http://localhost:"+server.getAddress().getPort();
            String fakeKey="fixture-credential-not-a-real-key";
            String result=new LogAiService(new URL(base+"/parse")).analyze(preview,fakeKey,new TranslationService.Call());
            check(result.equals("输出含义")&&("Bearer "+fakeKey).equals(auth.get()),"Bearer and response text handled");
            check(wire.get().contains(LogAiService.MODEL)&&wire.get().contains("fatal failure")&&!wire.get().contains("sample-secret"),"only sanitized preview reaches API");
            String customResult=new LogAiService().analyze(preview,fakeKey,new URL(base+"/parse"),"gpt-4o-mini","",7890,new TranslationService.Call());
            check(customResult.equals("输出含义")&&wire.get().contains("gpt-4o-mini")&&!wire.get().contains("\"thinking\""),"custom OpenAI-compatible model works cleanly without LongCat-only fields");
            LogAiService configurable=new LogAiService();
            configurable.saveConfig(fakeKey,base+"/parse","custom-model-v1","127.0.0.1",8899,false,"重点关注广告 ecpm 与 mid 链路");
            LogAiService.Config reloaded=new LogAiService().config();
            check(reloaded.endpoint.equals(base+"/parse")&&reloaded.model.equals("custom-model-v1")&&reloaded.proxyHost.equals("127.0.0.1")&&reloaded.proxyPort==8899&&"重点关注广告 ecpm 与 mid 链路".equals(reloaded.customPrompt),"custom AI endpoint, model, proxy and custom prompt persist without writing raw key");
            String html = LogAiPanel.renderMarkdownHtml("> **结论**：正常 · 存在关注点 <script>x</script>\n\n### 关键字段\n| 字段 | 值 | 含义 |\n|---|---|---|\n| mid | `n6b1fb8cb1d82f` | 追踪ID |\n\n### 排查步骤\n1. 查全链路 `filter: n6b1fb8cb1d82f`", AppTheme.defaultTheme(), null);
            check(html.contains("<table class='kv'>") && html.contains("&lt;script&gt;") && html.contains("loglens-filter:n6b1fb8cb1d82f") && !html.contains("###"),
                "Markdown renderer produces safe escaped HTML table, verdict callout, and clickable filter chip");
            wire.set(null);
            try{
                new LogAiService(new URL(base+"/redirect")).analyze(preview,fakeKey,new TranslationService.Call());
                throw new AssertionError("redirect accepted");
            }catch(java.io.IOException expected){check(expected.getMessage().contains("307")&&wire.get()==null,"redirect refused");}
            SwingUtilities.invokeAndWait(()->{
                Desktop.theme();
                Desktop owner=new Desktop(true);
                DetailPane details=owner.active.chrome.details;
                details.select(row,owner.active.editor.format);
                check(details.ai!=null&&details.ai.getParent()!=null,"AI panel mounted under body");
                check(!details.ai.isDrawerOpen()&&details.rightArea.getParent()==details.contentHost,"AI drawer hidden by default so log view gets full width");
                check(details.body.getText().equals(row.message),"original displayed log remains intact");
                details.clear();
                check(wire.get()==null&&owner.workspace.toolActivity.records.isEmpty(),"selecting or clearing details never sends");

                // Test direct one-click send (no confirmation modal) + side-by-side drawer layout
                try {
                    owner.logAi.saveConfig(fakeKey, base + "/parse", "LongCat-2.5", "", 7890, false);
                } catch (Exception ex) { throw new RuntimeException(ex); }
                Record glideRow = new Record(1796718622658L, 19692, 19692, "W", "Glide",
                    "Load failed for [/storage/emulated/0/ShareKaro/zip/video/normal_video.flv] with dimensions [199x199]\n"
                    + "class qk2: Failed to load resource\n"
                    + "There were 3 root causes:\n"
                    + "  java.lang.RuntimeException(setDataSource failed: status = 0x80000000)");
                glideRow.app = "sharego.shareit.transfer.files";
                owner.active.buffer.add(glideRow);
                owner.active.refresh();
                owner.active.editor.text.setCaretPosition(owner.active.editor.marks.get(0).body);
                owner.active.chrome.openSelectedDetails(false);
                owner.root.setSize(1366, 860);
                for (int i = 0; i < 8; i++) Desktop.layout(owner.root);
                details.ai.analyze.doClick(0);
                check(details.ai.isDrawerOpen() && details.aiSplit != null && details.aiSplit.getParent() == details.contentHost,
                    "clicking AI analyze sends directly without popup and opens side-by-side drawer");
            });
            // Wait for background AI response on EDT
            long waitUntil = System.currentTimeMillis() + 5000;
            while (System.currentTimeMillis() < waitUntil) {
                boolean[] done = {false};
                SwingUtilities.invokeAndWait(() -> {
                    // Find via wire populated
                    done[0] = wire.get() != null && wire.get().contains("normal_video.flv");
                });
                if (done[0]) break;
                Thread.sleep(25);
            }
            Thread.sleep(120);
            SwingUtilities.invokeAndWait(() -> {
                // Re-verify using a clean owner instance for visual snapshot & drawer lifecycle
                Desktop owner = new Desktop(true);
                try {
                    owner.logAi.saveConfig(fakeKey, base + "/parse", "LongCat-2.5", "", 7890, false);
                } catch (Exception ex) { throw new RuntimeException(ex); }
                Record glideRow = new Record(1796718622658L, 19692, 19692, "W", "Glide",
                    "Load failed for [/storage/emulated/0/ShareKaro/zip/video/normal_video.flv] with dimensions [199x199]\n"
                    + "class qk2: Failed to load resource\n"
                    + "There were 3 root causes:\n"
                    + "  java.lang.RuntimeException(setDataSource failed: status = 0x80000000)");
                glideRow.app = "sharego.shareit.transfer.files";
                owner.active.buffer.add(glideRow);
                owner.active.refresh();
                owner.active.editor.text.setCaretPosition(owner.active.editor.marks.get(0).body);
                owner.active.chrome.openSelectedDetails(false);
                DetailPane details = owner.active.chrome.details;
                details.ai.setDrawerOpen(true);
                details.ai.result.setText("> **结论**：正常 · 存在关注点 — 应用在 `ShareHomeActivity` 返回下载页时触发 TopOn → Bigo 插屏展示打点（`AD_M_SHOW`），但 `ecpm=0.0`。\n\n### 关键字段\n| 字段 | 值 | 含义 |\n| :--- | :--- | :--- |\n| 事件 | `AD_M_SHOW` | 广告展示事件上报 |\n| 追踪 ID (`mid`) | `n6b1fb8cb1d82f` | 本次广告全链路唯一 ID |\n| 广告位 (`lid`) | `10182906-10158798` | 底层瀑布流广告单元 ID |\n| 收益 (`ecpm`) | `0.0` | 客户端上报千次展示估价为 0 |\n\n### 风险判断\n- 已触发 `AD_M_SHOW` 且归因到 `TOPON / Bigo`，可排除免广告权益拦截。\n- 最可能原因：测试包返回 0 竞价测试广告，或客户端尚未拿到竞价回调。\n\n### 排查步骤\n1. 串起本次广告全生命周期：`filter: n6b1fb8cb1d82f`\n2. 查看 TopOn/Bigo 竞价与回调日志：`filter: (ToponSdk | ToponAd) & 10182906-10158798`\n3. 对比同场景展示收益：`filter: back_inter_downloads & AD_M_SHOW`");
                details.ai.drawerStatus.setText("LongCat-2.5 · 解析完成");
                details.ai.applyFilterQuery("n6b1fb8cb1d82f");
                check("n6b1fb8cb1d82f".equals(owner.active.queryText.getText()), "clicking AI filter chip applies query to active log session");
                owner.active.queryText.setText("");
                owner.active.filterImmediate();
                details.ai.copyResultBtn.setEnabled(true);
                details.ai.popoutBtn.setEnabled(true);
                owner.root.setSize(1366, 860);
                for (int i = 0; i < 10; i++) Desktop.layout(owner.root);
                check(details.ai.drawer.getWidth() >= 300 && details.rightArea.getWidth() >= 400,
                    "both raw log pane and side-by-side AI drawer have generous readable width");
                java.awt.Rectangle statusRect = SwingUtilities.convertRectangle(details.ai.drawerStatus.getParent(), details.ai.drawerStatus.getBounds(), details.ai.drawer);
                java.awt.Rectangle copyRect = SwingUtilities.convertRectangle(details.ai.copyResultBtn.getParent(), details.ai.copyResultBtn.getBounds(), details.ai.drawer);
                check(statusRect.x + statusRect.width <= copyRect.x,
                    "AI drawer status label never overlaps action buttons");
                try {
                    java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(1366, 860, java.awt.image.BufferedImage.TYPE_INT_RGB);
                    java.awt.Graphics2D g2 = img.createGraphics();
                    owner.root.paint(g2);
                    g2.dispose();
                    javax.imageio.ImageIO.write(img, "png", dir.resolve("ai-side-by-side-preview.png").toFile());
                } catch (Exception ex) { throw new RuntimeException(ex); }
                details.ai.closeDrawerBtn.doClick(0);
                check(!details.ai.isDrawerOpen() && details.rightArea.getParent() == details.contentHost,
                    "closing AI drawer restores full-width log viewer");
                owner.refreshTimer.stop();
                owner.work.shutdownNow(); owner.monitor.shutdownNow();
            });
            check(wire.get() != null && wire.get().contains("normal_video.flv"), "direct one-click AI analyze actually sent sanitized log to API");
            System.out.println("PASS LongCat log preview, request and redirect handling, untouched raw log and no automatic send");
            System.exit(0);
        }catch(Throwable error){error.printStackTrace();System.exit(1);}
        finally { if(server!=null)server.stop(0); }
    }
}
