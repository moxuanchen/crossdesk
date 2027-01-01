package cn.crossdesk.mobile.settings;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.InsetDrawable;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import org.json.JSONArray;
import org.json.JSONObject;
import cn.crossdesk.mobile.L10n;
import cn.crossdesk.mobile.MainActivity;
import cn.crossdesk.mobile.R;
import cn.crossdesk.mobile.ui.FlDialog;
import cn.crossdesk.mobile.ui.FlPressEffect;
import cn.crossdesk.mobile.ui.FlSnapSheet;
import cn.crossdesk.mobile.ui.FlToastHost;
import cn.crossdesk.mobile.ui.MobileUi;
import cn.crossdesk.mobile.ui.SuperellipseDrawable;

/** Home recent-connections list, group filter, device cards, and edit sheets/dialogs. */
public final class RecentConnectionsUi {
    private final MainActivity activity;
    private final ExecutorService credentialIo;

    private LinearLayout grid;
    private TextView countView, filterButton;
    private String filter, filterServer;
    private String lastSignature = "";
    private int columns = 1;

    public RecentConnectionsUi(MainActivity activity, ExecutorService credentialIo) {
        this.activity = activity;
        this.credentialIo = credentialIo;
    }

    public String filter() { return filter; }

    public void restoreFilter(String savedFilter, String savedServer) {
        filter = savedFilter;
        filterServer = savedServer;
    }

    public void resetForServerChange(String serverKey) {
        if (!serverKey.equals(filterServer)) {
            filter = null;
            filterServer = serverKey;
        }
    }

    public void clearViews() {
        grid = null;
        countView = null;
        filterButton = null;
        lastSignature = "";
    }

    public void bindHeaderViews(TextView countView, TextView filterButton) {
        this.countView = countView;
        this.filterButton = filterButton;
    }

    public void bindGrid(LinearLayout grid) {
        this.grid = grid;
        grid.addOnLayoutChangeListener((view, left, top, right, bottom,
                                        oldLeft, oldTop, oldRight, oldBottom) -> {
            int width = right - left;
            if (width <= 0) return;
            // Narrow areas (<400dp) use compact single-column cards; tablet panes (>=400dp) use 2–3 preview columns.
            int nextColumns = width < activity.dp(400)
                    ? 1 : Math.max(2, Math.min(3, (width + activity.dp(12)) / activity.dp(216)));
            if (nextColumns != columns) {
                columns = nextColumns;
                view.post(() -> {
                    if (view == this.grid) render();
                });
            }
        });
    }

    public void render() {
        if (grid == null) return;
        MobileUi ui = activity.ui();
        String server = activity.serverKey();
        RecentConnectionPresence presence = activity.recentPresence();
        JSONArray all = activity.history().list(server);
        if (filter != null && !filter.isEmpty() && !RecentConnections.availableGroups(all).contains(filter)) {
            filter = null;
        }
        long now = SystemClock.elapsedRealtime();
        JSONArray records = presence.ordered(all, now);
        if (filter != null) {
            JSONArray filtered = new JSONArray();
            for (int i = 0; i < records.length(); i++) {
                JSONObject item = records.optJSONObject(i);
                Set<String> groups = RecentConnections.groups(item);
                if (filter.isEmpty() ? groups.isEmpty() : groups.contains(filter)) filtered.put(item);
            }
            records = filtered;
        }
        StringBuilder sig = new StringBuilder(server).append('|').append(columns).append('|')
                .append(filter == null ? "\0" : filter);
        for (int i = 0; i < records.length(); i++) {
            JSONObject item = records.optJSONObject(i);
            if (item == null) continue;
            String id = item.optString("id");
            sig.append('|').append(id).append(',').append(RecentConnections.displayName(item))
                    .append(',').append(item.optString("platform"))
                    .append(',').append(item.optBoolean("remember") ? '1' : '0')
                    .append(',').append(presence.isOnline(id, now) ? '1' : '0')
                    .append(',').append(TextUtils.join(";", RecentConnections.groups(item)));
        }
        String nextSignature = sig.toString();
        if (nextSignature.equals(lastSignature) && grid.getChildCount() > 0) return;
        lastSignature = nextSignature;
        countView.setText(L10n.format("{0} 台设备", records.length()));
        filterButton.setText(groupLabel(filter) + " ▾");
        filterButton.setContentDescription(L10n.tr("分组") + " · " + groupLabel(filter));
        grid.removeAllViews();
        activity.previewCards().clear();
        if (records.length() == 0) {
            TextView empty = activity.text(L10n.tr("该分组暂无近期连接"), 13, false);
            empty.setGravity(Gravity.CENTER);
            empty.setTextColor(ui.secondary);
            grid.addView(empty, ui.size(-1, 64));
        }
        if (columns == 1) {
            for (int i = 0; i < records.length(); i++) {
                if (i > 0) ui.gap(grid, 10);
                grid.addView(compactCard(records.optJSONObject(i)), new LinearLayout.LayoutParams(-1, -2));
            }
        } else {
            for (int i = 0; i < records.length(); i += columns) {
                LinearLayout line = activity.row();
                line.setGravity(Gravity.TOP);
                grid.addView(line);
                for (int j = i; j < i + columns; j++) {
                    View card = j < records.length() ? card(records.optJSONObject(j)) : new View(activity);
                    LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, -2, 1);
                    if (j > i) cell.setMarginStart(activity.dp(12));
                    line.addView(card, cell);
                }
                ui.gap(grid, 12);
            }
        }
    }

    private String groupLabel(String value) {
        if (value == null) return L10n.tr("全部设备");
        return value.isEmpty() ? L10n.tr("未分组") : value;
    }

    public void showFilter() {
        MobileUi ui = activity.ui();
        String server = activity.serverKey();
        List<String> filters = new ArrayList<>();
        filters.add(null);
        filters.add("");
        String[] groups = RecentConnections.availableGroups(activity.history().list(server)).toArray(new String[0]);
        Collections.addAll(filters, groups);
        MobileUi sheetUi = ui.elevated();
        LinearLayout body = sheetUi.column();
        body.setPadding(activity.dp(18), activity.dp(6), activity.dp(18), activity.dp(18));
        TextView heading = sheetUi.text(L10n.tr("分组"), 16, true);
        heading.setPadding(activity.dp(8), activity.dp(4), activity.dp(8), activity.dp(10));
        body.addView(heading);
        LinearLayout list = sheetUi.column();
        sheetUi.card(list, 20);
        final Dialog[] holder = {null};
        for (int i = 0; i < filters.size(); i++) {
            String value = filters.get(i);
            boolean active = Objects.equals(value, filter);
            if (i > 0) sheetUi.divider(list);
            LinearLayout row = sheetUi.row();
            row.setPadding(activity.dp(16), activity.dp(12), activity.dp(16), activity.dp(12));
            row.setMinimumHeight(activity.dp(48));
            FlPressEffect.attachInk(row, Color.TRANSPARENT, 0, false, ui.dark);
            TextView label = sheetUi.text(groupLabel(value), 15, active);
            label.setTextColor(active ? sheetUi.blue : sheetUi.ink);
            row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
            if (active) row.addView(sheetUi.icon("check", sheetUi.blue), ui.size(16, 16));
            row.setClickable(true);
            row.setFocusable(true);
            row.setOnClickListener(v -> {
                if (holder[0] != null) holder[0].dismiss();
                if (!server.equals(activity.serverKey())) return;
                filter = value;
                render();
            });
            list.addView(row);
        }
        body.addView(list);
        if (groups.length > 0) {
            ui.gap(body, 12);
            TextView deleteGroupBtn = sheetUi.tonalButton(L10n.tr("删除分组"), sheetUi.destructive, () -> {
                if (holder[0] != null) holder[0].dismiss();
                showDeleteGroupPicker(server, groups);
            });
            body.addView(deleteGroupBtn, ui.size(-1, 44));
        }
        holder[0] = FlSnapSheet.show(ui, body, true, true, false, null);
    }

    private void showDeleteGroupPicker(String server, String[] groups) {
        MobileUi ui = activity.ui();
        MobileUi sheetUi = ui.elevated();
        LinearLayout body = sheetUi.column();
        body.setPadding(activity.dp(18), activity.dp(6), activity.dp(18), activity.dp(18));
        TextView heading = sheetUi.text(L10n.tr("删除分组"), 16, true);
        heading.setPadding(activity.dp(8), activity.dp(4), activity.dp(8), activity.dp(10));
        body.addView(heading);
        LinearLayout list = sheetUi.column();
        sheetUi.card(list, 20);
        final Dialog[] holder = {null};
        for (int i = 0; i < groups.length; i++) {
            String group = groups[i];
            if (i > 0) sheetUi.divider(list);
            TextView row = sheetUi.action(group, sheetUi.destructive, () -> {
                if (holder[0] != null) holder[0].dismiss();
                confirmDeleteGroup(server, group);
            });
            row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            row.setTypeface(Typeface.DEFAULT);
            row.setPadding(activity.dp(16), 0, activity.dp(16), 0);
            FlPressEffect.attachInk(row, Color.TRANSPARENT, 0, false, ui.dark);
            list.addView(row, ui.size(-1, 48));
        }
        body.addView(list);
        holder[0] = FlSnapSheet.show(ui, body, true, true, false, null);
    }

    private void confirmDeleteGroup(String server, String group) {
        new FlDialog(activity.ui())
                .title(group)
                .message(L10n.tr("组内设备和连接记录将保留。"))
                .action(L10n.tr("取消"), FlDialog.ButtonTone.NEUTRAL, null)
                .action(L10n.tr("删除分组"), FlDialog.ButtonTone.DESTRUCTIVE, () -> {
                    if (!server.equals(activity.serverKey())) return;
                    credentialIo.execute(() -> {
                        boolean ok = activity.history().deleteGroup(server, group);
                        activity.runOnUiThread(() -> {
                            if (activity.isFinishing() || activity.isDestroyed()) return;
                            if (!ok) activity.toast(L10n.tr("保存失败，请重试"));
                            render();
                        });
                    });
                }).show();
    }

    private View compactCard(JSONObject item) {
        if (item == null) return new View(activity);
        MobileUi ui = activity.ui();
        String id = item.optString("id"), platform = item.optString("platform");
        String server = activity.serverKey();
        LinearLayout card = activity.row();
        card.setPadding(activity.dp(12), activity.dp(11), activity.dp(8), activity.dp(11));
        card.setBackground(FlPressEffect.inkDrawable(ui.card, activity.dp(20), false, ui.dark));
        SuperellipseDrawable.clipView(card, activity.dp(20));

        FrameLayout thumb = new FrameLayout(activity);
        int color = platform.equals("windows") ? 0xFF2E6BC6
                : platform.equals("macos") ? 0xFF7B57C4
                : platform.equals("linux") ? 0xFFB5662B : 0xFF606C7D;
        thumb.setBackground(ui.background(color, 12));
        SuperellipseDrawable.clipView(thumb, activity.dp(12));
        String shortPlatform = platform.equals("windows") ? "Win"
                : platform.equals("macos") ? "Mac"
                : platform.equals("linux") ? "Linux" : "PC";
        TextView badge = activity.text(shortPlatform, 12, true);
        badge.setGravity(Gravity.CENTER);
        badge.setTextColor(Color.WHITE);
        thumb.addView(badge, new FrameLayout.LayoutParams(-1, -1));
        ImageView image = new ImageView(activity);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setVisibility(View.GONE);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        thumb.addView(image, new FrameLayout.LayoutParams(-1, -1));
        bindPreview(server, id, image, badge);
        card.addView(thumb, ui.size(64, 42));

        String title = RecentConnections.displayName(item);
        boolean online = activity.recentPresence().isOnline(id, SystemClock.elapsedRealtime());
        String availability = id.contains(":") ? "IP" : online ? L10n.tr("在线") : L10n.tr("离线");

        LinearLayout info = activity.column();
        info.setPaddingRelative(activity.dp(12), 0, activity.dp(4), 0);
        LinearLayout topLine = activity.row();
        TextView name = activity.text(title, 14, true);
        name.setSingleLine();
        name.setEllipsize(TextUtils.TruncateAt.END);
        topLine.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        TextView presence = activity.text(availability, 11, true);
        presence.setSingleLine();
        presence.setTextColor(id.contains(":") ? ui.blue : online ? ui.green : ui.secondary);
        LinearLayout.LayoutParams pLp = ui.size(-2, -2);
        pLp.leftMargin = activity.dp(6);
        topLine.addView(presence, pLp);
        info.addView(topLine);
        ui.gap(info, 4);

        LinearLayout bottomLine = activity.row();
        TextView detail = activity.text(id.contains(":") ? id : "ID " + id, 12, false);
        detail.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        detail.setFontFeatureSettings("tnum");
        detail.setTextColor(ui.secondary);
        detail.setSingleLine();
        detail.setEllipsize(TextUtils.TruncateAt.END);
        bottomLine.addView(detail, new LinearLayout.LayoutParams(0, -2, 1));
        if (item.optBoolean("remember")) {
            View key = ui.icon("key", ui.secondary);
            key.setContentDescription(L10n.tr("已保存密码"));
            LinearLayout.LayoutParams keySize = ui.size(11, 11);
            keySize.leftMargin = activity.dp(5);
            bottomLine.addView(key, keySize);
        }
        Set<String> groups = RecentConnections.groups(item);
        if (!groups.isEmpty()) {
            TextView groupNames = activity.text("· " + TextUtils.join(" · ", groups), 11, false);
            groupNames.setTextColor(ui.secondary);
            groupNames.setSingleLine();
            groupNames.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams gLp = ui.size(-2, -2);
            gLp.leftMargin = activity.dp(5);
            bottomLine.addView(groupNames, gLp);
        }
        info.addView(bottomLine);
        card.addView(info, new LinearLayout.LayoutParams(0, -2, 1));

        Runnable actions = () -> showActions(server, item);
        ImageButton more = new ImageButton(activity);
        more.setImageResource(R.drawable.ic_more_horizontal);
        more.setScaleType(ImageView.ScaleType.CENTER);
        more.setBackground(FlPressEffect.inkDrawable(Color.TRANSPARENT, activity.dp(18), false, ui.dark));
        more.setPadding(0, 0, 0, 0);
        more.setColorFilter(ui.mutedIcon);
        more.setContentDescription(L10n.tr("更多操作"));
        FlPressEffect.attachElastic(more);
        more.setOnClickListener(v -> actions.run());
        card.addView(more, ui.size(36, 36));

        card.setContentDescription(L10n.tr("连接 ") + title + "，ID " + id
                + (item.optBoolean("remember") ? L10n.tr("，已保存密码") : "") + "，" + availability);
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(v -> activity.promptConnection(id));
        card.setOnLongClickListener(v -> { actions.run(); return true; });
        return card;
    }

    private View card(JSONObject item) {
        if (item == null) return new View(activity);
        MobileUi ui = activity.ui();
        String id = item.optString("id"), platform = item.optString("platform");
        LinearLayout card = activity.column();
        card.setBackground(FlPressEffect.inkDrawable(ui.card, activity.dp(20), false, ui.dark));
        SuperellipseDrawable.clipView(card, activity.dp(20));
        FrameLayout preview = new FrameLayout(activity) {
            @Override protected void onMeasure(int w, int h) {
                super.onMeasure(w, MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(w) * 9 / 16, MeasureSpec.EXACTLY));
            }
        };
        int color = platform.equals("windows") ? 0xFF2E6BC6
                : platform.equals("macos") ? 0xFF7B57C4
                : platform.equals("linux") ? 0xFFB5662B : 0xFF606C7D;
        preview.setBackgroundColor(color);
        TextView label = activity.text(platform.equals("windows") ? "Windows"
                : platform.equals("macos") ? "macOS"
                : platform.equals("linux") ? "Linux" : L10n.tr("远程电脑"), 14, true);
        label.setGravity(Gravity.CENTER);
        label.setTextColor(Color.WHITE);
        preview.addView(label, new FrameLayout.LayoutParams(-1, -1));
        card.addView(preview, ui.size(-1, 80));
        ImageView image = new ImageView(activity);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setVisibility(View.GONE);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        preview.addView(image, new FrameLayout.LayoutParams(-1, -1));
        String server = activity.serverKey();
        bindPreview(server, id, image, label);

        Runnable actions = () -> showActions(server, item);
        ImageButton more = new ImageButton(activity);
        more.setImageResource(R.drawable.ic_more_horizontal);
        more.setScaleType(ImageView.ScaleType.CENTER);
        more.setBackground(new InsetDrawable(
                FlPressEffect.inkDrawable(ui.floating, activity.dp(12), false, ui.dark),
                activity.dp(6), activity.dp(8), activity.dp(6), activity.dp(8)));
        more.setPadding(0, 0, 0, 0);
        more.setColorFilter(ui.ink);
        more.setContentDescription(L10n.tr("更多操作"));
        FlPressEffect.attachElastic(more);
        more.setOnClickListener(v -> actions.run());
        preview.addView(more, new FrameLayout.LayoutParams(activity.dp(36), activity.dp(36), Gravity.TOP | Gravity.END));

        String title = RecentConnections.displayName(item);
        LinearLayout caption = activity.column();
        caption.setPadding(activity.dp(12), activity.dp(9), activity.dp(12), activity.dp(10));
        TextView name = activity.text(title, 14, true);
        name.setSingleLine();
        name.setEllipsize(TextUtils.TruncateAt.END);
        caption.addView(name);
        ui.gap(caption, 4);
        Set<String> groups = RecentConnections.groups(item);
        if (!groups.isEmpty()) {
            TextView groupNames = activity.text(TextUtils.join(" · ", groups), 11, false);
            groupNames.setTextColor(ui.secondary);
            groupNames.setSingleLine();
            groupNames.setEllipsize(TextUtils.TruncateAt.END);
            caption.addView(groupNames);
            ui.gap(caption, 3);
        }
        LinearLayout details = activity.row();
        TextView detail = activity.text(id.contains(":") ? id : "ID " + id, 11, false);
        detail.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        detail.setFontFeatureSettings("tnum");
        detail.setTextColor(ui.secondary);
        detail.setSingleLine();
        detail.setEllipsize(TextUtils.TruncateAt.END);
        details.addView(detail, new LinearLayout.LayoutParams(0, -2, 1));
        if (item.optBoolean("remember")) {
            View key = ui.icon("key", ui.secondary);
            key.setContentDescription(L10n.tr("已保存密码"));
            LinearLayout.LayoutParams keySize = ui.size(11, 11);
            keySize.leftMargin = activity.dp(4);
            details.addView(key, keySize);
        }
        boolean online = activity.recentPresence().isOnline(id, SystemClock.elapsedRealtime());
        String availability = id.contains(":") ? "IP" : online ? L10n.tr("在线") : L10n.tr("离线");
        TextView presence = activity.text(availability, 11, true);
        presence.setSingleLine();
        presence.setTextColor(id.contains(":") ? ui.blue : online ? ui.green : ui.secondary);
        LinearLayout.LayoutParams presenceSize = ui.size(-2, -2);
        presenceSize.leftMargin = activity.dp(6);
        details.addView(presence, presenceSize);
        caption.addView(details);
        card.addView(caption);
        card.setContentDescription(L10n.tr("连接 ") + title + "，ID " + id
                + (item.optBoolean("remember") ? L10n.tr("，已保存密码") : "") + "，" + availability);
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(v -> activity.promptConnection(id));
        card.setOnLongClickListener(v -> { actions.run(); return true; });
        return card;
    }

    private void bindPreview(String server, String id, ImageView image, TextView fallback) {
        Runnable load = () -> {
            if (!image.isAttachedToWindow()) return;
            Object binding = new Object();
            image.setTag(binding);
            image.setImageDrawable(null);
            image.setVisibility(View.GONE);
            fallback.setVisibility(View.VISIBLE);
            activity.previews().load(server, id, bitmap -> {
                if (image.getTag() != binding || !image.isAttachedToWindow()) return;
                if (bitmap != null && !bitmap.isRecycled()) {
                    image.setImageBitmap(bitmap);
                    image.setVisibility(View.VISIBLE);
                    fallback.setVisibility(View.GONE);
                }
            });
        };
        activity.previewCards().add(load);
        image.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            public void onViewAttachedToWindow(View view) { load.run(); }
            public void onViewDetachedFromWindow(View view) { image.setTag(null); }
        });
        if (image.isAttachedToWindow()) load.run();
    }

    private void showActions(String server, JSONObject item) {
        MobileUi ui = activity.ui();
        String id = item.optString("id");
        List<String> actions = new ArrayList<>(Arrays.asList("仅观看", "修改名称", "修改分组", "修改连接密码"));
        if (RecentConnections.supportsWindowsUnlock(item)) actions.add("修改锁屏密码");
        actions.add("删除记录");
        MobileUi sheetUi = ui.elevated();
        LinearLayout body = sheetUi.column();
        body.setPadding(activity.dp(18), activity.dp(8), activity.dp(18), activity.dp(18));
        TextView heading = sheetUi.text(RecentConnections.displayName(item), 18, true);
        heading.setPadding(activity.dp(8), activity.dp(6), activity.dp(8), activity.dp(12));
        body.addView(heading);
        LinearLayout list = sheetUi.column();
        sheetUi.card(list, 22);
        final Dialog[] holder = {null};
        for (int i = 0; i < actions.size(); i++) {
            String key = actions.get(i);
            boolean danger = "删除记录".equals(key);
            if (i > 0) sheetUi.divider(list);
            TextView row = sheetUi.action(L10n.tr(key), danger ? sheetUi.destructive : sheetUi.ink, () -> {
                if (holder[0] != null) holder[0].dismiss();
                switch (key) {
                    case "仅观看" -> activity.promptConnection(id, true);
                    case "修改名称" -> editDevice(server, item, false);
                    case "修改分组" -> editDevice(server, item, true);
                    case "修改连接密码" -> editPassword(server, item, false);
                    case "修改锁屏密码" -> editPassword(server, item, true);
                    case "删除记录" -> credentialIo.execute(() -> {
                        activity.history().delete(server, id);
                        activity.runOnUiThread(() -> {
                            if (!activity.isFinishing() && !activity.isDestroyed()) activity.home("");
                        });
                    });
                }
            });
            row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            row.setTypeface(danger ? Typeface.create("sans-serif-medium", Typeface.BOLD) : Typeface.DEFAULT);
            row.setPadding(activity.dp(18), 0, activity.dp(18), 0);
            FlPressEffect.attachInk(row, Color.TRANSPARENT, 0, false, ui.dark);
            list.addView(row, ui.size(-1, 52));
        }
        body.addView(list);
        holder[0] = FlSnapSheet.show(ui, body, true, true, false, null);
    }

    private void editPassword(String server, JSONObject item, boolean lock) {
        MobileUi ui = activity.ui();
        String id = item.optString("id");
        MobileUi dialogUi = ui.elevated();
        LinearLayout fields = activity.column();
        fields.addView(activity.text(RecentConnections.displayName(item) + " · " + id, 13, false));
        ui.gap(fields, 12);
        EditText[] passwordOut = new EditText[1];
        fields.addView(activity.passwordInputRow(dialogUi,
                lock ? L10n.tr("Windows 锁屏密码或 PIN") : L10n.tr("访问密码"), 48, passwordOut),
                ui.size(-1, -2));
        EditText password = passwordOut[0];
        password.setSaveEnabled(false);
        ui.gap(fields, 8);
        String hint = lock ? L10n.tr("保存在本机，供锁屏时一键填入并回车解锁；留空保存可清除。")
                : (id.contains(":") ? L10n.tr("访问密码必须为 6 位英文字母或数字，区分大小写。")
                : L10n.tr("请输入 1–6 位英文字母或数字密码"));
        TextView hintView = activity.text(hint, 13, false);
        hintView.setTextColor(ui.secondary);
        fields.addView(hintView);
        final Dialog[] holder = {null};
        Runnable submitPassword = () -> {
            if (!server.equals(activity.serverKey())) {
                if (holder[0] != null) holder[0].dismiss();
                return;
            }
            String value = password.getText().toString();
            credentialIo.execute(() -> {
                String error = activity.history().editPassword(server, id, lock, value, false);
                activity.runOnUiThread(() -> {
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    if (!error.isEmpty()) { activity.showToast(error, FlToastHost.Tone.ERROR); return; }
                    if (holder[0] != null) holder[0].dismiss();
                    render();
                });
            });
        };
        password.setImeOptions(EditorInfo.IME_ACTION_DONE);
        password.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_GO) {
                submitPassword.run();
                return true;
            }
            return false;
        });
        holder[0] = new FlDialog(ui)
                .title(lock ? L10n.tr("修改锁屏密码 / PIN") : L10n.tr("修改连接密码"))
                .view(fields)
                .secure(true)
                .focusInput(password)
                .action(L10n.tr("取消"), FlDialog.ButtonTone.NEUTRAL, null)
                .action(L10n.tr("保存"), FlDialog.ButtonTone.PRIMARY, false, submitPassword).show();
        holder[0].setOnDismissListener(d -> password.setText(""));
    }

    private void editDevice(String server, JSONObject item, boolean editGroups) {
        MobileUi ui = activity.ui();
        String id = item.optString("id");
        String title = RecentConnections.displayName(item);
        MobileUi dialogUi = ui.elevated();
        LinearLayout fields = activity.column();
        TextView sub = activity.text(editGroups ? title + " · " + id : id, 12, false);
        sub.setTextColor(ui.secondary);
        fields.addView(sub);
        ui.gap(fields, 10);
        EditText input = activity.field(dialogUi,
                editGroups ? L10n.tr("新建分组（可选）") : item.optString("name", id),
                InputType.TYPE_CLASS_TEXT);
        Set<String> selected = RecentConnections.groups(item);
        if (editGroups) {
            addGroupChoices(fields, input, selected, RecentConnections.availableGroups(activity.history().list(server)));
            ui.gap(fields, 8);
        } else {
            input.setText(title);
            input.setSelectAllOnFocus(true);
        }
        fields.addView(input, ui.size(-1, 46));
        new FlDialog(ui)
                .title(editGroups ? L10n.tr("修改分组") : L10n.tr("修改名称"))
                .view(fields)
                .focusInput(input)
                .action(L10n.tr("取消"), FlDialog.ButtonTone.NEUTRAL, null)
                .action(L10n.tr("保存"), FlDialog.ButtonTone.PRIMARY, () -> {
                    String value = input.getText().toString().trim();
                    if (editGroups) {
                        if (!value.isEmpty()) selected.add(value);
                        activity.history().edit(server, id, null, selected);
                    } else {
                        activity.history().edit(server, id, value, null);
                    }
                    render();
                }).show();
    }

    private void addGroupChoices(LinearLayout fields, EditText input, Set<String> selected, Set<String> groups) {
        CheckBox ungrouped = activity.styledCheckBox(L10n.tr("未分组"));
        fields.addView(ungrouped);
        Runnable updateUngrouped = () -> ungrouped.setChecked(
                selected.isEmpty() && input.getText().toString().trim().isEmpty());
        List<CheckBox> choices = new ArrayList<>();
        for (String group : groups) {
            CheckBox choice = activity.styledCheckBox(group);
            choice.setChecked(selected.contains(group));
            choice.setOnClickListener(v -> {
                if (choice.isChecked()) selected.add(group);
                else selected.remove(group);
                updateUngrouped.run();
            });
            fields.addView(choice);
            choices.add(choice);
        }
        ungrouped.setOnClickListener(v -> {
            selected.clear();
            for (CheckBox choice : choices) choice.setChecked(false);
            input.setText("");
            updateUngrouped.run();
        });
        input.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) { updateUngrouped.run(); }
            public void afterTextChanged(Editable s) {}
        });
        updateUngrouped.run();
    }
}
