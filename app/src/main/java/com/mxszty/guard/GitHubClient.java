package com.mxszty.guard;

import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class GitHubClient {
    /** 请求头中的客户端标识，版本号取自 BuildConfig，升级版本时无需改代码。 */
    static final String USER_AGENT = "MXSZTY-Maintenance/" + BuildConfig.VERSION_NAME;

    private GitHubClient() {
    }

    public static class ApiException extends IOException {
        public ApiException(String message) {
            super(message);
        }
    }

    private static String readAll(InputStream in) throws IOException {
        if (in == null) {
            return "";
        }
        try (InputStream input = in) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = input.read(buf)) != -1) {
                bos.write(buf, 0, n);
            }
            return bos.toString(StandardCharsets.UTF_8.name());
        }
    }

    private static class ApiResponse {
        int code;
        String body;
        String remaining;
    }

    private static ApiResponse httpGet(String apiBase, String pathAndQuery, String token)
            throws IOException {
        String base = apiBase == null ? Prefs.DEFAULT_API : apiBase.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(base + pathAndQuery).openConnection();
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(25000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", USER_AGENT + " (Android TV)");
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            conn.setRequestProperty("Accept-Encoding", "identity");
            conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
            if (token != null && !token.trim().isEmpty()) {
                conn.setRequestProperty("Authorization", "Bearer " + token.trim());
            }
            ApiResponse response = new ApiResponse();
            response.code = conn.getResponseCode();
            if (response.code >= 200 && response.code < 300) {
                response.body = readAll(conn.getInputStream());
            } else {
                response.body = readAll(conn.getErrorStream());
                response.remaining = conn.getHeaderField("X-RateLimit-Remaining");
            }
            return response;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    public static List<RepoItem> fetchContents(String apiBase, String owner, String repo,
                                               String path, String branch, String token)
            throws IOException {
        StringBuilder endpoint = new StringBuilder();
        endpoint.append("/repos/").append(Uri.encode(owner)).append('/')
                .append(Uri.encode(repo)).append("/contents");
        if (path != null && !path.isEmpty()) {
            endpoint.append('/').append(Uri.encode(path, "/"));
        }
        if (branch != null && !branch.isEmpty()) {
            endpoint.append("?ref=")
                    .append(URLEncoder.encode(branch, "UTF-8").replace("+", "%20"));
        }

        ApiResponse response = httpGet(apiBase, endpoint.toString(), token);
        if (response.code < 200 || response.code >= 300) {
            throw new ApiException(errorMessage(response.code, response.body, response.remaining));
        }
        List<RepoItem> items = new ArrayList<>();
        String trimmed = response.body == null ? "" : response.body.trim();
        if (trimmed.startsWith("[")) {
            try {
                JSONArray arr = new JSONArray(trimmed);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    RepoItem item = parseItem(o);
                    if (item != null) {
                        items.add(item);
                    }
                }
            } catch (JSONException e) {
                throw new IOException("GitHub 返回的数据无法解析", e);
            }
        } else if (trimmed.startsWith("{")) {
            try {
                RepoItem item = parseItem(new JSONObject(trimmed));
                if (item != null && item.type == RepoItem.TYPE_FILE) {
                    items.add(item);
                }
            } catch (JSONException e) {
                throw new IOException("GitHub 返回的数据无法解析", e);
            }
        }

        Collections.sort(items, (a, b) -> {
            if (a.type != b.type) {
                return a.type == RepoItem.TYPE_DIR ? -1 : 1;
            }
            String an = a.name == null ? "" : a.name;
            String bn = b.name == null ? "" : b.name;
            return an.compareToIgnoreCase(bn);
        });
        return items;
    }

    /**
     * Fetches the newest 30 releases and keeps those with downloadable assets.
     * Draft releases and releases without assets are skipped.
     */
    public static List<ReleaseItem> fetchReleases(String apiBase, String owner, String repo,
                                                   String token) throws IOException {
        String endpoint = "/repos/" + Uri.encode(owner) + "/" + Uri.encode(repo)
                + "/releases?per_page=30";
        ApiResponse response = httpGet(apiBase, endpoint, token);
        if (response.code < 200 || response.code >= 300) {
            throw new ApiException(errorMessage(response.code, response.body, response.remaining));
        }
        List<ReleaseItem> releases = new ArrayList<>();
        String trimmed = response.body == null ? "" : response.body.trim();
        if (trimmed.isEmpty()) {
            return releases;
        }
        try {
            JSONArray arr = new JSONArray(trimmed);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null || o.optBoolean("draft", false)) {
                    continue;
                }
                ReleaseItem release = new ReleaseItem();
                release.tagName = o.optString("tag_name", "");
                release.name = o.optString("name", "");
                release.publishedAt = o.optString("published_at", "");
                release.prerelease = o.optBoolean("prerelease", false);
                JSONArray assets = o.optJSONArray("assets");
                if (assets != null) {
                    for (int j = 0; j < assets.length(); j++) {
                        JSONObject a = assets.optJSONObject(j);
                        if (a == null) {
                            continue;
                        }
                        String name = a.optString("name", "");
                        String url = a.optString("browser_download_url", "");
                        if (name.isEmpty() || url.isEmpty()) {
                            continue;
                        }
                        RepoItem item = new RepoItem();
                        item.type = RepoItem.TYPE_FILE;
                        item.name = name;
                        item.path = name;
                        item.size = a.optLong("size", 0L);
                        item.downloadUrl = url;
                        release.assets.add(item);
                    }
                }
                if (!release.assets.isEmpty()) {
                    releases.add(release);
                }
            }
        } catch (JSONException e) {
            throw new IOException("GitHub Releases 数据无法解析", e);
        }
        return releases;
    }

    private static RepoItem parseItem(JSONObject o) {
        if (o == null) {
            return null;
        }
        String name = o.optString("name", "");
        if (name.isEmpty()) {
            return null;
        }
        RepoItem item = new RepoItem();
        item.name = name;
        item.path = o.optString("path", "");
        item.type = "dir".equalsIgnoreCase(o.optString("type", "file"))
                ? RepoItem.TYPE_DIR : RepoItem.TYPE_FILE;
        item.size = o.optLong("size", 0L);
        if (o.has("download_url") && !o.isNull("download_url")) {
            item.downloadUrl = o.optString("download_url", null);
        }
        return item;
    }

    private static String errorMessage(int code, String body, String remaining) {
        String apiMessage = null;
        if (body != null && !body.trim().isEmpty()) {
            try {
                JSONObject err = new JSONObject(body);
                apiMessage = err.optString("message", null);
            } catch (Exception ignored) {
            }
        }
        if (code == 401) {
            return "访问令牌无效或已过期";
        }
        if (code == 404) {
            return "仓库或目录不存在，请检查仓库地址、分支和路径";
        }
        if (code == 403 && "0".equals(remaining)) {
            return "GitHub API 请求次数已达上限，请稍后重试或在设置中填写 Token";
        }
        if (code == 403) {
            return "GitHub 拒绝访问" + (apiMessage == null ? "" : "：" + apiMessage);
        }
        if (code >= 500) {
            return "GitHub 服务器暂时不可用（HTTP " + code + "）";
        }
        return "GitHub API 返回 HTTP " + code + (apiMessage == null ? "" : "：" + apiMessage);
    }
}
