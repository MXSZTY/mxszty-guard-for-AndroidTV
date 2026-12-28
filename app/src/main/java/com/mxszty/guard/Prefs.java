package com.mxszty.guard;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import java.util.ArrayList;
import java.util.List;

public final class Prefs {
    private static final String FILE = "mxszty_prefs";
    public static final String DEFAULT_API = "https://api.github.com";

    private static final String KEY_REPO = "repo";
    private static final String KEY_BRANCH = "branch";
    private static final String KEY_API = "api_base";
    private static final String KEY_TOKEN = "token";
    private static final String KEY_CUSTOM_MIRROR = "custom_mirror";
    private static final String KEY_MULTI_THREAD = "multi_thread";
    private static final String KEY_THREAD_COUNT = "thread_count";
    public static final int MIN_THREADS = 1;
    public static final int MAX_THREADS = 8;
    public static final int DEFAULT_THREADS = 4;

    private Prefs() {
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static String getRepo(Context c) {
        return sp(c).getString(KEY_REPO, "").trim();
    }

    public static String getBranch(Context c) {
        return sp(c).getString(KEY_BRANCH, "").trim();
    }

    public static String getApiBase(Context c) {
        String v = sp(c).getString(KEY_API, DEFAULT_API).trim();
        if (v.isEmpty()) {
            v = DEFAULT_API;
        }
        while (v.endsWith("/")) {
            v = v.substring(0, v.length() - 1);
        }
        return v;
    }

    public static String getToken(Context c) {
        return sp(c).getString(KEY_TOKEN, "").trim();
    }

    public static String getCustomMirror(Context c) {
        return sp(c).getString(KEY_CUSTOM_MIRROR, "").trim();
    }

    public static boolean isMultiThread(Context c) {
        return sp(c).getBoolean(KEY_MULTI_THREAD, true);
    }

    public static int getThreadCount(Context c) {
        int value = sp(c).getInt(KEY_THREAD_COUNT, DEFAULT_THREADS);
        if (value < MIN_THREADS) {
            value = MIN_THREADS;
        }
        if (value > MAX_THREADS) {
            value = MAX_THREADS;
        }
        return value;
    }

    public static String configSignature(Context c) {
        return getRepo(c) + "|" + getBranch(c) + "|" + getApiBase(c) + "|"
                + getToken(c) + "|" + getCustomMirror(c);
    }

    public static void save(Context c, RepoRef ref, String apiBase, String token,
                            String customMirror, boolean multiThread, int threadCount) {
        SharedPreferences.Editor e = sp(c).edit();
        e.putString(KEY_REPO, ref.owner + "/" + ref.repo);
        e.putString(KEY_BRANCH, ref.branch == null ? "" : ref.branch.trim());
        e.putString(KEY_API, apiBase == null || apiBase.trim().isEmpty()
                ? DEFAULT_API : apiBase.trim());
        e.putString(KEY_TOKEN, token == null ? "" : token.trim());
        e.putString(KEY_CUSTOM_MIRROR, customMirror == null ? "" : customMirror.trim());
        e.putBoolean(KEY_MULTI_THREAD, multiThread);
        if (threadCount < MIN_THREADS) {
            threadCount = MIN_THREADS;
        }
        if (threadCount > MAX_THREADS) {
            threadCount = MAX_THREADS;
        }
        e.putInt(KEY_THREAD_COUNT, threadCount);
        e.apply();
    }

    public static class RepoRef {
        public String owner;
        public String repo;
        public String branch;
    }

    private static boolean validPart(String s) {
        if (s == null || s.isEmpty()) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (!((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')
                    || (ch >= '0' && ch <= '9') || ch == '_' || ch == '.'
                    || ch == '-')) {
                return false;
            }
        }
        return true;
    }

    /**
     * Accepts owner/repo, https://github.com/owner/repo, a trailing .git,
     * and URLs containing /tree/<branch>. The explicit branch wins if supplied.
     */
    public static RepoRef parseRepo(String raw, String branchInput) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim();
        if (s.isEmpty()) {
            return null;
        }
        String branch = branchInput == null ? "" : branchInput.trim();

        if (s.startsWith("http://") || s.startsWith("https://")
                || s.startsWith("github.com/") || s.startsWith("www.github.com/")) {
            String url = s;
            if (s.startsWith("github.com/") || s.startsWith("www.github.com/")) {
                url = "https://" + s;
            }
            Uri uri;
            try {
                uri = Uri.parse(url);
            } catch (Exception e) {
                return null;
            }
            List<String> segs = uri.getPathSegments();
            if (segs == null || segs.size() < 2) {
                return null;
            }
            String owner = segs.get(0);
            String repo = segs.get(1);
            if (repo.endsWith(".git")) {
                repo = repo.substring(0, repo.length() - 4);
            }
            if (segs.size() >= 4 && "tree".equals(segs.get(2)) && branch.isEmpty()) {
                StringBuilder sb = new StringBuilder();
                for (int i = 3; i < segs.size(); i++) {
                    if (sb.length() > 0) {
                        sb.append('/');
                    }
                    sb.append(segs.get(i));
                }
                branch = sb.toString();
            }
            if (!validPart(owner) || !validPart(repo)) {
                return null;
            }
            RepoRef ref = new RepoRef();
            ref.owner = owner;
            ref.repo = repo;
            ref.branch = branch;
            return ref;
        }

        List<String> parts = new ArrayList<>();
        for (String p : s.split("/")) {
            if (!p.trim().isEmpty()) {
                parts.add(p.trim());
            }
        }
        if (parts.size() < 2) {
            return null;
        }
        String owner = parts.get(0);
        String repo = parts.get(1);
        if (repo.endsWith(".git")) {
            repo = repo.substring(0, repo.length() - 4);
        }
        if (!validPart(owner) || !validPart(repo)) {
            return null;
        }
        RepoRef ref = new RepoRef();
        ref.owner = owner;
        ref.repo = repo;
        ref.branch = branch;
        return ref;
    }
}
