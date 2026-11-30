package com.loglens.desktop;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLConnection;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;

/** Downloads user-provided R8/ProGuard mappings without replacing existing files. */
final class MappingDownloader {
    private MappingDownloader() {}

    static Path directory() {
        return StoragePaths.mappings();
    }

    static Path download(String address, Path directory) throws IOException {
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
        Files.createDirectories(directory);
        Path temporary = Files.createTempFile(directory, ".loglens-mapping-", ".download");
        HttpURLConnection connection = null;
        try {
            URLConnection opened = uri.toURL().openConnection();
            if (!(opened instanceof HttpURLConnection)) throw new IOException("不支持此下载协议。");
            connection = (HttpURLConnection) opened;
            connection.setConnectTimeout(20000);
            connection.setReadTimeout(60000);
            connection.setInstanceFollowRedirects(true);
            connection.setUseCaches(false);
            connection.setRequestProperty("Accept", "text/plain, application/octet-stream, */*");
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) throw new IOException("下载失败，服务器返回 HTTP " + status + "。");

            try (InputStream input = connection.getInputStream(); OutputStream output = Files.newOutputStream(temporary)) {
                byte[] buffer = new byte[64 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            }
            if (Files.size(temporary) == 0) throw new IOException("下载得到的文件为空。");

            String fileName = fileName(uri);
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

    private static String fileName(URI uri) throws IOException {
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
