package com.mxszty.guard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

public class MainActivity extends Activity {
    private static final String[][] MIRROR_PRESETS = new String[][]{
            {"ghproxy.net 镜像", "https://ghproxy.net/"},
            {"gh-proxy.com 镜像", "https://gh-proxy.com/"},
            {"ghfast.top 镜像", "https://ghfast.top/"},
            {"ghproxy.io 镜像", "https://ghproxy.io/"},
            {"gh-proxy.org 镜像", "https://gh-proxy.org/"}
    };
    private static final int MODE_REPO = 0;
    private static final int MODE_RELEASES = 1;
    private static final int MODE_RELEASE_FILES = 2;
    private static final long MULTI_MIN_BYTES = 256L * 1024L;
    private static final long MULTI_MIN_SEGMENT = 128L * 1024L;
    private static final String PENDING_PREFS = "pending_install";
    private static final String KEY_PENDING_PACKAGE = "package";
    private static final String KEY_PENDING_VERSION = "version_code";
    private static final String KEY_PENDING_FILE = "file";
    private static final String KEY_PENDING_BEFORE_TIME = "before_update_time";
    private static final String KEY_PENDING_REQUEST_TIME = "request_time";
    private static final long CACHE_RETENTION_MS = 7L * 24L * 60L * 60L * 1000L;

    private ListView listItems;
    private RepoAdapter adapter;
    private final List<RepoItem> items = new ArrayList<>();
    private final List<ReleaseItem> releases = new ArrayList<>();
    private TextView tvRepo;
    private TextView tvBranch;
    private TextView tvPath;
    private TextView btnBack;
    private TextView btnMode;
    private TextView btnRefresh;
    private TextView btnSettings;
    private TextView tvDownload;
    private TextView btnCancel;
    private TextView footerHint;
    private TextView tvEmptyTitle;
    private TextView tvEmptyHint;
    private TextView emptyAction;
    private ImageView ivEmptyIcon;
    private ProgressBar downloadProgress;
    private ProgressBar loadingSpinner;
    private LinearLayout downloadPanel;
    private LinearLayout emptyState;

    private Handler uiHandler;
    private ExecutorService apiExecutor;
    private ExecutorService downloadExecutor;

    private String currentPath = "";
    private int mode = MODE_RELEASES;
    private String selectedReleaseTag;
    private String activeConfigSignature;
    private int selectedIndex = 0;
    private int apiSeq = 0;
    private volatile boolean isDownloading = false;
    private volatile boolean downloadCancelled = false;
    private volatile HttpURLConnection downloadConnection;
    private final List<HttpURLConnection> activeConnections =
            Collections.synchronizedList(new ArrayList<>());
    private volatile int downloadThreadsUsed = 1;
    private File pendingInstallFile;
    private BroadcastReceiver packageInstallReceiver;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        uiHandler = new Handler(Looper.getMainLooper());
        apiExecutor = Executors.newSingleThreadExecutor();
        downloadExecutor = Executors.newSingleThreadExecutor();

        listItems = findViewById(R.id.listItems);
        tvRepo = findViewById(R.id.tvRepo);
        tvBranch = findViewById(R.id.tvBranch);
        tvPath = findViewById(R.id.tvPath);
        btnBack = findViewById(R.id.btnBack);
        btnMode = findViewById(R.id.btnMode);
        btnRefresh = findViewById(R.id.btnRefresh);
        btnSettings = findViewById(R.id.btnSettings);
        tvDownload = findViewById(R.id.tvDownload);
        btnCancel = findViewById(R.id.btnCancel);
        footerHint = findViewById(R.id.footerHint);
        tvEmptyTitle = findViewById(R.id.tvEmptyTitle);
        tvEmptyHint = findViewById(R.id.tvEmptyHint);
        emptyAction = findViewById(R.id.emptyAction);
        ivEmptyIcon = findViewById(R.id.ivEmptyIcon);
        downloadProgress = findViewById(R.id.downloadProgress);
        loadingSpinner = findViewById(R.id.loadingSpinner);
        downloadPanel = findViewById(R.id.downloadPanel);
        emptyState = findViewById(R.id.emptyState);

        adapter = new RepoAdapter(this, items, selectedIndex);
        listItems.setAdapter(adapter);
        registerInstallReceiver();
        setupListeners();
    }

    private void setupListeners() {
        View.OnClickListener topClick = v -> {
            if (v == btnBack) {
                navigateUp();
            } else if (v == btnMode) {
                toggleMode();
            } else if (v == btnRefresh) {
                refreshCurrentMode();
            } else if (v == btnSettings) {
                openSettings();
            } else if (v == btnCancel) {
                cancelDownload();
            }
        };
        btnBack.setOnClickListener(topClick);
        btnMode.setOnClickListener(topClick);
        btnRefresh.setOnClickListener(topClick);
        btnSettings.setOnClickListener(topClick);
        btnCancel.setOnClickListener(topClick);

        View.OnKeyListener downToContent = (v, keyCode, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN
                    && keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                return focusContent();
            }
            return false;
        };
        btnBack.setOnKeyListener(downToContent);
        btnMode.setOnKeyListener(downToContent);
        btnRefresh.setOnKeyListener(downToContent);
        btnSettings.setOnKeyListener(downToContent);

        listItems.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= items.size()) {
                return;
            }
            RepoItem item = items.get(position);
            if (item.type == RepoItem.TYPE_RELEASE) {
                if (isDownloading) {
                    toast("已有下载任务正在进行");
                    return;
                }
                ReleaseItem release = findRelease(item.path);
                if (release != null) {
                    showReleaseAssets(release);
                } else {
                    toast("Release 已不存在，请刷新");
                    loadReleases(false);
                }
            } else if (item.type == RepoItem.TYPE_UP) {
                navigateUp();
            } else if (item.type == RepoItem.TYPE_DIR) {
                if (isDownloading) {
                    toast("已有下载任务正在进行");
                    return;
                }
                currentPath = item.path == null ? "" : item.path;
                loadDirectory();
            } else if (item.isApk()) {
                if (isDownloading) {
                    toast("已有下载任务正在进行");
                } else if (item.downloadUrl == null || item.downloadUrl.trim().isEmpty()) {
                    toast("该文件没有可用的下载链接");
                } else {
                    chooseDownloadSource(item);
                }
            } else {
                toast("仅 .apk 文件支持下载安装");
            }
        });
        listItems.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                selectedIndex = position;
                adapter.setSelectedIndex(position);
                adapter.notifyDataSetChanged();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        listItems.setOnFocusChangeListener((v, hasFocus) -> {
            adapter.setListFocused(hasFocus);
            adapter.notifyDataSetChanged();
        });
        listItems.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN
                    && keyCode == KeyEvent.KEYCODE_DPAD_UP
                    && listItems.getSelectedItemPosition() <= 0) {
                btnRefresh.requestFocus();
                return true;
            }
            return false;
        });
    }

    private boolean focusContent() {
        if (listItems.isShown()) {
            return listItems.requestFocus();
        }
        if (emptyAction.isShown()) {
            return emptyAction.requestFocus();
        }
        if (downloadPanel.isShown() && btnCancel.isShown()) {
            return btnCancel.requestFocus();
        }
        return false;
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private void openSettings() {
        startActivity(new Intent(this, SettingsActivity.class));
    }

    private void updateModeButton() {
        if (btnMode == null) {
            return;
        }
        btnMode.setText(mode == MODE_REPO
                ? R.string.btn_release : R.string.btn_repository);
    }

    private void toggleMode() {
        if (mode == MODE_REPO) {
            mode = MODE_RELEASES;
            currentPath = "";
            selectedReleaseTag = null;
            releases.clear();
            loadReleases(false);
        } else {
            mode = MODE_REPO;
            currentPath = "";
            selectedReleaseTag = null;
            loadDirectory();
        }
    }

    private void refreshCurrentMode() {
        if (mode == MODE_REPO) {
            loadDirectory();
        } else {
            loadReleases(mode == MODE_RELEASE_FILES);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!isDownloading) {
            cleanupDownloadCache(true);
        }
        String sig = Prefs.configSignature(this);
        if (!sig.equals(activeConfigSignature)) {
            activeConfigSignature = sig;
            // 每次进入应用或更换仓库配置后，默认展示 Release 列表。
            mode = MODE_RELEASES;
            currentPath = "";
            selectedReleaseTag = null;
            releases.clear();
            loadReleases(false);
        }
        if (pendingInstallFile != null && canInstallPackages()) {
            File file = pendingInstallFile;
            pendingInstallFile = null;
            installApk(file);
        } else if (pendingInstallFile != null) {
            // 用户去了权限设置但没有授权，清理这次下载的安装包，避免残留。
            deleteQuietly(pendingInstallFile);
            pendingInstallFile = null;
            toast("未授予安装权限，已清理安装包");
        }
    }

    private void loadDirectory() {
        int seq = ++apiSeq;
        footerHint.setText(R.string.footer_hint);
        final Prefs.RepoRef ref = Prefs.parseRepo(Prefs.getRepo(this), Prefs.getBranch(this));
        if (ref == null) {
            mode = MODE_REPO;
            items.clear();
            adapter.notifyDataSetChanged();
            tvRepo.setText(R.string.repo_unset);
            tvBranch.setText("");
            tvBranch.setVisibility(View.GONE);
            tvPath.setText(R.string.path_root);
            btnBack.setVisibility(View.GONE);
            btnMode.setVisibility(View.GONE);
            showEmpty(getString(R.string.welcome_title), getString(R.string.welcome_hint),
                    getString(R.string.btn_open_settings), v -> openSettings(), false);
            return;
        }

        tvRepo.setText(getString(R.string.repo_full, ref.owner, ref.repo));
        tvBranch.setVisibility(View.VISIBLE);
        tvBranch.setText(ref.branch.isEmpty()
                ? getString(R.string.branch_default) : getString(R.string.path_branch, ref.branch));
        btnMode.setVisibility(View.VISIBLE);
        updateModeButton();
        tvPath.setText(getString(R.string.path_format,
                currentPath.isEmpty() ? "/" : "/" + currentPath));
        btnBack.setVisibility(currentPath.isEmpty() ? View.GONE : View.VISIBLE);
        showEmpty(getString(R.string.loading_title), getString(R.string.loading_hint),
                null, null, true);

        final String apiBase = Prefs.getApiBase(this);
        final String token = Prefs.getToken(this);
        final String path = currentPath;
        apiExecutor.execute(() -> {
            try {
                final List<RepoItem> result = GitHubClient.fetchContents(
                        apiBase, ref.owner, ref.repo, path, ref.branch, token);
                uiHandler.post(() -> {
                    if (isFinishing() || isDestroyed() || seq != apiSeq) {
                        return;
                    }
                    onDirectoryLoaded(result);
                });
            } catch (final Exception e) {
                uiHandler.post(() -> {
                    if (isFinishing() || isDestroyed() || seq != apiSeq) {
                        return;
                    }
                    onDirectoryError(friendlyError(e));
                });
            }
        });
    }

    private void onDirectoryLoaded(List<RepoItem> result) {
        items.clear();
        if (!currentPath.isEmpty()) {
            items.add(RepoItem.up());
        }
        items.addAll(result);
        if (result.isEmpty()) {
            adapter.notifyDataSetChanged();
            String action = currentPath.isEmpty()
                    ? getString(R.string.btn_refresh) : getString(R.string.btn_parent_dir);
            showEmpty(getString(R.string.empty_dir_title), getString(R.string.empty_dir_hint),
                    action, v -> {
                        if (currentPath.isEmpty()) {
                            loadDirectory();
                        } else {
                            navigateUp();
                        }
                    }, false);
            return;
        }

        showList();
        final int selection = (!currentPath.isEmpty() && items.size() > 1) ? 1 : 0;
        selectedIndex = selection;
        adapter.setSelectedIndex(selection);
        adapter.notifyDataSetChanged();
        listItems.setSelection(selection);
        listItems.post(() -> {
            if (!isFinishing() && !isDestroyed() && listItems.isShown()) {
                listItems.requestFocus();
                listItems.setSelection(selection);
            }
        });
    }

    private void onDirectoryError(String message) {
        items.clear();
        adapter.notifyDataSetChanged();
        showEmpty(getString(R.string.error_title), message, getString(R.string.btn_retry),
                v -> loadDirectory(), false);
    }

    private ReleaseItem findRelease(String tag) {
        if (tag == null) {
            return null;
        }
        for (ReleaseItem release : releases) {
            if (tag.equals(release.tagName)) {
                return release;
            }
        }
        return null;
    }

    private void loadReleases(final boolean keepSelected) {
        final int seq = ++apiSeq;
        footerHint.setText(R.string.footer_hint);
        final Prefs.RepoRef ref = Prefs.parseRepo(Prefs.getRepo(this), Prefs.getBranch(this));
        if (ref == null) {
            mode = MODE_REPO;
            currentPath = "";
            selectedReleaseTag = null;
            loadDirectory();
            return;
        }
        tvRepo.setText(getString(R.string.repo_full, ref.owner, ref.repo));
        tvBranch.setVisibility(View.VISIBLE);
        tvBranch.setText(ref.branch.isEmpty()
                ? getString(R.string.branch_default) : getString(R.string.path_branch, ref.branch));
        btnMode.setVisibility(View.VISIBLE);
        updateModeButton();
        if (mode == MODE_RELEASE_FILES) {
            btnBack.setVisibility(View.VISIBLE);
            tvPath.setText(getString(R.string.path_release_child,
                    selectedReleaseTag == null ? "" : selectedReleaseTag));
        } else {
            btnBack.setVisibility(View.GONE);
            tvPath.setText(R.string.path_release);
        }
        showEmpty(getString(R.string.release_loading_title),
                getString(R.string.release_loading_hint), null, null, true);

        final String apiBase = Prefs.getApiBase(this);
        final String token = Prefs.getToken(this);
        apiExecutor.execute(() -> {
            try {
                final List<ReleaseItem> result = GitHubClient.fetchReleases(
                        apiBase, ref.owner, ref.repo, token);
                uiHandler.post(() -> {
                    if (isFinishing() || isDestroyed() || seq != apiSeq) {
                        return;
                    }
                    onReleasesLoaded(result, keepSelected);
                });
            } catch (final Exception e) {
                uiHandler.post(() -> {
                    if (isFinishing() || isDestroyed() || seq != apiSeq) {
                        return;
                    }
                    onReleaseError(friendlyError(e));
                });
            }
        });
    }

    private void onReleasesLoaded(List<ReleaseItem> result, boolean keepSelected) {
        releases.clear();
        releases.addAll(result);
        if (keepSelected && mode == MODE_RELEASE_FILES) {
            ReleaseItem release = findRelease(selectedReleaseTag);
            if (release != null) {
                showReleaseAssets(release);
                return;
            }
            showEmpty(getString(R.string.release_missing_title),
                    getString(R.string.release_missing_hint),
                    getString(R.string.btn_parent_dir),
                    v -> goBackToReleaseList(), false);
            return;
        }
        showReleaseList();
    }

    private void onReleaseError(String message) {
        items.clear();
        adapter.notifyDataSetChanged();
        showEmpty(getString(R.string.error_title), message, getString(R.string.btn_retry),
                v -> loadReleases(mode == MODE_RELEASE_FILES), false);
    }

    private void showReleaseList() {
        mode = MODE_RELEASES;
        selectedReleaseTag = null;
        btnBack.setVisibility(View.GONE);
        btnMode.setVisibility(View.VISIBLE);
        updateModeButton();
        tvPath.setText(R.string.path_release);
        items.clear();
        for (ReleaseItem release : releases) {
            RepoItem item = new RepoItem();
            item.type = RepoItem.TYPE_RELEASE;
            item.name = release.displayName();
            item.path = release.tagName;
            item.subtitle = "Release · " + release.tagName
                    + (release.prerelease ? " · 预发布" : "")
                    + " · " + release.assets.size() + " 个文件";
            items.add(item);
        }
        if (releases.isEmpty()) {
            adapter.notifyDataSetChanged();
            showEmpty(getString(R.string.release_empty_title),
                    getString(R.string.release_empty_hint),
                    getString(R.string.btn_refresh),
                    v -> loadReleases(false), false);
            return;
        }
        showList();
        final int selection = 0;
        selectedIndex = selection;
        adapter.setSelectedIndex(selection);
        adapter.notifyDataSetChanged();
        listItems.setSelection(selection);
        listItems.post(() -> {
            if (!isFinishing() && !isDestroyed() && listItems.isShown()) {
                listItems.requestFocus();
                listItems.setSelection(selection);
            }
        });
    }

    private void showReleaseAssets(ReleaseItem release) {
        mode = MODE_RELEASE_FILES;
        selectedReleaseTag = release.tagName;
        btnBack.setVisibility(View.VISIBLE);
        btnMode.setVisibility(View.VISIBLE);
        updateModeButton();
        tvPath.setText(getString(R.string.path_release_child, release.tagName));
        items.clear();
        items.add(RepoItem.up());
        items.addAll(release.assets);
        if (release.assets.isEmpty()) {
            adapter.notifyDataSetChanged();
            showEmpty(getString(R.string.empty_dir_title), getString(R.string.empty_dir_hint),
                    getString(R.string.btn_parent_dir), v -> goBackToReleaseList(), false);
            return;
        }
        showList();
        final int selection = 1;
        selectedIndex = selection;
        adapter.setSelectedIndex(selection);
        adapter.notifyDataSetChanged();
        listItems.setSelection(selection);
        listItems.post(() -> {
            if (!isFinishing() && !isDestroyed() && listItems.isShown()) {
                listItems.requestFocus();
                listItems.setSelection(selection);
            }
        });
    }

    private void goBackToReleaseList() {
        mode = MODE_RELEASES;
        selectedReleaseTag = null;
        if (releases.isEmpty()) {
            loadReleases(false);
        } else {
            showReleaseList();
        }
    }

    private void showList() {
        emptyState.setVisibility(View.GONE);
        listItems.setVisibility(View.VISIBLE);
    }

    private void showEmpty(String title, String hint, String actionText,
                           final View.OnClickListener action, boolean spinner) {
        listItems.setVisibility(View.GONE);
        emptyState.setVisibility(View.VISIBLE);
        loadingSpinner.setVisibility(spinner ? View.VISIBLE : View.GONE);
        ivEmptyIcon.setVisibility(spinner ? View.GONE : View.VISIBLE);
        tvEmptyTitle.setText(title);
        tvEmptyHint.setText(hint);
        final View focusTarget;
        if (actionText != null && action != null) {
            emptyAction.setVisibility(View.VISIBLE);
            emptyAction.setText(actionText);
            emptyAction.setOnClickListener(action);
            focusTarget = emptyAction;
        } else {
            emptyAction.setVisibility(View.GONE);
            emptyAction.setOnClickListener(null);
            focusTarget = btnRefresh;
        }
        focusTarget.post(() -> {
            if (!isFinishing() && !isDestroyed() && focusTarget.isShown()) {
                focusTarget.requestFocus();
            }
        });
    }

    private void navigateUp() {
        if (mode == MODE_RELEASE_FILES) {
            goBackToReleaseList();
            return;
        }
        if (mode == MODE_RELEASES) {
            mode = MODE_REPO;
            currentPath = "";
            selectedReleaseTag = null;
            loadDirectory();
            return;
        }
        if (currentPath.isEmpty()) {
            return;
        }
        int slash = currentPath.lastIndexOf('/');
        currentPath = slash >= 0 ? currentPath.substring(0, slash) : "";
        loadDirectory();
    }

    @Override
    public void onBackPressed() {
        if (isDownloading) {
            cancelDownload();
            return;
        }
        if (mode == MODE_RELEASE_FILES) {
            goBackToReleaseList();
            return;
        }
        if (mode == MODE_RELEASES) {
            mode = MODE_REPO;
            currentPath = "";
            selectedReleaseTag = null;
            loadDirectory();
            return;
        }
        if (!currentPath.isEmpty()) {
            navigateUp();
            return;
        }
        super.onBackPressed();
    }

    private String friendlyError(Throwable e) {
        if (e instanceof GitHubClient.ApiException) {
            return e.getMessage();
        }
        if (e instanceof SocketTimeoutException) {
            return "网络连接超时，请检查网络后重试";
        }
        if (e instanceof UnknownHostException) {
            return "无法解析域名，请检查网络或 API 地址";
        }
        if (e instanceof IOException) {
            String m = e.getMessage();
            return m == null || m.isEmpty() ? "网络请求失败" : "网络请求失败：" + m;
        }
        return "加载失败：" + e.getClass().getSimpleName();
    }

    private boolean isGithubDownloadUrl(String url) {
        try {
            String host = new URL(url).getHost().toLowerCase(Locale.US);
            return host.equals("github.com") || host.endsWith(".github.com")
                    || host.equals("githubusercontent.com")
                    || host.endsWith(".githubusercontent.com");
        } catch (Exception e) {
            return false;
        }
    }

    private List<DownloadSource> buildSources(RepoItem item) {
        List<DownloadSource> list = new ArrayList<>();
        String original = item.downloadUrl.trim();
        list.add(new DownloadSource("GitHub 原链接（直连）", original));
        if (isGithubDownloadUrl(original)) {
            for (String[] preset : MIRROR_PRESETS) {
                list.add(new DownloadSource(preset[0], preset[1] + original));
            }
            String custom = Prefs.getCustomMirror(this);
            if (!custom.isEmpty()
                    && (custom.startsWith("https://") || custom.startsWith("http://"))) {
                if (!custom.endsWith("/")) {
                    custom = custom + "/";
                }
                list.add(new DownloadSource("自定义镜像", custom + original));
            }
        }
        return list;
    }

    private void chooseDownloadSource(final RepoItem item) {
        final List<DownloadSource> sources = buildSources(item);
        if (sources.isEmpty()) {
            toast("没有可用的下载线路");
            return;
        }
        String[] labels = new String[sources.size()];
        for (int i = 0; i < sources.size(); i++) {
            labels[i] = sources.get(i).name;
        }
        final int checked = sources.size() > 1 ? 1 : 0;
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.source_dialog_title)
                .setSingleChoiceItems(labels, checked, null)
                .setNegativeButton(R.string.source_dialog_cancel, null)
                .create();
        dialog.show();
        final AlertDialog shown = dialog;
        final ListView list = dialog.getListView();
        if (list != null) {
            list.setSelection(checked);
            list.requestFocus();
            list.setOnItemClickListener((parent, view, position, id) -> {
                shown.dismiss();
                if (position >= 0 && position < sources.size()) {
                    startDownload(item, sources.get(position));
                }
            });
        }
    }

    private String safeFileName(String name) {
        if (name == null || name.trim().isEmpty()) {
            return "download.apk";
        }
        return name.replaceAll("[\\\\/:*?\"<>|]", "_");
    }

    private boolean isZipFile(File file) {
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] magic = new byte[2];
            int n = in.read(magic);
            return n == 2 && magic[0] == 'P' && magic[1] == 'K';
        } catch (IOException e) {
            return false;
        }
    }

    private File downloadsDir() {
        return new File(getFilesDir(), "downloads");
    }

    private static void deleteQuietly(File file) {
        if (file != null && file.exists()) {
            file.delete();
        }
    }

    private SharedPreferences pendingInstallPrefs() {
        return getSharedPreferences(PENDING_PREFS, MODE_PRIVATE);
    }

    private void clearPendingInstall() {
        pendingInstallPrefs().edit().clear().commit();
    }

    /**
     * 记录即将交给系统安装器的 APK 信息，安装完成后据此删除缓存；进程在安装期间
     * 被回收时记录仍保留，下次启动也能继续完成清理。
     */
    private void rememberPendingInstall(File file) {
        PackageInfo archive = getPackageManager().getPackageArchiveInfo(
                file.getAbsolutePath(), 0);
        if (archive == null || archive.packageName == null) {
            clearPendingInstall();
            return;
        }
        long beforeUpdateTime = -1L;
        try {
            beforeUpdateTime = getPackageManager()
                    .getPackageInfo(archive.packageName, 0).lastUpdateTime;
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        pendingInstallPrefs().edit()
                .putString(KEY_PENDING_PACKAGE, archive.packageName)
                .putInt(KEY_PENDING_VERSION, archive.versionCode)
                .putString(KEY_PENDING_FILE, file.getName())
                .putLong(KEY_PENDING_BEFORE_TIME, beforeUpdateTime)
                .putLong(KEY_PENDING_REQUEST_TIME, System.currentTimeMillis())
                .commit();
    }

    /**
     * 若待安装 APK 对应版本已成功安装（新安装或覆盖安装会刷新 lastUpdateTime），
     * 立即删除 APK 并清除记录。返回 true 表示已经处理完毕。
     */
    private boolean finishPendingInstallIfInstalled(boolean announce) {
        SharedPreferences sp = pendingInstallPrefs();
        String pkg = sp.getString(KEY_PENDING_PACKAGE, "");
        String name = sp.getString(KEY_PENDING_FILE, "");
        if (pkg.isEmpty() || name.isEmpty()) {
            if (!pkg.isEmpty() || !name.isEmpty()) {
                sp.edit().clear().commit();
            }
            return false;
        }
        File file = new File(downloadsDir(), name);
        int expectedVersion = sp.getInt(KEY_PENDING_VERSION, -1);
        long beforeTime = sp.getLong(KEY_PENDING_BEFORE_TIME, -1L);
        try {
            PackageInfo installed = getPackageManager().getPackageInfo(pkg, 0);
            if (installed.versionCode == expectedVersion
                    && (beforeTime < 0L || installed.lastUpdateTime != beforeTime)) {
                deleteQuietly(file);
                if (!file.exists()) {
                    sp.edit().clear().commit();
                    if (announce) {
                        footerHint.setText(R.string.install_cache_cleared);
                    }
                    return true;
                }
            }
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        if (!file.exists()) {
            sp.edit().clear().commit();
        }
        return false;
    }

    private void registerInstallReceiver() {
        packageInstallReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (!pendingInstallPrefs().getString(KEY_PENDING_PACKAGE, "").isEmpty()) {
                    finishPendingInstallIfInstalled(true);
                }
            }
        };
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_PACKAGE_ADDED);
        filter.addAction(Intent.ACTION_PACKAGE_REPLACED);
        filter.addDataScheme("package");
        registerReceiver(packageInstallReceiver, filter);
    }

    /**
     * 清理下载缓存，仅在当前没有下载任务时调用：
     * - 未完成的 .part / .tmp 立即删除；
     * - 待安装 APK 保留到安装完成，安装成功后由广播或 onResume 删除；
     * - 其余 APK 若对应版本已经安装，或残留超过 7 天，直接删除。
     */
    private void cleanupDownloadCache(boolean announce) {
        if (isDownloading) {
            return;
        }
        File dir = downloadsDir();
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File f : files) {
            if (!f.isFile()) {
                continue;
            }
            String n = f.getName();
            if (n.endsWith(".part") || n.endsWith(".tmp")) {
                deleteQuietly(f);
            }
        }

        SharedPreferences sp = pendingInstallPrefs();
        if (!sp.getString(KEY_PENDING_PACKAGE, "").isEmpty()) {
            boolean handled = finishPendingInstallIfInstalled(announce);
            if (!handled) {
                String pendingFile = sp.getString(KEY_PENDING_FILE, "");
                File pf = new File(dir, pendingFile);
                long requestTime = sp.getLong(KEY_PENDING_REQUEST_TIME, 0L);
                boolean expired = requestTime > 0L
                        && System.currentTimeMillis() - requestTime > CACHE_RETENTION_MS;
                if (!pf.exists() || expired) {
                    deleteQuietly(pf);
                    clearPendingInstall();
                }
            }
        }

        String pendingName = pendingInstallPrefs().getString(KEY_PENDING_FILE, "");
        String memoryPending = pendingInstallFile == null ? "" : pendingInstallFile.getName();
        long now = System.currentTimeMillis();
        for (File f : files) {
            if (!f.isFile()) {
                continue;
            }
            String n = f.getName();
            if (n.endsWith(".part") || n.endsWith(".tmp")) {
                continue;
            }
            if (n.equals(pendingName) || n.equals(memoryPending)) {
                continue;
            }
            boolean installed = false;
            if (n.toLowerCase(Locale.US).endsWith(".apk")) {
                PackageInfo archive = getPackageManager().getPackageArchiveInfo(
                        f.getAbsolutePath(), 0);
                if (archive != null) {
                    try {
                        PackageInfo installedInfo = getPackageManager()
                                .getPackageInfo(archive.packageName, 0);
                        installed = installedInfo.versionCode == archive.versionCode;
                    } catch (PackageManager.NameNotFoundException ignored) {
                    }
                }
            }
            if (installed || now - f.lastModified() > CACHE_RETENTION_MS) {
                deleteQuietly(f);
            }
        }
    }

    private HttpURLConnection openDownloadConnection(String url, String range)
            throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setInstanceFollowRedirects(true);
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(30000);
        conn.setRequestProperty("User-Agent", GitHubClient.USER_AGENT);
        conn.setRequestProperty("Accept-Encoding", "identity");
        if (range != null && !range.isEmpty()) {
            conn.setRequestProperty("Range", "bytes=" + range);
        }
        return conn;
    }

    private void registerConnection(HttpURLConnection conn) {
        if (conn != null) {
            activeConnections.add(conn);
        }
    }

    private void unregisterConnection(HttpURLConnection conn) {
        if (conn != null) {
            activeConnections.remove(conn);
        }
    }

    private void disconnectActiveConnections() {
        List<HttpURLConnection> snapshot;
        synchronized (activeConnections) {
            snapshot = new ArrayList<>(activeConnections);
            activeConnections.clear();
        }
        for (HttpURLConnection conn : snapshot) {
            try {
                conn.disconnect();
            } catch (Exception ignored) {
            }
        }
    }

    private static long parseContentRangeTotal(String header) {
        if (header == null) {
            return -1;
        }
        int slash = header.lastIndexOf('/');
        if (slash < 0) {
            return -1;
        }
        String value = header.substring(slash + 1).trim();
        if ("*".equals(value)) {
            return -1;
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static long parseContentRangeStart(String header) {
        if (header == null) {
            return -1;
        }
        int space = header.indexOf(' ');
        int dash = header.indexOf('-', space + 1);
        if (space < 0 || dash < 0) {
            return -1;
        }
        try {
            return Long.parseLong(header.substring(space + 1, dash).trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private void movePartToFinal(File partFile, File finalFile) throws IOException {
        if (finalFile.exists()) {
            finalFile.delete();
        }
        if (partFile.renameTo(finalFile)) {
            return;
        }
        try (FileOutputStream out = new FileOutputStream(finalFile);
             FileInputStream fis = new FileInputStream(partFile)) {
            byte[] copy = new byte[64 * 1024];
            int c;
            while ((c = fis.read(copy)) != -1) {
                out.write(copy, 0, c);
            }
            out.flush();
        }
        partFile.delete();
    }

    /**
     * Downloads with parallel HTTP Range requests. Returns -1 when the server or
     * file is not suitable for parallel download, so the caller can fall back
     * to the normal single-connection download. Throws on real failures/cancel.
     */
    private long downloadMultiThread(final String url, final File partFile,
                                     final String sourceName, final String fileName,
                                     final int requestedThreads) throws IOException {
        HttpURLConnection probe = null;
        final long totalSize;
        final int workerCount;
        try {
            probe = openDownloadConnection(url, "0-0");
            downloadConnection = probe;
            int code = probe.getResponseCode();
            if (code == 200) {
                return -1;
            }
            if (code != 206) {
                throw new IOException("HTTP " + code);
            }
            long total = parseContentRangeTotal(probe.getHeaderField("Content-Range"));
            if (total < MULTI_MIN_BYTES) {
                return -1;
            }
            int cap = (int) Math.min(Integer.MAX_VALUE, total / MULTI_MIN_SEGMENT);
            int workers = Math.min(requestedThreads, cap);
            if (workers <= 1) {
                return -1;
            }
            totalSize = total;
            workerCount = workers;
        } finally {
            if (downloadConnection == probe) {
                downloadConnection = null;
            }
            if (probe != null) {
                probe.disconnect();
            }
        }

        if (downloadCancelled) {
            throw new IOException("cancelled");
        }
        downloadThreadsUsed = workerCount;
        if (partFile.exists()) {
            partFile.delete();
        }
        try (RandomAccessFile seed = new RandomAccessFile(partFile, "rw")) {
            seed.setLength(totalSize);
        }

        final AtomicLong downloaded = new AtomicLong(0L);
        final AtomicLong lastPost = new AtomicLong(0L);
        final AtomicBoolean failed = new AtomicBoolean(false);
        final AtomicReference<Exception> firstError = new AtomicReference<>();
        ExecutorService pool = Executors.newFixedThreadPool(workerCount);
        List<Future<Void>> futures = new ArrayList<>();
        long chunk = totalSize / workerCount;
        long remainder = totalSize % workerCount;
        long offset = 0L;
        postDownloadProgress(0L, totalSize, sourceName, fileName);

        for (int i = 0; i < workerCount; i++) {
            final long start = offset;
            long length = chunk + (i < remainder ? 1 : 0);
            final long end = start + length - 1;
            offset += length;
            futures.add(pool.submit(() -> {
                HttpURLConnection conn = null;
                InputStream in = null;
                RandomAccessFile raf = null;
                try {
                    if (downloadCancelled || failed.get()) {
                        throw new IOException("cancelled");
                    }
                    conn = openDownloadConnection(url, start + "-" + end);
                    registerConnection(conn);
                    int code = conn.getResponseCode();
                    if (code != 206) {
                        throw new IOException("服务器不支持分段下载（HTTP " + code + "）");
                    }
                    long rangeStart = parseContentRangeStart(
                            conn.getHeaderField("Content-Range"));
                    if (rangeStart >= 0 && rangeStart != start) {
                        throw new IOException("分段响应起始位置异常");
                    }
                    in = conn.getInputStream();
                    raf = new RandomAccessFile(partFile, "rw");
                    raf.seek(start);
                    long remaining = end - start + 1;
                    byte[] buf = new byte[64 * 1024];
                    while (remaining > 0) {
                        if (downloadCancelled || failed.get()) {
                            throw new IOException("cancelled");
                        }
                        int toRead = (int) Math.min(buf.length, remaining);
                        int n = in.read(buf, 0, toRead);
                        if (n == -1) {
                            break;
                        }
                        if (n == 0) {
                            continue;
                        }
                        raf.write(buf, 0, n);
                        remaining -= n;
                        long done = downloaded.addAndGet(n);
                        long now = System.currentTimeMillis();
                        long last = lastPost.get();
                        if (now - last > 140 && lastPost.compareAndSet(last, now)) {
                            postDownloadProgress(done, totalSize, sourceName, fileName);
                        }
                    }
                    if (remaining != 0) {
                        throw new IOException("分段下载不完整");
                    }
                    return null;
                } catch (Exception e) {
                    firstError.compareAndSet(null, e);
                    failed.set(true);
                    disconnectActiveConnections();
                    throw e;
                } finally {
                    if (raf != null) {
                        try {
                            raf.close();
                        } catch (IOException ignored) {
                        }
                    }
                    if (in != null) {
                        try {
                            in.close();
                        } catch (IOException ignored) {
                        }
                    }
                    if (conn != null) {
                        unregisterConnection(conn);
                        try {
                            conn.disconnect();
                        } catch (Exception ignored) {
                        }
                    }
                }
            }));
        }
        pool.shutdown();
        for (Future<Void> future : futures) {
            try {
                future.get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                failed.set(true);
                firstError.compareAndSet(null, e);
            } catch (ExecutionException e) {
                failed.set(true);
                if (e.getCause() instanceof Exception) {
                    firstError.compareAndSet(null, (Exception) e.getCause());
                }
            }
        }
        try {
            pool.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (downloadCancelled) {
            throw new IOException("cancelled");
        }
        Exception err = firstError.get();
        if (err != null) {
            if (err instanceof IOException) {
                throw (IOException) err;
            }
            String message = err.getMessage();
            throw new IOException(message == null || message.isEmpty()
                    ? "分段下载失败" : message);
        }
        if (partFile.length() != totalSize) {
            throw new IOException("下载不完整");
        }
        postDownloadProgress(totalSize, totalSize, sourceName, fileName);
        return totalSize;
    }

    private void startDownload(final RepoItem item, final DownloadSource source) {
        if (isDownloading) {
            toast("已有下载任务正在进行");
            return;
        }
        cleanupDownloadCache(false);
        final String fileName = safeFileName(item.name);
        final File dir = new File(getFilesDir(), "downloads");
        if (!dir.exists() && !dir.mkdirs()) {
            isDownloading = false;
            downloadPanel.setVisibility(View.GONE);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            showErrorDialog(getString(R.string.download_failed_title), "无法创建下载目录");
            return;
        }
        final File partFile = new File(dir, fileName + ".part");
        final File finalFile = new File(dir, fileName);
        final String sourceName = source.name;
        isDownloading = true;
        downloadCancelled = false;
        downloadConnection = null;
        downloadThreadsUsed = 1;
        synchronized (activeConnections) {
            activeConnections.clear();
        }
        downloadPanel.setVisibility(View.VISIBLE);
        downloadProgress.setIndeterminate(true);
        downloadProgress.setProgress(0);
        tvDownload.setText(getString(R.string.download_preparing, fileName));
        btnCancel.setEnabled(true);
        btnCancel.requestFocus();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        footerHint.setText(R.string.download_in_progress);

        downloadExecutor.execute(() -> {
        boolean multiEnabled = Prefs.isMultiThread(MainActivity.this);
            int requestedThreads = Prefs.getThreadCount(MainActivity.this);
            if (multiEnabled && requestedThreads > 1) {
                try {
                    long total = downloadMultiThread(source.url, partFile,
                            sourceName, fileName, requestedThreads);
                    if (total > 0) {
                        if (fileName.toLowerCase(Locale.US).endsWith(".apk")
                                && !isZipFile(partFile)) {
                            throw new IOException("下载内容不是有效的 APK 文件（可能是镜像错误页）");
                        }
                        movePartToFinal(partFile, finalFile);
                        postDownloadComplete(finalFile, total);
                        return;
                    }
                    downloadThreadsUsed = 1;
                    if (partFile.exists()) {
                        partFile.delete();
                    }
                } catch (Exception e) {
                    if (partFile.exists()) {
                        partFile.delete();
                    }
                    if (finalFile.exists()) {
                        finalFile.delete();
                    }
                    if (downloadCancelled) {
                        postDownloadCancelled();
                    } else {
                        postDownloadFailed(friendlyError(e));
                    }
                    return;
                }
            }
            HttpURLConnection conn = null;
            InputStream in = null;
            FileOutputStream fos = null;
            long total = -1;
            long done = 0;
            try {
                if (downloadCancelled) {
                    throw new IOException("cancelled");
                }
                URL url = new URL(source.url);
                conn = (HttpURLConnection) url.openConnection();
                downloadConnection = conn;
                conn.setInstanceFollowRedirects(true);
                conn.setConnectTimeout(20000);
                conn.setReadTimeout(30000);
                conn.setRequestProperty("User-Agent", GitHubClient.USER_AGENT);
                conn.setRequestProperty("Accept-Encoding", "identity");
                int code = conn.getResponseCode();
                if (code < 200 || code >= 300) {
                    throw new IOException("HTTP " + code);
                }
                String contentLength = conn.getHeaderField("Content-Length");
                if (contentLength != null) {
                    try {
                        total = Long.parseLong(contentLength.trim());
                    } catch (NumberFormatException ignored) {
                    }
                }
                if (partFile.exists()) {
                    partFile.delete();
                }
                in = conn.getInputStream();
                fos = new FileOutputStream(partFile);
                postDownloadProgress(0, total, sourceName, fileName);
                byte[] buf = new byte[64 * 1024];
                int n;
                long lastPost = 0;
                while ((n = in.read(buf)) != -1) {
                    if (downloadCancelled) {
                        throw new IOException("cancelled");
                    }
                    fos.write(buf, 0, n);
                    done += n;
                    long now = System.currentTimeMillis();
                    if (now - lastPost > 140 || (total > 0 && done >= total)) {
                        lastPost = now;
                        postDownloadProgress(done, total, sourceName, fileName);
                    }
                }
                fos.flush();
                fos.close();
                fos = null;
                in.close();
                in = null;
                if (downloadCancelled) {
                    throw new IOException("cancelled");
                }
                if (done == 0) {
                    throw new IOException("服务器返回了空文件");
                }
                if (total > 0 && done != total) {
                    throw new IOException("下载不完整，已接收 " + done + " / " + total + " 字节");
                }
                if (fileName.toLowerCase(Locale.US).endsWith(".apk") && !isZipFile(partFile)) {
                    throw new IOException("下载内容不是有效的 APK 文件（可能是镜像错误页）");
                }
                movePartToFinal(partFile, finalFile);
                postDownloadComplete(finalFile, done);
            } catch (Exception e) {
                if (fos != null) {
                    try {
                        fos.close();
                    } catch (IOException ignored) {
                    }
                }
                if (in != null) {
                    try {
                        in.close();
                    } catch (IOException ignored) {
                    }
                }
                if (partFile.exists()) {
                    partFile.delete();
                }
                if (finalFile.exists()) {
                    finalFile.delete();
                }
                if (downloadCancelled) {
                    postDownloadCancelled();
                } else {
                    postDownloadFailed(friendlyError(e));
                }
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
                downloadConnection = null;
            }
        });
    }

    private void postDownloadProgress(final long done, final long total,
                                      final String sourceName, final String fileName) {
        uiHandler.post(() -> {
            if (isFinishing() || isDestroyed() || !isDownloading) {
                return;
            }
            boolean known = total > 0;
            downloadProgress.setIndeterminate(!known);
            StringBuilder msg = new StringBuilder();
            msg.append("正在下载  ").append(fileName).append('\n');
            if (known) {
                int permille = (int) Math.min(1000L, done * 1000L / total);
                int percent = (int) Math.min(100L, done * 100L / total);
                downloadProgress.setProgress(permille);
                msg.append(RepoAdapter.formatSize(done)).append(" / ")
                        .append(RepoAdapter.formatSize(total)).append(" · ")
                        .append(percent).append("%");
            } else {
                msg.append("已接收 ").append(RepoAdapter.formatSize(done));
            }
            if (downloadThreadsUsed > 1) {
                msg.append(" · ").append(downloadThreadsUsed).append(" 线程");
            }
            msg.append(" · 线路：").append(sourceName);
            tvDownload.setText(msg.toString());
        });
    }

    private void postDownloadComplete(final File apkFile, final long size) {
        uiHandler.post(() -> {
            if (isFinishing() || isDestroyed()) {
                deleteQuietly(apkFile);
                return;
            }
            isDownloading = false;
            downloadCancelled = false;
            downloadConnection = null;
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            downloadPanel.setVisibility(View.GONE);
            btnCancel.setEnabled(true);
            footerHint.setText(getString(R.string.download_done_footer,
                    RepoAdapter.formatSize(size)));
            installApk(apkFile);
        });
    }

    private void postDownloadFailed(final String message) {
        uiHandler.post(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            isDownloading = false;
            downloadCancelled = false;
            downloadConnection = null;
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            downloadPanel.setVisibility(View.GONE);
            btnCancel.setEnabled(true);
            footerHint.setText(R.string.download_failed_footer);
            showErrorDialog(getString(R.string.download_failed_title), message);
        });
    }

    private void postDownloadCancelled() {
        uiHandler.post(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            isDownloading = false;
            downloadCancelled = false;
            downloadConnection = null;
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            downloadPanel.setVisibility(View.GONE);
            btnCancel.setEnabled(true);
            footerHint.setText(R.string.footer_hint);
            toast("已取消下载");
            focusContent();
        });
    }

    private void cancelDownload() {
        if (!isDownloading) {
            return;
        }
        downloadCancelled = true;
        tvDownload.setText(R.string.download_cancelling);
        btnCancel.setEnabled(false);
        final HttpURLConnection conn = downloadConnection;
        if (conn != null) {
            try {
                conn.disconnect();
            } catch (Exception ignored) {
            }
        }
        disconnectActiveConnections();
    }

    private void showErrorDialog(String title, String message) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("确定", null)
                .setOnDismissListener(d -> focusContent())
                .create();
        dialog.show();
    }

    private boolean canInstallPackages() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return getPackageManager().canRequestPackageInstalls();
        }
        return true;
    }

    private void installApk(final File file) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !canInstallPackages()) {
            pendingInstallFile = file;
            AlertDialog dialog = new AlertDialog.Builder(this)
                    .setTitle(R.string.install_permission_title)
                    .setMessage(R.string.install_permission_message)
                    .setPositiveButton(R.string.go_settings,
                            (d, which) -> openUnknownSourcesSettings())
                    .setNegativeButton(R.string.btn_cancel, (d, which) -> {
                        pendingInstallFile = null;
                        deleteQuietly(file);
                    })
                    .create();
            dialog.show();
            return;
        }
        pendingInstallFile = null;
        Uri uri = Uri.parse("content://" + DownloadProvider.AUTHORITY
                + "/download/" + Uri.encode(file.getName()));
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_ACTIVITY_NEW_TASK);
        rememberPendingInstall(file);
        try {
            startActivity(intent);
            footerHint.setText(R.string.installer_launched);
        } catch (ActivityNotFoundException e) {
            clearPendingInstall();
            deleteQuietly(file);
            showErrorDialog("无法调起安装器", "系统中没有可用的 APK 安装器");
        } catch (SecurityException e) {
            clearPendingInstall();
            deleteQuietly(file);
            showErrorDialog("无法调起安装器", "安装器无法读取下载文件：" + e.getMessage());
        }
    }

    private void openUnknownSourcesSettings() {
        Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES);
        intent.setData(Uri.parse("package:" + getPackageName()));
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            try {
                startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS));
            } catch (ActivityNotFoundException ignored) {
                Toast.makeText(this, "请在系统设置中允许安装未知应用", Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        downloadCancelled = true;
        if (packageInstallReceiver != null) {
            try {
                unregisterReceiver(packageInstallReceiver);
            } catch (IllegalArgumentException ignored) {
            }
            packageInstallReceiver = null;
        }
        HttpURLConnection conn = downloadConnection;
        if (conn != null) {
            try {
                conn.disconnect();
            } catch (Exception ignored) {
            }
        }
        disconnectActiveConnections();
        if (apiExecutor != null) {
            apiExecutor.shutdownNow();
        }
        if (downloadExecutor != null) {
            downloadExecutor.shutdownNow();
        }
        if (uiHandler != null) {
            uiHandler.removeCallbacksAndMessages(null);
        }
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
}
