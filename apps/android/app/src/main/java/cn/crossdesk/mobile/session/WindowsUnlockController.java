package cn.crossdesk.mobile.session;

import android.app.Dialog;
import android.graphics.Color;
import android.os.Handler;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.concurrent.ExecutorService;
import cn.crossdesk.mobile.L10n;
import cn.crossdesk.mobile.MainActivity;
import cn.crossdesk.mobile.settings.RecentConnections;
import cn.crossdesk.mobile.ui.FlDialog;
import cn.crossdesk.mobile.ui.FlPressEffect;
import cn.crossdesk.mobile.ui.FlToastHost;
import cn.crossdesk.mobile.ui.MobileUi;

/** State machine and dialog for remote Windows lock-screen credential fill/unlock. */
public final class WindowsUnlockController {
    private enum Phase { IDLE, READING, WAITING_FOR_PROMPT, FILLING, WAITING_FOR_DESKTOP }

    private final MainActivity activity;
    private final Handler mainHandler;
    private final ExecutorService credentialIo;
    private final Runnable deadline = this::timedOut;

    private Dialog dialog;
    private Phase phase = Phase.IDLE;
    private long nextRequest, request;
    private String secret = "";
    private boolean submit, remember, hasSavedPassword;

    public WindowsUnlockController(MainActivity activity, Handler mainHandler, ExecutorService credentialIo) {
        this.activity = activity;
        this.mainHandler = mainHandler;
        this.credentialIo = credentialIo;
    }

    public boolean hasSavedPassword() { return hasSavedPassword; }

    public void setHasSavedPassword(boolean saved) { hasSavedPassword = saved; }

    public boolean isDialogShowing() { return dialog != null; }

    public boolean isIdle() { return phase == Phase.IDLE; }

    public void cancelPending() {
        mainHandler.removeCallbacks(deadline);
        phase = Phase.IDLE;
        request = 0;
        secret = "";
        SessionControls controls = activity.controls();
        if (controls != null) controls.unlockProgress("");
    }

    public void dismiss() {
        cancelPending();
        if (dialog != null) {
            dialog.dismiss();
            dialog = null;
        }
    }

    public void onWaitingForVideo(boolean waiting) {
        if (waiting && phase != Phase.IDLE) cancelPending();
    }

    public void onInteractiveStageUpdated() {
        NativeSession session = activity.session();
        if (session == null) return;
        if (session.isViewOnly()) {
            dismiss();
            return;
        }
        if (!session.hasCurrentDesktopStage()) return;
        if (phase == Phase.WAITING_FOR_PROMPT && session.hasCurrentCredentialPrompt()) {
            sendCredentialFill();
        }
        if (session.isRemoteDesktopUnlocked()) {
            if (phase == Phase.WAITING_FOR_DESKTOP) {
                cancelPending();
                activity.toast(L10n.tr("Windows 已解锁"));
            } else if (phase == Phase.READING || phase == Phase.WAITING_FOR_PROMPT || dialog != null) {
                dismiss();
            }
        }
    }

    public void fillUnlock() {
        NativeSession session = activity.session();
        if (session == null || !session.acceptsRemoteInput() || phase != Phase.IDLE) return;
        if (!session.supportsCredentialFill()) {
            SessionControls controls = activity.controls();
            if (controls != null) controls.openRemoteKeyboard();
            return;
        }
        if (!hasSavedPassword) {
            openDialog();
            return;
        }
        String server = activity.serverKey(), id = activity.connectedRemote();
        long currentRequest = nextRequest = nextRequest % 0xffffffffL + 1;
        request = currentRequest;
        setPhase(Phase.READING, L10n.tr("正在读取已保存的密码…"), 4000);
        credentialIo.execute(() -> {
            String savedSecret = activity.history().savedFillPassword(server, id);
            mainHandler.post(() -> {
                if (activity.session() != session || phase != Phase.READING || request != currentRequest) return;
                cancelPending();
                if (RecentConnections.validFillPassword(savedSecret)) {
                    performFillUnlock(savedSecret, true, false);
                } else {
                    hasSavedPassword = false;
                    openDialog();
                }
            });
        });
    }

    public void openDialog() {
        NativeSession session = activity.session();
        if (session == null || !session.acceptsRemoteInput() || !session.supportsCredentialFill()
                || !session.isRemoteLocked() || phase != Phase.IDLE || dialog != null
                || activity.isFinishing()) return;
        activity.releaseKeys();
        SessionControls controls = activity.controls();
        if (controls != null) {
            controls.closeKeyboard();
            controls.cancelMouseInput();
        }
        RemoteVideoView video = activity.video();
        if (video != null) video.releaseMouse();
        MobileUi ui = activity.ui();
        boolean hasSaved = hasSavedPassword;
        MobileUi dialogUi = ui.elevated();
        LinearLayout content = activity.column();
        EditText[] passwordOut = new EditText[1];
        content.addView(activity.passwordInputRow(dialogUi, L10n.tr("Windows 锁屏密码或 PIN"), 48, passwordOut),
                ui.size(-1, -2));
        EditText password = passwordOut[0];
        password.setSaveEnabled(false);
        password.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        ui.gap(content, 8);
        CheckBox rememberBox = activity.styledCheckBox(L10n.tr("保存密码，下次点击「一键解锁」自动填入并回车"));
        rememberBox.setChecked(hasSaved);
        content.addView(rememberBox);
        TextView hint = activity.text(
                L10n.tr("本次填入后请自行按回车（Windows PIN 输满后会自动解锁）。密码加密保存在本机。"), 12, false);
        hint.setTextColor(ui.secondary);
        content.addView(hint);
        final Dialog[] holder = {null};
        if (hasSaved) {
            ui.gap(content, 8);
            TextView clearBtn = ui.action(L10n.tr("清除已保存密码"), ui.destructive, () -> {
                String server = activity.serverKey(), id = activity.connectedRemote();
                credentialIo.execute(() -> {
                    String error = activity.history().saveFillPassword(server, id, "");
                    mainHandler.post(() -> {
                        if (!error.isEmpty()) {
                            activity.showToast(error, FlToastHost.Tone.ERROR);
                            return;
                        }
                        hasSavedPassword = false;
                        SessionControls currentControls = activity.controls();
                        if (currentControls != null) currentControls.refreshUnlockPill();
                        if (holder[0] != null) holder[0].dismiss();
                        activity.toast(L10n.tr("已清除保存的锁屏密码"));
                    });
                });
            });
            FlPressEffect.attachInk(clearBtn, Color.TRANSPARENT, activity.dp(14), false, ui.dark);
            content.addView(clearBtn);
        }
        Runnable submitFillUnlock = () -> {
            String value = password.getText().toString();
            if (!RecentConnections.validFillPassword(value)) {
                activity.showToast(L10n.tr("请输入有效锁屏密码或 PIN"), FlToastHost.Tone.ERROR);
                return;
            }
            boolean save = rememberBox.isChecked();
            if (holder[0] != null) holder[0].dismiss();
            performFillUnlock(value, false, save);
        };
        password.setImeOptions(EditorInfo.IME_ACTION_DONE);
        password.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_GO) {
                submitFillUnlock.run();
                return true;
            }
            return false;
        });
        holder[0] = new FlDialog(ui)
                .title(L10n.tr("填入锁屏密码 / PIN"))
                .view(content)
                .secure(true)
                .focusInput(password)
                .action(L10n.tr("取消"), FlDialog.ButtonTone.NEUTRAL, null)
                .action(L10n.tr("填入"), FlDialog.ButtonTone.PRIMARY, false, submitFillUnlock).show();
        dialog = holder[0];
        activity.syncKeyboardCapture();
        holder[0].setOnDismissListener(d -> {
            password.setText("");
            if (dialog == holder[0]) dialog = null;
            activity.syncKeyboardCapture();
        });
    }

    public void credentialFillResult(long completedRequest, boolean applied) {
        NativeSession session = activity.session();
        if (session == null || completedRequest != request || phase != Phase.FILLING) return;
        String value = secret;
        secret = "";
        if (!applied) {
            cancelPending();
            activity.showToast(L10n.tr("电脑未确认填入，请检查远端登录框或使用远程键盘"), FlToastHost.Tone.INFO);
            return;
        }
        if (remember) {
            String server = activity.serverKey(), id = activity.connectedRemote();
            credentialIo.execute(() -> {
                String error = activity.history().saveFillPassword(server, id, value);
                mainHandler.post(() -> {
                    if (activity.session() != session) return;
                    if (!error.isEmpty()) activity.showToast(error, FlToastHost.Tone.ERROR);
                    else hasSavedPassword = true;
                    SessionControls controls = activity.controls();
                    if (controls != null) controls.refreshUnlockPill();
                });
            });
        } else if (hasSavedPassword) {
            String server = activity.serverKey(), id = activity.connectedRemote();
            credentialIo.execute(() -> {
                String error = activity.history().saveFillPassword(server, id, "");
                mainHandler.post(() -> {
                    if (activity.session() != session) return;
                    if (error.isEmpty()) hasSavedPassword = false;
                    SessionControls controls = activity.controls();
                    if (controls != null) controls.refreshUnlockPill();
                });
            });
        }
        if (session.isRemoteDesktopUnlocked()) {
            cancelPending();
            activity.toast(L10n.tr("Windows 已解锁"));
        } else if (submit) {
            setPhase(Phase.WAITING_FOR_DESKTOP, L10n.tr("等待 Windows 解锁…"), 6000);
        } else {
            cancelPending();
            activity.toast(L10n.tr("已填入，请按回车或等待 Windows 验证"));
        }
    }

    private void performFillUnlock(String value, boolean shouldSubmit, boolean shouldRemember) {
        NativeSession session = activity.session();
        if (!activity.isResumedForUnlock() || session == null || !session.acceptsRemoteInput()
                || !session.supportsCredentialFill() || !session.hasCurrentDesktopStage()
                || !session.isRemoteLocked()) {
            activity.showToast(L10n.tr("未确认 Windows 登录界面，请使用远程键盘"), FlToastHost.Tone.INFO);
            return;
        }
        request = nextRequest = nextRequest % 0xffffffffL + 1;
        secret = value;
        submit = shouldSubmit;
        remember = shouldRemember;
        if (session.hasCurrentCredentialPrompt()) {
            sendCredentialFill();
        } else {
            setPhase(Phase.WAITING_FOR_PROMPT, L10n.tr("正在等待登录框…"), 4000);
            session.chord(0x20, new int[0], true);
        }
    }

    private void setPhase(Phase nextPhase, String label, long timeoutMs) {
        phase = nextPhase;
        SessionControls controls = activity.controls();
        if (controls != null) controls.unlockProgress(label);
        mainHandler.removeCallbacks(deadline);
        mainHandler.postDelayed(deadline, timeoutMs);
    }

    private void timedOut() {
        String error = phase == Phase.READING ? L10n.tr("已保存密码无法读取，请重新输入")
                : phase == Phase.WAITING_FOR_PROMPT ? L10n.tr("未能打开登录框，请使用远程键盘")
                : L10n.tr("尚未确认解锁，请查看远端屏幕");
        cancelPending();
        activity.showToast(error, FlToastHost.Tone.INFO);
    }

    private void sendCredentialFill() {
        NativeSession session = activity.session();
        setPhase(Phase.FILLING, L10n.tr("正在填入…"), 5000);
        if (session == null || !session.credentialFill(request, secret, submit)) {
            credentialFillResult(request, false);
        }
    }
}
