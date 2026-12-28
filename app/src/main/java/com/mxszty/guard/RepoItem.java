package com.mxszty.guard;

import java.util.Locale;

public class RepoItem {
    public static final int TYPE_DIR = 0;
    public static final int TYPE_FILE = 1;
    public static final int TYPE_UP = 2;
    public static final int TYPE_RELEASE = 3;

    public String name;
    public String path;
    public String downloadUrl;
    public String subtitle;
    public long size;
    public int type;

    public static RepoItem up() {
        RepoItem item = new RepoItem();
        item.type = TYPE_UP;
        item.name = "返回上级目录";
        item.path = "";
        item.size = 0;
        return item;
    }

    public boolean isApk() {
        return type == TYPE_FILE && name != null
                && name.toLowerCase(Locale.US).endsWith(".apk");
    }
}
