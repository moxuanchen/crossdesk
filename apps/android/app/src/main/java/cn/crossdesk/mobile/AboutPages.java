package cn.crossdesk.mobile;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.List;

/**
 * Mirrors the About / component / source / document navigation.
 * [custom] FlClash Settings sub-page design: brand Hero card, dedicated manual-update card with
 * FlSpinnerView + full-pill CTAs, and borderless 24dp grouped lists.
 */
final class AboutPages {
    private final MainActivity activity;
    private final MobileUi ui;
    private final Runnable settings;
    private final LicenseCatalog catalog;
    private final AppUpdateChecker updates;
    private final AppUpdateInstaller installer;
    private TextView updateStatus, updateLink, downloadButton, checkButton;
    private LinearLayout updateRow;
    private FlSpinnerView updateSpinner;
    private View updateProgressTrack, updateProgressFill;

    AboutPages(MainActivity activity, MobileUi ui, Runnable settings, AppUpdateChecker updates, AppUpdateInstaller installer) {
        this.activity = activity;
        this.ui = ui;
        this.settings = settings;
        this.updates = updates;
        this.installer = installer;
        LicenseCatalog loaded;
        try { loaded = new LicenseCatalog(activity); } catch (Exception error) { loaded = null; }
        catalog = loaded;
    }

    void restore(String route) {
        /* [custom] Upstream open-source license / component / source sub-routes disabled from UI.
        if (catalog == null || route.equals("about")) { show(); return; }
        String[] parts = route.split("#", 2);
        String parent = parts[0];
        if (parent.equals("open-source")) { components(); return; }
        if (parent.equals("source")) {
            if (parts.length == 2 && catalog.source != null) {
                try {
                    for (LicenseCatalog.Document doc : LicenseCatalog.documents(catalog.source.optJSONArray("buildDocuments"))) {
                        if (doc.asset.equals(parts[1])) { document(parent, L10n.tr("构建说明"), doc, this::source); return; }
                    }
                } catch (org.json.JSONException ignored) {}
            }
            source();
            return;
        }
        LicenseCatalog.Component item = catalog.find(parent.substring(parent.indexOf(':') + 1));
        if (item == null) { show(); return; }
        boolean build = parent.startsWith("build:");
        Runnable back = item.id.equals("crossdesk") ? this::show : this::components;
        Runnable openParent = build ? () -> buildSources(item, back) : () -> component(item, back);
        if (parts.length == 2) {
            for (LicenseCatalog.Document doc : build ? item.buildDocuments : item.documents) {
                if (doc.asset.equals(parts[1])) {
                    document(parent, build ? doc.title : item.documentTitle(doc), doc, openParent);
                    return;
                }
            }
        }
        openParent.run();
        */
        show();
    }

    void show() {
        LinearLayout content = activity.formPage("about", L10n.tr("关于"), settings);

        // FlClash Brand Hero Card (24dp superellipse + e1 shadow)
        LinearLayout hero = ui.row();
        hero.setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(16));
        android.widget.FrameLayout logoWrap = new android.widget.FrameLayout(activity);
        logoWrap.setBackground(ui.background(Color.WHITE, 14));
        SuperellipseDrawable.clipView(logoWrap, ui.dp(14));
        ImageView logo = new ImageView(activity);
        logo.setImageResource(R.drawable.mobile_brand);
        logo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        // Slightly zoom inside the clipped frame so the PNG's baked-in grey outer edge is cropped cleanly.
        logo.setScaleX(1.12f);
        logo.setScaleY(1.12f);
        logoWrap.addView(logo, new android.widget.FrameLayout.LayoutParams(-1, -1));
        hero.addView(logoWrap, ui.size(48, 48));
        LinearLayout heroInfo = ui.column();
        heroInfo.setPaddingRelative(ui.dp(14), 0, 0, 0);
        heroInfo.addView(ui.text("CrossDesk", 19, true));
        ui.gap(heroInfo, 6);
        LinearLayout verChip = ui.chip(L10n.tr("版本") + " " + applicationVersion(), ui.blue, ui.block, ui.secondary);
        heroInfo.addView(verChip, ui.size(-2, -2));
        hero.addView(heroInfo, new LinearLayout.LayoutParams(0, -2, 1));
        content.addView(ui.shadowCard(hero, 24));
        ui.gap(content, 16);

        // [custom] Dedicated manual GitHub Releases update card
        LinearLayout updateCard = activity.section(content, L10n.tr("软件更新"), MobileUi.SETTINGS_CARD_RADIUS);
        updateCard.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
        updateRow = ui.row();
        updateRow.addView(activity.updateDot(), ui.size(8, 8));
        updateLink = ui.text("", 14, true);
        updateLink.setTextColor(ui.ink);
        updateLink.setPadding(ui.dp(8), 0, 0, 0);
        updateRow.addView(updateLink, new LinearLayout.LayoutParams(0, -2, 1));
        updateCard.addView(updateRow);

        LinearLayout statusRow = ui.row();
        statusRow.setPadding(0, ui.dp(4), 0, ui.dp(8));
        updateSpinner = new FlSpinnerView(activity, ui.blue);
        LinearLayout.LayoutParams spinLp = ui.size(16, 16);
        spinLp.rightMargin = ui.dp(8);
        statusRow.addView(updateSpinner, spinLp);
        updateStatus = ui.text("", 13, false);
        updateStatus.setLineSpacing(ui.dp(3), 1f);
        statusRow.addView(updateStatus, new LinearLayout.LayoutParams(0, -2, 1));
        updateCard.addView(statusRow);

        // Pill progress track shown during active in-app APK download
        android.widget.FrameLayout progressBox = new android.widget.FrameLayout(activity);
        progressBox.setBackground(ui.background(ui.inset, 4));
        SuperellipseDrawable.clipView(progressBox, ui.dp(4));
        updateProgressFill = new View(activity);
        updateProgressFill.setBackground(ui.background(ui.primaryFill, 4));
        progressBox.addView(updateProgressFill, new android.widget.FrameLayout.LayoutParams(0, -1));
        LinearLayout.LayoutParams progLp = ui.size(-1, 6);
        progLp.bottomMargin = ui.dp(10);
        updateCard.addView(progressBox, progLp);
        updateProgressTrack = progressBox;

        downloadButton = ui.primary(L10n.tr("下载并覆盖安装"), activity::downloadOrInstallAppUpdate);
        LinearLayout.LayoutParams dlLp = ui.size(-1, 44);
        dlLp.bottomMargin = ui.dp(8);
        updateCard.addView(downloadButton, dlLp);

        checkButton = ui.tonalButton(L10n.tr("检查更新"), ui.blue, activity::checkAppUpdates);
        updateCard.addView(checkButton, ui.size(-1, 44));
        renderUpdates();

        ui.gap(content, 16);
        LinearLayout diag = activity.section(content, L10n.tr("诊断"), MobileUi.SETTINGS_CARD_RADIUS);
        actionLink(diag, L10n.tr("复制诊断 ID"), () -> activity.copyDiagnostics(false));
        ui.divider(diag);
        actionLink(diag, L10n.tr("复制最近故障信息"), () -> activity.copyDiagnostics(true));

        /* [custom] Upstream open-source license / component / source links hidden from About UI; LICENSE and notices remain in repository/assets.
        if (catalog == null) { unavailable(content); return; }
        ui.gap(content, 20);
        LinearLayout links = activity.section(content, L10n.tr("开源与许可"), MobileUi.SETTINGS_CARD_RADIUS);
        activity.link(links, L10n.tr("软件许可"), "GPL v3", () -> component(catalog.find("crossdesk"), this::show));
        ui.divider(links);
        activity.link(links, L10n.tr("开源组件"), "", this::components);
        ui.divider(links);
        activity.link(links, L10n.tr("源码与构建说明"), "", this::source);
        activity.footer(content, L10n.tr("许可与版权声明可离线查阅。"));
        */
    }

    private String applicationVersion() {
        return activity.applicationVersion();
    }

    void renderUpdates() {
        if (updateStatus == null) return;
        boolean hasUpdate = updates.updateAvailable() && updates.availablePackage != null;
        updateRow.setVisibility(hasUpdate ? View.VISIBLE : View.GONE);
        downloadButton.setVisibility(hasUpdate ? View.VISIBLE : View.GONE);
        if (hasUpdate) {
            double sizeMb = updates.availablePackage.size / (1024.0 * 1024.0);
            updateLink.setText(String.format(java.util.Locale.US, "新版本可用：v%s（%.1f MB）", updates.availableVersion, sizeMb));
        }
        boolean downloading = installer != null && installer.status == AppUpdateInstaller.Status.DOWNLOADING;
        boolean verifying = installer != null && installer.status == AppUpdateInstaller.Status.VERIFYING;
        boolean checking = updates.status == AppUpdateChecker.Status.CHECKING;
        boolean ready = installer != null && hasUpdate && installer.isReadyFor(updates.availableVersion);
        boolean installFailed = installer != null && installer.status == AppUpdateInstaller.Status.FAILED;

        if (updateSpinner != null) {
            updateSpinner.setVisibility((checking || downloading || verifying) ? View.VISIBLE : View.GONE);
        }
        if (updateProgressTrack != null) {
            updateProgressTrack.setVisibility(downloading ? View.VISIBLE : View.GONE);
            if (downloading) {
                int pct = Math.max(0, Math.min(100, installer.progress));
                updateProgressTrack.post(() -> {
                    int w = updateProgressTrack.getWidth();
                    if (w > 0) {
                        android.view.ViewGroup.LayoutParams lp = updateProgressFill.getLayoutParams();
                        lp.width = Math.round(w * pct / 100f);
                        updateProgressFill.setLayoutParams(lp);
                    }
                });
            }
        }

        if (downloading) {
            downloadButton.setText(L10n.format("取消下载（{0}%）", installer.progress));
            downloadButton.setBackground(FlPressEffect.inkDrawable(ui.destructive, ui.dp(22), true, ui.dark));
            downloadButton.setTextColor(Color.WHITE);
            downloadButton.setEnabled(true);
        } else if (verifying) {
            downloadButton.setText(L10n.tr("正在校验安装包…"));
            downloadButton.setBackground(FlPressEffect.inkDrawable(ui.inset, ui.dp(22), false, ui.dark));
            downloadButton.setTextColor(ui.secondary);
            downloadButton.setEnabled(false);
        } else if (ready) {
            downloadButton.setText(L10n.tr("立即覆盖安装"));
            downloadButton.setBackground(FlPressEffect.inkDrawable(ui.primaryFill, ui.dp(22), true, ui.dark));
            downloadButton.setTextColor(Color.WHITE);
            downloadButton.setEnabled(true);
        } else {
            downloadButton.setText(L10n.tr("下载并覆盖安装"));
            downloadButton.setBackground(FlPressEffect.inkDrawable(ui.primaryFill, ui.dp(22), true, ui.dark));
            downloadButton.setTextColor(Color.WHITE);
            downloadButton.setEnabled(true);
        }
        String status;
        boolean isError = false;
        boolean isSuccess = false;
        if (downloading) {
            status = L10n.format("正在应用内下载更新… {0}%", installer.progress);
        } else if (verifying) {
            status = L10n.tr("正在校验 SHA-256 完整性…");
        } else if (ready) {
            status = L10n.tr("安装包已校验通过，点击上方按钮即可覆盖安装");
            isSuccess = true;
        } else if (installFailed) {
            status = installer.error;
            isError = true;
        } else {
            status = switch (updates.status) {
                case CHECKING -> L10n.tr("正在检查更新…");
                case UP_TO_DATE -> L10n.tr("当前已是最新版本");
                case FAILED -> L10n.tr("检查失败，请确认网络可访问 GitHub 后重试");
                default -> "";
            };
            isError = updates.status == AppUpdateChecker.Status.FAILED;
            isSuccess = updates.status == AppUpdateChecker.Status.UP_TO_DATE;
        }
        updateStatus.setText(status);
        ((View) updateStatus.getParent()).setVisibility(status.isEmpty() && !checking ? View.GONE : View.VISIBLE);
        updateStatus.setTextColor(isError ? ui.red : isSuccess ? ui.green : ui.secondary);
        boolean checkEnabled = !checking && !downloading && !verifying;
        checkButton.setEnabled(checkEnabled);
        checkButton.setAlpha(checkEnabled ? 1f : 0.45f);
    }

    private void components() {
        LinearLayout content = activity.formPage("open-source", L10n.tr("开源组件"), this::show);
        LinearLayout notice = activity.section(content, L10n.tr("OpenFEC 告知"), MobileUi.SETTINGS_CARD_RADIUS);
        paragraph(notice, L10n.tr("本应用使用 OpenFEC 提供前向纠错功能，遵循 CeCILL-C 1.0 许可。该许可规定了有限保证及责任限制，详情见许可全文。"), ui.secondary);
        ui.divider(notice);
        paragraph(notice, "(c) Copyright 2009 - 2012 INRIA - All rights reserved", ui.ink);
        ui.divider(notice);
        activity.link(notice, L10n.tr("OpenFEC 许可与源码"), "", () -> component(catalog.find("openfec"), this::components));
        ui.gap(content, 20);
        LinearLayout list = activity.section(content, "", MobileUi.SETTINGS_CARD_RADIUS);
        boolean first = true;
        for (LicenseCatalog.Component item : catalog.components) {
            if (item.id.equals("crossdesk") || item.id.equals("openfec")) continue;
            if (!first) ui.divider(list);
            first = false;
            LinearLayout row = ui.row();
            row.setPadding(ui.dp(16), ui.dp(13), ui.dp(14), ui.dp(13));
            row.setMinimumHeight(ui.dp(56));
            FlPressEffect.attachInk(row, Color.TRANSPARENT, 0, false, ui.dark);
            LinearLayout labels = ui.column();
            labels.addView(ui.text(item.name, 16, false));
            ui.gap(labels, 4);
            TextView license = ui.text(item.license, 13, false);
            license.setTextColor(ui.secondary);
            labels.addView(license);
            row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(ui.icon("chevron", ui.mutedIcon), ui.size(18, 18));
            row.setContentDescription(item.name + "，" + item.license);
            row.setClickable(true);
            row.setFocusable(true);
            row.setOnClickListener(v -> component(item, this::components));
            list.addView(row);
        }
        activity.footer(content, L10n.tr("各组件遵循所列开源许可证，其授予的权利不受本应用普通使用条款限制。查看源码需要网络连接。"));
    }

    private void component(LicenseCatalog.Component item, Runnable back) {
        LinearLayout content = activity.formPage("license:" + item.id, item.name, back);
        LinearLayout info = activity.section(content, "", MobileUi.SETTINGS_CARD_RADIUS);
        String version = item.id.equals("crossdesk") ? applicationVersion() : item.version.length() == 40 ? item.version.substring(0, 12) : item.version;
        value(info, L10n.tr("版本"), version);
        ui.divider(info);
        value(info, L10n.tr("许可"), item.license);
        ui.divider(info);
        external(info, L10n.tr("查看源码"), item.sourceURL);
        if (!item.buildDocuments.isEmpty() || !item.buildSourceURL.isEmpty()) {
            ui.divider(info);
            if (!item.buildDocuments.isEmpty()) activity.link(info, L10n.tr("构建配方与项目补丁"), "", () -> buildSources(item, back));
            else external(info, L10n.tr("构建配方与项目补丁"), item.buildSourceURL);
        }
        ui.gap(content, 16);
        LinearLayout docs = activity.section(content, L10n.tr("许可与版权声明"), MobileUi.SETTINGS_CARD_RADIUS);
        for (int i = 0; i < item.documents.size(); i++) {
            if (i > 0) ui.divider(docs);
            LicenseCatalog.Document document = item.documents.get(i);
            activity.link(docs, item.documentTitle(document), "", () -> document("license:" + item.id, item.documentTitle(document), document, () -> component(item, back)));
        }
    }

    private void source() {
        LinearLayout content = activity.formPage("source", L10n.tr("源码与构建说明"), this::show);
        LinearLayout info = activity.section(content, L10n.tr("本版本源码与构建说明"), MobileUi.SETTINGS_CARD_RADIUS);
        if (catalog.source == null) {
            paragraph(info, L10n.tr("本版本源码信息暂不可用。"), ui.secondary);
            ui.divider(info);
            external(info, L10n.tr("项目主页"), "https://github.com/kunkundi/crossdesk");
            return;
        }
        String revision = catalog.source.optString("revision", "");
        String tag = catalog.source.isNull("tag") ? "" : catalog.source.optString("tag", "");
        value(info, L10n.tr("源码版本"), tag.isEmpty() ? revision.substring(0, Math.min(12, revision.length())) : tag);
        ui.divider(info);
        if (catalog.source.optBoolean("isModified")) {
            paragraph(info, L10n.tr("开发版本包含尚未发布的修改，以下链接为基础版本源码。"), ui.secondary);
            ui.divider(info);
        }
        external(info, L10n.tr("查看源码"), catalog.source.optString("sourceURL", catalog.find("crossdesk").sourceURL));
        ui.divider(info);
        try {
            List<LicenseCatalog.Document> documents = LicenseCatalog.documents(catalog.source.optJSONArray("buildDocuments"));
            if (!documents.isEmpty()) actionLink(info, L10n.tr("构建说明"), () -> document("source", L10n.tr("构建说明"), documents.get(0), this::source));
            else external(info, L10n.tr("构建说明"), catalog.source.optString("buildInstructionsURL", "https://github.com/kunkundi/crossdesk"));
        } catch (org.json.JSONException error) {
            paragraph(info, L10n.tr("本版本源码信息暂不可用。"), ui.secondary);
        }
    }

    private void buildSources(LicenseCatalog.Component item, Runnable back) {
        LinearLayout content = activity.formPage("build:" + item.id, L10n.tr("构建配方与项目补丁"), () -> component(item, back));
        if (!item.buildSourceURL.isEmpty()) {
            LinearLayout upstream = activity.section(content, "", MobileUi.SETTINGS_CARD_RADIUS);
            external(upstream, L10n.tr("查看源码"), item.buildSourceURL);
            ui.gap(content, 20);
        }
        LinearLayout docs = activity.section(content, "", MobileUi.SETTINGS_CARD_RADIUS);
        for (int i = 0; i < item.buildDocuments.size(); i++) {
            if (i > 0) ui.divider(docs);
            LicenseCatalog.Document document = item.buildDocuments.get(i);
            activity.link(docs, document.title, "", () -> document("build:" + item.id, document.title, document, () -> buildSources(item, back)));
        }
    }

    private void document(String parent, String title, LicenseCatalog.Document document, Runnable back) {
        try {
            activity.licenseDocument(parent + "#" + document.asset, title, LicenseCatalog.read(activity, document.asset), back);
        } catch (java.io.IOException error) {
            unavailable(activity.formPage(parent + "#" + document.asset, title, back));
        }
    }

    private void value(LinearLayout parent, String label, String value) {
        LinearLayout row = ui.row();
        row.setPadding(ui.dp(16), ui.dp(15), ui.dp(16), ui.dp(15));
        row.setMinimumHeight(ui.dp(54));
        TextView key = ui.text(label, 16, false);
        key.setPadding(0, 0, ui.dp(16), 0);
        row.addView(key);
        TextView content = ui.text(value, 15, false);
        content.setTextColor(ui.secondary);
        content.setGravity(Gravity.END);
        content.setTextIsSelectable(true);
        row.addView(content, new LinearLayout.LayoutParams(0, -2, 1));
        parent.addView(row);
    }

    private void paragraph(LinearLayout parent, String text, int color) {
        TextView view = ui.text(text, 13, false);
        view.setTextColor(color);
        view.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
        view.setLineSpacing(ui.dp(4), 1f);
        parent.addView(view);
    }

    private void external(LinearLayout parent, String title, String url) {
        actionLink(parent, title, () -> open(url));
    }

    private void actionLink(LinearLayout parent, String title, Runnable action) {
        TextView link = ui.action(title, ui.blue, action);
        link.setTextSize(15);
        link.setTypeface(android.graphics.Typeface.DEFAULT);
        link.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        link.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
        link.setMinimumHeight(ui.dp(50));
        FlPressEffect.attachInk(link, Color.TRANSPARENT, 0, false, ui.dark);
        parent.addView(link);
    }

    private void open(String url) {
        Uri uri = Uri.parse(url);
        if (!"https".equals(uri.getScheme()) && !"http".equals(uri.getScheme())) return;
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE));
        } catch (ActivityNotFoundException error) {
            activity.showToast(L10n.tr("未找到可打开链接的浏览器"), FlToastHost.Tone.WARNING);
        }
    }

    private void unavailable(LinearLayout content) {
        content.setGravity(Gravity.CENTER);
        ui.gap(content, 32);
        TextView icon = ui.text("▤", 36, false);
        icon.setTextColor(ui.secondary);
        content.addView(icon);
        ui.gap(content, 12);
        content.addView(ui.text(L10n.tr("无法读取开源许可"), 17, true));
        TextView message = ui.text(L10n.tr("应用中的许可文件缺失或损坏，请重新安装应用。"), 14, false);
        message.setGravity(Gravity.CENTER);
        message.setTextColor(ui.secondary);
        content.addView(message);
    }
}
