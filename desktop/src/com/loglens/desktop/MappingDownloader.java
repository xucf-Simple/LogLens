package com.loglens.desktop;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLConnection;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** Downloads user-provided R8/ProGuard mappings with size bounds, safe redirects, and stale-temp cleanup. */
final class MappingDownloader {
    static final long MAX_BYTES = 256L * 1024 * 1024;
    static final int MAX_REDIRECTS = 5;
    static final long STALE_TEMP_MS = 24L * 60 * 60 * 1000;

    private MappingDownloader() {}

    static Path directory() {
        return StoragePaths.mappings();
    }

    static Path download(String address, Path directory) throws IOException {
        return download(address, directory, MAX_BYTES);
    }

    static Path download(String address, Path directory, long maxBytes) throws IOException {
        URI current = parseHttpUri(address);
        Files.createDirectories(directory);
        cleanupStaleTempFiles(directory, System.currentTimeMillis() - STALE_TEMP_MS);
        Path temporary = Files.createTempFile(directory, ".loglens-mapping-", ".download");
        HttpURLConnection connection = null;
        try {
            URI finalUri = current;
            int status = -1;
            for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
                URLConnection opened = finalUri.toURL().openConnection();
                if (!(opened instanceof HttpURLConnection)) throw new IOException("不支持此下载协议。");
                connection = (HttpURLConnection) opened;
                connection.setConnectTimeout(20000);
                connection.setReadTimeout(60000);
                connection.setInstanceFollowRedirects(false);
                connection.setUseCaches(false);
                connection.setRequestProperty("Accept", "text/plain, application/octet-stream, */*");
                status = connection.getResponseCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    String location = connection.getHeaderField("Location");
                    connection.disconnect();
                    connection = null;
                    if (location == null || location.trim().isEmpty()) {
                        throw new IOException("重定向缺少目标地址（HTTP " + status + "）。");
                    }
                    if (hop == MAX_REDIRECTS) throw new IOException("重定向次数过多，已停止下载。");
                    URI next = finalUri.resolve(location.trim());
                    String nextScheme = next.getScheme();
                    if (nextScheme == null || !(nextScheme.equalsIgnoreCase("http") || nextScheme.equalsIgnoreCase("https"))) {
                        throw new IOException("重定向目标协议不受支持，已停止下载。");
                    }
                    if ("https".equalsIgnoreCase(finalUri.getScheme()) && "http".equalsIgnoreCase(nextScheme)) {
                        throw new IOException("拒绝从 HTTPS 降级重定向到 HTTP。");
                    }
                    if (next.getUserInfo() != null) {
                        throw new IOException("重定向目标不允许包含凭据信息。");
                    }
                    finalUri = next;
                    continue;
                }
                break;
            }
            if (status < 200 || status >= 300) throw new IOException("下载失败，服务器返回 HTTP " + status + "。");
            long declared = connection.getContentLengthLong();
            if (declared > maxBytes) {
                throw new IOException("映射文件体积超过上限（" + (maxBytes / (1024 * 1024)) + " MiB），已停止下载。");
            }

            long total = 0;
            try (InputStream input = connection.getInputStream(); OutputStream output = Files.newOutputStream(temporary)) {
                byte[] buffer = new byte[64 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    total += count;
                    if (total > maxBytes) {
                        throw new IOException("映射文件体积超过上限（" + Math.max(1, maxBytes / (1024 * 1024)) + " MiB），已停止下载。");
                    }
                    output.write(buffer, 0, count);
                }
            }
            if (total == 0) throw new IOException("下载得到的文件为空。");

            String fileName = fileName(finalUri);
            for (int suffix = 0; ; suffix++) {
                Path target = directory.resolve(suffix == 0 ? fileName : numbered(fileName, suffix));
                try {
                    return Files.move(temporary, target);
                } catch (FileAlreadyExistsException ignored) {
                    // Preserve older mappings and try a numbered name.
                }
            }
        } finally {
            if (connection != null) connection.disconnect();
            Files.deleteIfExists(temporary);
        }
    }

    static int cleanupStaleTempFiles(Path directory, long cutoffMillis) {
        int removed = 0;
        if (!Files.isDirectory(directory)) return 0;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory, ".loglens-mapping-*.download")) {
            for (Path candidate : stream) {
                try {
                    if (Files.isRegularFile(candidate) && Files.getLastModifiedTime(candidate).toMillis() <= cutoffMillis) {
                        if (Files.deleteIfExists(candidate)) removed++;
                    }
                } catch (IOException ignored) {}
            }
        } catch (IOException ignored) {}
        return removed;
    }

    private static URI parseHttpUri(String address) throws IOException {
        final URI uri;
        try {
            uri = URI.create(address.trim());
        } catch (IllegalArgumentException e) {
            throw new IOException("下载链接格式无效。", e);
        }
        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
            throw new IOException("仅支持 HTTP 或 HTTPS 下载链接。请填写映射文件的直接下载地址。");
        }
        if (uri.getHost() == null || uri.getHost().isEmpty()) {
            throw new IOException("下载链接缺少主机名。");
        }
        if (uri.getUserInfo() != null) {
            throw new IOException("下载链接不允许包含用户名或密码。");
        }
        return uri;
    }

    private static String fileName(URI uri) {
        String path = uri.getPath();
        String name = path == null || path.isEmpty() ? "" : new File(path).getName();
        name = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        while (name.endsWith(".") || name.endsWith(" ")) name = name.substring(0, name.length() - 1);
        if (name.isEmpty() || name.equals(".") || name.equals("..")) name = "mapping.txt";
        String lower = name.toLowerCase(Locale.ROOT);
        if (!(lower.endsWith(".txt") || lower.endsWith(".map") || lower.endsWith(".pgmap"))) name += ".txt";
        return name;
    }

    private static String numbered(String fileName, int suffix) {
        int dot = fileName.lastIndexOf('.');
        if (dot <= 0) return fileName + " (" + suffix + ")";
        return fileName.substring(0, dot) + " (" + suffix + ")" + fileName.substring(dot);
    }
}
