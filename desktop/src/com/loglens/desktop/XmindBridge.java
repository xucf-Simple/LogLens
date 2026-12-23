package com.loglens.desktop;

import com.loglens.core.Json;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * Isolated Python bridge for LogLens Xmind Toolbox (26 features + library search + LogLens synergies).
 * Reuses the bundled Python 3.12 runtime shipped in network/runtime on both Windows and macOS ARM64.
 */
final class XmindBridge {
    private static final long DEFAULT_TIMEOUT_SECONDS = 90;

    private XmindBridge() {}

    static File resolveEngineScript() throws IOException {
        String homeProp = System.getProperty("loglens.home", System.getProperty("user.dir"));
        File[] candidates = new File[]{
            new File(homeProp, "xmind/engine.py"),
            new File("xmind/engine.py").getAbsoluteFile(),
            new File(System.getProperty("user.dir"), "xmind/engine.py")
        };
        for (File f : candidates) {
            if (f != null && f.isFile()) return f.getAbsoluteFile();
        }
        throw new IOException("Xmind 引擎脚本缺失（xmind/engine.py），请安装完整版 LogLens。");
    }

    static String resolvePythonExecutable() throws IOException {
        String override = System.getProperty("loglens.networkPython");
        if (override != null && !override.trim().isEmpty() && new File(override.trim()).isFile()) {
            return new File(override.trim()).getAbsolutePath();
        }
        String homeProp = System.getProperty("loglens.home", System.getProperty("user.dir"));
        String rel = Platform.windows() ? "network/runtime/python.exe" : "network/runtime/bin/python3";
        File[] candidates = new File[]{
            new File(homeProp, rel),
            new File(System.getProperty("user.dir"), rel),
            new File(homeProp, "build/windows/LogLens/" + rel),
            new File("D:/LogLens-Python-Runtime-Build/python.exe")
        };
        for (File f : candidates) {
            if (f != null && f.isFile()) return f.getAbsolutePath();
        }
        throw new IOException("Xmind 依赖的内置 Python 运行时缺失，请安装完整版 LogLens。");
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> call(Map<String, Object> request) throws IOException {
        return call(request, DEFAULT_TIMEOUT_SECONDS);
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> call(Map<String, Object> request, long timeoutSeconds) throws IOException {
        File script = resolveEngineScript();
        String python = resolvePythonExecutable();

        ProcessBuilder pb = new ProcessBuilder(python, "-B", "-u", script.getAbsolutePath());
        pb.directory(script.getParentFile());
        pb.environment().put("PYTHONIOENCODING", "utf-8");
        pb.environment().put("PYTHONUTF8", "1");
        Process proc = pb.start();

        String payload = Json.write(request);
        try (OutputStream os = proc.getOutputStream()) {
            os.write(payload.getBytes(StandardCharsets.UTF_8));
            os.flush();
        }

        final StringBuilder stdout = new StringBuilder();
        final StringBuilder stderr = new StringBuilder();
        Thread outThread = new Thread(() -> readFully(proc.getInputStream(), stdout), "xmind-stdout");
        Thread errThread = new Thread(() -> readFully(proc.getErrorStream(), stderr), "xmind-stderr");
        outThread.setDaemon(true);
        errThread.setDaemon(true);
        outThread.start();
        errThread.start();

        boolean finished;
        try {
            finished = proc.waitFor(Math.max(5, timeoutSeconds), TimeUnit.SECONDS);
            if (!finished) {
                proc.destroyForcibly();
                throw new IOException("Xmind 处理超时（超过 " + timeoutSeconds + " 秒）");
            }
            outThread.join(3000);
            errThread.join(3000);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            proc.destroyForcibly();
            throw new IOException("Xmind 处理已中断");
        }

        String outText = stdout.toString().trim();
        if (outText.isEmpty()) {
            String errText = stderr.toString().trim();
            throw new IOException("Xmind 引擎未返回结果" + (errText.isEmpty() ? "" : "：" + errText));
        }

        // Take the last JSON line in case any library emitted a warning
        String jsonLine = outText;
        int nl = outText.lastIndexOf('\n');
        if (nl >= 0) {
            String tail = outText.substring(nl + 1).trim();
            if (tail.startsWith("{")) jsonLine = tail;
        }

        Object parsed;
        try {
            parsed = Json.read(jsonLine);
        } catch (Exception ex) {
            throw new IOException("解析 Xmind 引擎返回失败：" + ex.getMessage());
        }
        if (!(parsed instanceof Map)) {
            throw new IOException("Xmind 引擎返回格式异常");
        }
        Map<String, Object> resp = (Map<String, Object>) parsed;
        if (!Boolean.TRUE.equals(resp.get("ok"))) {
            String err = Objects.toString(resp.get("error"), "Xmind 操作失败");
            throw new IOException(err);
        }
        Object result = resp.get("result");
        return result instanceof Map ? (Map<String, Object>) result : new LinkedHashMap<>();
    }

    private static void readFully(InputStream in, StringBuilder sb) {
        try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            char[] buf = new char[4096];
            int n;
            while ((n = br.read(buf)) >= 0) {
                sb.append(buf, 0, n);
            }
        } catch (IOException ignored) {
        }
    }

    static Map<String, Object> ping() throws IOException {
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("action", "ping");
        return call(req, 15);
    }

    static Map<String, Object> inspect(Path xmindFile, Path previewHtml, boolean dark) throws IOException {
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("action", "inspect");
        req.put("path", xmindFile.toAbsolutePath().toString());
        if (previewHtml != null) req.put("previewHtmlPath", previewHtml.toAbsolutePath().toString());
        req.put("dark", dark);
        return call(req, 90);
    }

    static Map<String, Object> exportChecklist(Path xmindFile, List<String> priorities, boolean onlyExclam) throws IOException {
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("action", "export_checklist");
        req.put("path", xmindFile.toAbsolutePath().toString());
        if (priorities != null && !priorities.isEmpty()) req.put("priorities", priorities);
        req.put("onlyExclam", onlyExclam);
        return call(req, 60);
    }

    static Map<String, Object> exportNotes(Path xmindFile) throws IOException {
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("action", "export_notes");
        req.put("path", xmindFile.toAbsolutePath().toString());
        return call(req, 60);
    }

    static Map<String, Object> diffData(Path oldFile, Path newFile, String outputDir, boolean saveReport) throws IOException {
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("action", "diff_data");
        req.put("oldPath", oldFile.toAbsolutePath().toString());
        req.put("newPath", newFile.toAbsolutePath().toString());
        req.put("outputDir", outputDir == null ? "" : outputDir);
        req.put("saveReport", saveReport);
        return call(req, 60);
    }

    static Map<String, Object> listLibrary(Path dir) throws IOException {
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("action", "list_library");
        req.put("dir", dir.toAbsolutePath().toString());
        return call(req, 30);
    }

    static Map<String, Object> searchLibrary(Path dir, String query) throws IOException {
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("action", "search_library");
        req.put("dir", dir.toAbsolutePath().toString());
        req.put("query", query == null ? "" : query);
        req.put("maxHits", 200);
        return call(req, 120);
    }

    static Map<String, Object> runFeature(
            String feature,
            String path,
            String outputDir,
            boolean batchMode,
            boolean recursive,
            Map<String, Object> params) throws IOException {
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("action", "run_feature");
        req.put("feature", feature);
        if (path != null) req.put("path", path);
        req.put("outputDir", outputDir == null ? "" : outputDir);
        req.put("batchMode", batchMode);
        req.put("recursive", recursive);
        req.put("params", params == null ? Collections.emptyMap() : params);
        return call(req, 180);
    }
}
