package cn.crossdesk.mobile.session;

import android.app.Dialog;
import android.content.ClipboardManager;
import android.graphics.Color;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.Supplier;
import cn.crossdesk.mobile.L10n;
import cn.crossdesk.mobile.MainActivity;
import cn.crossdesk.mobile.ui.FlDialog;
import cn.crossdesk.mobile.ui.FlPressEffect;
import cn.crossdesk.mobile.ui.FlSwitch;
import cn.crossdesk.mobile.ui.MobileUi;

/** In-session clipboard sync and manual text transfer dialog. */
public final class ClipboardDialog {
    private ClipboardDialog() {}

    public static Dialog show(MainActivity activity, MobileUi ui, NativeSession target,
                       Supplier<String> remoteClipboard, BooleanSupplier active,
                       Runnable onRefreshControls, IntConsumer onShortcut, Runnable onDismiss) {
        MobileUi dialogUi = ui.elevated();
        LinearLayout panel = activity.column();
        LinearLayout syncRow = activity.row();
        syncRow.setMinimumHeight(activity.dp(52));
        FlPressEffect.attachInk(syncRow, Color.TRANSPARENT, activity.dp(12), false, ui.dark);
        TextView syncLabel = activity.text(L10n.tr("双向自动同步文本剪贴板"), 15, true);
        syncRow.addView(syncLabel, new LinearLayout.LayoutParams(0, -2, 1));
        FlSwitch sync = new FlSwitch(dialogUi);
        sync.setContentDescription(L10n.tr("双向自动同步文本剪贴板"));
        sync.setChecked(target.clipboardSync.enabled());
        sync.setOnCheckedChangeListener((button, checked) -> {
            if (!active.getAsBoolean()) return;
            if (checked) activity.updateClipboardFocus();
            target.clipboardSync.setEnabled(checked);
            button.setChecked(target.clipboardSync.enabled(), false);
            onRefreshControls.run();
        });
        syncRow.addView(sync);
        syncRow.setClickable(true);
        syncRow.setOnClickListener(v -> sync.performClick());
        panel.addView(syncRow);
        TextView hint = activity.text(
                L10n.tr("仅本次会话。返回前台时会发送新复制的文本。远端复制的文本会覆盖本机剪贴板。"), 12, false);
        hint.setTextColor(ui.secondary);
        panel.addView(hint);
        ui.gap(panel, 10);
        EditText input = activity.field(dialogUi, L10n.tr("要发送到远端的文本"),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setSingleLine(false);
        input.setMinLines(2);
        input.setPadding(activity.dp(14), activity.dp(10), activity.dp(14), activity.dp(10));
        panel.addView(input);
        ui.gap(panel, 10);
        TextView feedback = activity.text("", 13, false);
        feedback.setTextColor(ui.secondary);
        feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        LinearLayout first = activity.row(), second = activity.row();
        panel.addView(first);
        ui.gap(panel, 8);
        panel.addView(second);
        ui.gap(panel, 6);
        panel.addView(feedback);
        addAction(activity, ui, first, L10n.tr("从本机粘贴"), () -> {
            if (!active.getAsBoolean()) return;
            try {
                String value = ClipboardSync.text(
                        activity.getSystemService(ClipboardManager.class).getPrimaryClip());
                if (!value.isEmpty()) {
                    input.setText(value);
                    feedback.setText("");
                } else {
                    feedback.setText(L10n.tr("剪贴板中没有文本"));
                }
            } catch (SecurityException denied) {
                feedback.setText(L10n.tr("无法访问剪贴板，请重试。"));
            }
        });
        addAction(activity, ui, first, L10n.tr("发送文本"), () -> {
            if (!active.getAsBoolean()) return;
            target.sendClipboard(input.getText().toString(), error -> {
                if (active.getAsBoolean()) {
                    feedback.setText(error.isEmpty() ? L10n.tr("已发送，请在远端粘贴") : error);
                }
            });
        });
        addAction(activity, ui, second, L10n.tr("粘贴到远端"), () -> {
            if (active.getAsBoolean()) onShortcut.accept(86);
        });
        addAction(activity, ui, second, L10n.tr("复制到本机"), () -> {
            if (!active.getAsBoolean()) return;
            String remoteText = remoteClipboard.get();
            if (remoteText.isEmpty()) {
                feedback.setText(L10n.tr("尚未收到远端文本"));
                return;
            }
            try {
                target.clipboardSync.copy(remoteText);
                feedback.setText(L10n.tr("已复制远端文本"));
            } catch (SecurityException denied) {
                feedback.setText(L10n.tr("复制失败，请重试"));
            }
        });
        Dialog dialog = new FlDialog(ui)
                .title(L10n.tr("剪贴板"))
                .view(panel)
                .action(L10n.tr("关闭"), FlDialog.ButtonTone.NEUTRAL, null)
                .show();
        activity.syncKeyboardCapture();
        panel.getViewTreeObserver().addOnWindowFocusChangeListener(focused -> activity.updateClipboardFocus());
        dialog.setOnDismissListener(d -> {
            onDismiss.run();
            activity.updateClipboardFocus();
            activity.syncKeyboardCapture();
        });
        return dialog;
    }

    private static void addAction(MainActivity activity, MobileUi ui, LinearLayout row,
                                  String label, Runnable action) {
        TextView button = ui.elevated().tonalButton(label, ui.blue, action);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, activity.dp(42), 1);
        if (row.getChildCount() > 0) lp.leftMargin = activity.dp(8);
        row.addView(button, lp);
    }
}
