package com.mxszty.guard;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.List;
import java.util.Locale;

public class RepoAdapter extends BaseAdapter {
    private final Context context;
    private final List<RepoItem> items;
    private final LayoutInflater inflater;
    private int selectedIndex;
    private boolean listFocused;

    public RepoAdapter(Context context, List<RepoItem> items, int selectedIndex) {
        this.context = context;
        this.items = items;
        this.selectedIndex = selectedIndex;
        this.inflater = LayoutInflater.from(context);
    }

    public void setSelectedIndex(int index) {
        selectedIndex = index;
    }

    public void setListFocused(boolean focused) {
        listFocused = focused;
    }

    @Override
    public int getCount() {
        return items.size();
    }

    @Override
    public Object getItem(int position) {
        return items.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    static class Holder {
        View accent;
        ImageView icon;
        TextView name;
        TextView detail;
        TextView badge;
        TextView action;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        Holder h;
        if (convertView == null) {
            convertView = inflater.inflate(R.layout.item_repo, parent, false);
            h = new Holder();
            h.accent = convertView.findViewById(R.id.accentBar);
            h.icon = convertView.findViewById(R.id.ivIcon);
            h.name = convertView.findViewById(R.id.tvName);
            h.detail = convertView.findViewById(R.id.tvDetail);
            h.badge = convertView.findViewById(R.id.tvBadge);
            h.action = convertView.findViewById(R.id.tvAction);
            convertView.setTag(h);
        } else {
            h = (Holder) convertView.getTag();
        }

        RepoItem item = items.get(position);
        boolean focused = listFocused && position == selectedIndex;
        convertView.setBackgroundResource(focused
                ? R.drawable.bg_card_focused : R.drawable.bg_card);
        int ph = dp(18);
        int pv = dp(10);
        convertView.setPadding(ph, pv, ph, pv);
        h.accent.setVisibility(focused ? View.VISIBLE : View.INVISIBLE);
        h.badge.setVisibility(View.GONE);
        h.action.setText("");

        if (item.type == RepoItem.TYPE_RELEASE) {
            h.icon.setImageResource(R.drawable.ic_release);
            h.name.setText(item.name);
            h.detail.setText(item.subtitle == null
                    ? context.getString(R.string.release_default_detail) : item.subtitle);
            h.action.setText(R.string.item_action_view);
        } else if (item.type == RepoItem.TYPE_UP) {
            h.icon.setImageResource(R.drawable.ic_up);
            h.name.setText(R.string.item_up_name);
            h.detail.setText(R.string.item_up_detail);
        } else if (item.type == RepoItem.TYPE_DIR) {
            h.icon.setImageResource(R.drawable.ic_folder);
            h.name.setText(item.name);
            h.detail.setText(R.string.item_dir_detail);
            h.action.setText(R.string.item_action_enter);
        } else if (item.isApk()) {
            h.icon.setImageResource(R.drawable.ic_apk);
            h.name.setText(item.name);
            h.detail.setText(context.getString(R.string.item_apk_detail,
                    formatSize(item.size)));
            h.badge.setVisibility(View.VISIBLE);
            h.action.setText(R.string.item_action_install);
        } else {
            h.icon.setImageResource(R.drawable.ic_file);
            h.name.setText(item.name);
            h.detail.setText(context.getString(R.string.item_file_detail,
                    formatSize(item.size)));
        }

        return convertView;
    }

    private int dp(int value) {
        return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f);
    }

    public static String formatSize(long bytes) {
        if (bytes <= 0) {
            return "0 B";
        }
        if (bytes < 1024) {
            return bytes + " B";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024) {
            return String.format(Locale.US, "%.1f KB", kb);
        }
        double mb = kb / 1024.0;
        if (mb < 1024) {
            return String.format(Locale.US, "%.1f MB", mb);
        }
        return String.format(Locale.US, "%.2f GB", mb / 1024.0);
    }
}
