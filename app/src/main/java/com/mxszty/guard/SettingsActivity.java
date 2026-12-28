package com.mxszty.guard;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

public class SettingsActivity extends Activity {
    private EditText etRepo;
    private EditText etBranch;
    private EditText etApi;
    private EditText etToken;
    private EditText etCustomMirror;
    private Switch switchMultiThread;
    private TextView tvThreadCount;
    private int threadCount;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        etRepo = findViewById(R.id.editRepo);
        etBranch = findViewById(R.id.editBranch);
        etApi = findViewById(R.id.editApi);
        etToken = findViewById(R.id.editToken);
        etCustomMirror = findViewById(R.id.editCustomMirror);
        View rowMultiThread = findViewById(R.id.rowMultiThread);
        switchMultiThread = findViewById(R.id.switchMultiThread);
        tvThreadCount = findViewById(R.id.tvThreadCount);
        TextView btnThreadMinus = findViewById(R.id.btnThreadMinus);
        TextView btnThreadPlus = findViewById(R.id.btnThreadPlus);
        TextView btnSave = findViewById(R.id.btnSave);
        TextView btnCancel = findViewById(R.id.btnCancel);

        etRepo.setText(Prefs.getRepo(this));
        etBranch.setText(Prefs.getBranch(this));
        etApi.setText(Prefs.getApiBase(this));
        etToken.setText(Prefs.getToken(this));
        etCustomMirror.setText(Prefs.getCustomMirror(this));
        threadCount = Prefs.getThreadCount(this);
        switchMultiThread.setChecked(Prefs.isMultiThread(this));
        updateThreadCountText();

        rowMultiThread.setOnClickListener(v ->
                switchMultiThread.setChecked(!switchMultiThread.isChecked()));
        btnThreadMinus.setOnClickListener(v -> {
            if (threadCount > Prefs.MIN_THREADS) {
                threadCount--;
                updateThreadCountText();
            }
        });
        btnThreadPlus.setOnClickListener(v -> {
            if (threadCount < Prefs.MAX_THREADS) {
                threadCount++;
                updateThreadCountText();
            }
        });

        btnSave.setOnClickListener(v -> save());
        btnCancel.setOnClickListener(v -> finish());
        etRepo.requestFocus();
    }

    private void updateThreadCountText() {
        tvThreadCount.setText(String.valueOf(threadCount));
    }

    private void save() {
        String repoInput = etRepo.getText().toString().trim();
        if (repoInput.isEmpty()) {
            etRepo.setError("请输入仓库地址");
            etRepo.requestFocus();
            return;
        }
        Prefs.RepoRef ref = Prefs.parseRepo(repoInput, etBranch.getText().toString());
        if (ref == null) {
            etRepo.setError("格式无效：请输入 owner/repo 或完整 GitHub 仓库链接");
            etRepo.requestFocus();
            return;
        }

        String api = etApi.getText().toString().trim();
        if (api.isEmpty()) {
            api = Prefs.DEFAULT_API;
        }
        if (!(api.startsWith("https://") || api.startsWith("http://"))) {
            etApi.setError("API 地址需以 https:// 或 http:// 开头");
            etApi.requestFocus();
            return;
        }
        while (api.endsWith("/")) {
            api = api.substring(0, api.length() - 1);
        }

        String custom = etCustomMirror.getText().toString().trim();
        if (!custom.isEmpty()) {
            if (!(custom.startsWith("https://") || custom.startsWith("http://"))) {
                etCustomMirror.setError("镜像前缀需以 https:// 或 http:// 开头");
                etCustomMirror.requestFocus();
                return;
            }
            if (!custom.endsWith("/")) {
                custom = custom + "/";
            }
        }

        Prefs.save(this, ref, api, etToken.getText().toString(), custom,
                switchMultiThread.isChecked(), threadCount);
        Toast.makeText(this, "设置已保存", Toast.LENGTH_SHORT).show();
        setResult(RESULT_OK);
        finish();
    }
}
