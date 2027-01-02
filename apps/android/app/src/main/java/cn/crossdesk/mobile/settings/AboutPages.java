package cn.crossdesk.mobile.settings;

import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import cn.crossdesk.mobile.L10n;
import cn.crossdesk.mobile.MainActivity;
import cn.crossdesk.mobile.R;
import cn.crossdesk.mobile.ui.FlPressEffect;
import cn.crossdesk.mobile.ui.FlSpinnerView;
import cn.crossdesk.mobile.ui.MobileUi;
import cn.crossdesk.mobile.ui.SuperellipseDrawable;
import cn.crossdesk.mobile.update.AppUpdateChecker;
import cn.crossdesk.mobile.update.AppUpdateInstaller;

/**
 * Mirrors the About page.
 * FlClash Settings sub-page design: brand Hero card, dedicated manual-update card with
 * FlSpinnerView + full-pill CTAs, and borderless 24dp grouped lists.
 */
public final class AboutPages {
    private final MainActivity activity;
    private final MobileUi ui;
    private final Runnable settings;
    private final AppUpdateChecker updates;
    private final AppUpdateInstaller installer;
    private TextView updateStatus, updateLink, downloadButton, checkButton;
    private LinearLayout updateRow;
    private FlSpinnerView updateSpinner;
    private View updateProgressTrack, updateProgressFill;
    private int lastDownloadButtonState = -1;

    public AboutPages(MainActivity activity, MobileUi ui, Runnable settings, AppUpdateChecker updates, AppUpdateInstaller installer) {
        this.activity = activity;
        this.ui = ui;
        this.settings = settings;
        this.updates = updates;
        this.installer = installer;
    }

    public void restore(String route) {
        show();
    }

    public void show() {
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
        updateProgressFill.setPivotX(0f);
        updateProgressFill.setScaleX(0f);
        progressBox.addView(updateProgressFill, new android.widget.FrameLayout.LayoutParams(-1, -1));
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
    }

    private String applicationVersion() {
        return activity.applicationVersion();
    }

    public void renderUpdates() {
        if (updateStatus == null) return;
        boolean hasUpdate = updates.updateAvailable();
        boolean hasPackage = hasUpdate && updates.availablePackage != null;
        updateRow.setVisibility(hasUpdate ? View.VISIBLE : View.GONE);
        downloadButton.setVisibility(hasPackage ? View.VISIBLE : View.GONE);
        if (hasUpdate) {
            String label = L10n.format("新版本可用：v{0}", updates.availableVersion);
            if (hasPackage) {
                double sizeMb = updates.availablePackage.size / (1024.0 * 1024.0);
                label += String.format(java.util.Locale.US, " (%.1f MB)", sizeMb);
            }
            updateLink.setText(label);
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
                float targetScale = pct / 100f;
                updateProgressFill.setPivotX(0f);
                if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
                    updateProgressFill.animate().scaleX(targetScale).setDuration(140).start();
                } else {
                    updateProgressFill.setScaleX(targetScale);
                }
            }
        }

        int buttonState = downloading ? 1 : verifying ? 2 : ready ? 3 : 0;
        if (downloading) {
            downloadButton.setText(L10n.format("取消下载（{0}%）", installer.progress));
        } else if (verifying) {
            downloadButton.setText(L10n.tr("正在校验安装包…"));
        } else if (ready) {
            downloadButton.setText(L10n.tr("立即覆盖安装"));
        } else {
            downloadButton.setText(L10n.tr("下载并覆盖安装"));
        }
        if (buttonState != lastDownloadButtonState) {
            lastDownloadButtonState = buttonState;
            if (downloading) {
                downloadButton.setBackground(FlPressEffect.inkDrawable(ui.destructive, ui.dp(22), true, ui.dark));
                downloadButton.setTextColor(Color.WHITE);
                downloadButton.setEnabled(true);
            } else if (verifying) {
                downloadButton.setBackground(FlPressEffect.inkDrawable(ui.inset, ui.dp(22), false, ui.dark));
                downloadButton.setTextColor(ui.secondary);
                downloadButton.setEnabled(false);
            } else {
                downloadButton.setBackground(FlPressEffect.inkDrawable(ui.primaryFill, ui.dp(22), true, ui.dark));
                downloadButton.setTextColor(Color.WHITE);
                downloadButton.setEnabled(true);
            }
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
}
