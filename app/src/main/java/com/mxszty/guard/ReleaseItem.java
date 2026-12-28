package com.mxszty.guard;

import java.util.ArrayList;
import java.util.List;

public class ReleaseItem {
    public String tagName;
    public String name;
    public String publishedAt;
    public boolean prerelease;
    public final List<RepoItem> assets = new ArrayList<>();

    public String displayName() {
        if (name != null && !name.trim().isEmpty()) {
            return name.trim();
        }
        return tagName == null ? "" : tagName;
    }
}
