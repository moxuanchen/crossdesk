package cn.crossdesk.mobile.session;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.view.*;
import android.view.animation.PathInterpolator;
import android.widget.*;
import java.io.File;
import java.util.function.IntConsumer;
import cn.crossdesk.mobile.BuildConfig;
import cn.crossdesk.mobile.L10n;
import cn.crossdesk.mobile.R;
import cn.crossdesk.mobile.files.FileUi;
import cn.crossdesk.mobile.files.RemoteFileList;
import cn.crossdesk.mobile.files.SessionFileList;
import cn.crossdesk.mobile.files.SessionFiles;
import cn.crossdesk.mobile.input.PointerSensitivityControl;
import cn.crossdesk.mobile.input.RemoteKeyboard;
import cn.crossdesk.mobile.input.VirtualMouseBar;
import cn.crossdesk.mobile.input.VirtualMousePreference;
import cn.crossdesk.mobile.ui.FlDialog;
import cn.crossdesk.mobile.ui.FlLiquidGlass;
import cn.crossdesk.mobile.ui.FlPressEffect;
import cn.crossdesk.mobile.ui.FlSpinnerView;
import cn.crossdesk.mobile.ui.MobileUi;
import cn.crossdesk.mobile.ui.SegmentedControl;
import cn.crossdesk.mobile.ui.SuperellipseDrawable;

/** Safe-area overlay: a draggable 54 dp orb, an adaptive menu and a docked keyboard. */
@android.annotation.SuppressLint("ViewConstructor")
public final class SessionControls extends FrameLayout {
    public interface Actions {
        void disconnect(); void display(); void clipboard(); void key(int code);
        default void cancelConnection() { disconnect(); }
        default void retryVideo() { }
        void chord(int code,int[] modifiers); void shortcut(int code); void text(String value); void mute();
        /** Toggles the virtual mouse bar and saves the choice for later sessions. */
        void virtualMouse();
        // Manual screen rotation toggle (follows system auto-rotate setting otherwise).
        void rotateScreen();
        default boolean layoutTextEnabled() { return false; }
        default boolean textEdit(int deletions,String value){return false;}
        void videoSettings(int field,int value);
        void retryVideoSettings();
        default void displayResolution(RemoteDisplayResolutions.Mode mode) { }
        void sendFile(); void saveFile(File file); void secureAttention();
        default void releasePhysicalKeys() { }
        default void toggleMicrophone() { }
        default void togglePrivacy() { }
        // [custom] UU-Remote-style PIN/password fill unlock actions.
        default void fillUnlock() { }
        default void editFillUnlock() { }
        default boolean hasSavedFillUnlock() { return false; }
    }
    private final MobileUi ui;
    private final Actions actions;
    private final FrameLayout orb, orbFace;
    private final LinearLayout waiting;
    private final TextView waitingTitle, waitingMessage, waitingRetry, waitingExit;
    private final FlSpinnerView waitingSpinner;
    private boolean waitingVisible;
    private View shield;
    private LinearLayout menu;
    private final RemoteKeyboard keyboard;
    private final IntConsumer keyboardInsetChanged;
    private VirtualMouseBar mouseBar;
    private boolean mouseVisible = true, pictureInPicture;
    private ScrollView menuScroll;
    private int menuColumns=3;
    private final ViewTreeObserver.OnGlobalLayoutListener legacyKeyboardLayout=this::legacyKeyboardLayout;
    private void legacyKeyboardLayout(){
        if(android.os.Build.VERSION.SDK_INT>=30)return;
        android.graphics.Rect visible=new android.graphics.Rect();getWindowVisibleDisplayFrame(visible);
        int height=Math.max(0,getRootView().getHeight()-visible.bottom);
        keyboardInsets(height,height>ui.dp(80),0);
    }
    private TextView videoFeedback,resolutionButton,resolutionFeedback;
    private RemoteDisplayResolutions resolutions=new RemoteDisplayResolutions();
    private int resolutionDisplay;
    private android.app.Dialog resolutionDialog;
    private RemotePrivacyScreen privacy=new RemotePrivacyScreen();
    private final LinearLayout privacyNotice;
    private final TextView privacyNoticeText;
    private TextView viewOnlyNotice;
    private int videoBottom;
    private View privacyButton;
    private MobileUi.Icon privacyIcon;
    private TextView privacyFeedback,privacyCaption;
    private final LinearLayout unlockPill;
    private final LinearLayout unlockPrimary;
    private final MobileUi.Icon unlockPillIcon;
    private final TextView unlockPillLabel;
    private final FrameLayout unlockPillEdit, unlockPillKeyboard;
    private String unlockProgress = "";
    private TextView sendLabel, receiveLabel, transferButton;
    private SessionFileList fileList;
    private RemoteFileList remoteList;

    public void closeFileBrowser() {
        if (remoteList != null) closeMenu();
    }

    public void fileBrowserChanged(org.json.JSONObject event) {
        if (remoteList != null) remoteList.receive(event);
    }
    private String menuPage="controls";
    private int lastPrivacyButtonState = -1;
    private int lastMenuViewportW = -1, lastMenuViewportH = -1;
    private boolean menuMeasureDirty = true;
    private RemoteNetworkStatistics.Snapshot network=new RemoteNetworkStatistics().snapshot(0);
    private RemoteVideoSettings settings=new RemoteVideoSettings(1);
    private final java.util.List<SettingRow> settingRows=new java.util.ArrayList<>();
    private TextView[][] trafficCells;
    private LinearLayout[] trafficRows;
    private static final int CONNECTION_MODE = 4, LOCAL_ENDPOINT = 5, REMOTE_ENDPOINT = 6, ENCRYPTION = 7;
    private TextView[] networkDetails;
    private boolean endpointsExpanded;
    private View encryptionLock,encryptionOpen;
    private boolean muted;
    private boolean orbDockedLeft, orbDragging, orbPressed, orbHovered, orbIdle;
    private float orbDragX, orbY;
    private final Runnable hideIdleOrb = () -> setOrbIdle(true);
    public SessionControls(Context context,MobileUi ui,IntConsumer keyboardInsetChanged,Actions actions){
        super(context);this.ui=ui;this.actions=actions;
        this.keyboardInsetChanged = keyboardInsetChanged;
        keyboard=new RemoteKeyboard(context,ui,actions,()->{requestLayout();positionMouse();});
        addView(keyboard,new LayoutParams(-1,ui.dp(44),Gravity.BOTTOM));
        // This container must remain transparent to remote touch outside its controls.
        waiting = ui.column();
        waiting.setGravity(Gravity.CENTER);
        waiting.setPadding(ui.dp(22), ui.dp(22), ui.dp(22), ui.dp(18));
        waiting.setBackground(sessionStatusBackground());
        SuperellipseDrawable.clipView(waiting, ui.dp(20));
        waiting.setClickable(true);
        waiting.setVisibility(GONE);
        // [custom] Spinner and caption share one row so the connecting card reads as a
        // single headline instead of a stack of separate blocks.
        LinearLayout waitingHead = ui.row();
        waitingHead.setGravity(Gravity.CENTER);
        waitingSpinner = new FlSpinnerView(context, Color.WHITE);
        LinearLayout.LayoutParams spinnerLayout = ui.size(22, 22);
        spinnerLayout.setMarginEnd(ui.dp(10));
        waitingHead.addView(waitingSpinner, spinnerLayout);
        waitingTitle = ui.text("", 18, true);
        waitingTitle.setTextColor(Color.WHITE);
        waitingTitle.setGravity(Gravity.CENTER);
        waitingTitle.setMaxWidth(ui.dp(248));
        if (android.os.Build.VERSION.SDK_INT >= 28) waitingTitle.setAccessibilityHeading(true);
        waitingHead.addView(waitingTitle, ui.size(-2, -2));
        waiting.addView(waitingHead);
        ui.gap(waiting, 6);
        waitingMessage = ui.text("", 14, false);
        waitingMessage.setTextColor(0xFFD4D6DA);
        waitingMessage.setGravity(Gravity.CENTER);
        waitingMessage.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        waitingMessage.setMaxWidth(ui.dp(280));
        waitingMessage.setVisibility(GONE);
        waiting.addView(waitingMessage);
        ui.gap(waiting, 12);
        waitingRetry = ui.action(L10n.tr("重试画面"), Color.WHITE, actions::retryVideo);
        waitingRetry.setTextSize(14);
        waitingRetry.setMinHeight(ui.dp(42));
        waitingRetry.setBackground(FlPressEffect.inkDrawable(ui.primaryFill, ui.dp(21), true, true));
        FlPressEffect.attachTint(waitingRetry, true);
        waitingRetry.setVisibility(GONE);
        LinearLayout.LayoutParams retryLp = ui.size(-1, 42);
        retryLp.bottomMargin = ui.dp(8);
        waiting.addView(waitingRetry, retryLp);
        waitingExit = ui.action(L10n.tr("取消连接"), 0xFFE6E8EC, actions::cancelConnection);
        waitingExit.setTextSize(14);
        waitingExit.setMinHeight(ui.dp(42));
        waitingExit.setBackground(FlPressEffect.inkDrawable(0x22FFFFFF, ui.dp(21), false, true));
        FlPressEffect.attachTint(waitingExit, true);
        waiting.addView(waitingExit, ui.size(-1, 42));
        LayoutParams waitingLayout = new LayoutParams(-2, -2, Gravity.CENTER);
        waitingLayout.setMargins(ui.dp(18), ui.dp(12), ui.dp(18), ui.dp(12));
        addView(waiting, waitingLayout);
        privacyNotice = ui.row();
        privacyNotice.setBackground(ui.background(0xF224262A, 20));
        privacyNotice.setPadding(ui.dp(16), 0, 0, 0);
        // Taps on the warning must not reach the remote desktop behind it.
        privacyNotice.setClickable(true);
        privacyNotice.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        privacyNoticeText = ui.text("", 14, false);
        privacyNotice.addView(ui.icon("eye", 0xFFFFC56D), ui.size(20, 20));
        privacyNoticeText.setTextColor(Color.WHITE);
        privacyNoticeText.setPadding(ui.dp(10), ui.dp(9), 0, ui.dp(9));
        privacyNoticeText.setMaxWidth(ui.dp(420));
        privacyNoticeText.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        privacyNotice.addView(privacyNoticeText, new LinearLayout.LayoutParams(0, -2, 1));
        View dismissNotice = ui.ghostIconButton("close", L10n.tr("知道了"), 0xFFD4D6DA, 18,
                () -> privacyNotice.setVisibility(GONE));
        privacyNotice.addView(dismissNotice, ui.size(44, 44));
        LayoutParams noticeLayout = new LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        noticeLayout.setMargins(ui.dp(12), 0, ui.dp(12), 0);
        privacyNotice.setVisibility(GONE);
        addView(privacyNotice, noticeLayout);
        // [custom] Floating lock-screen fill/unlock capsule at top-center while Windows is locked.
        unlockPill = ui.row();
        unlockPill.setGravity(Gravity.CENTER_VERTICAL);
        unlockPill.setBackground(sessionStatusBackground());
        unlockPill.setPadding(ui.dp(14), ui.dp(6), ui.dp(8), ui.dp(6));
        unlockPill.setClickable(true);
        unlockPill.setFocusable(false);
        unlockPrimary = ui.row();
        unlockPrimary.setGravity(Gravity.CENTER_VERTICAL);
        unlockPrimary.setPadding(0, ui.dp(2), ui.dp(4), ui.dp(2));
        unlockPrimary.setClickable(true);
        unlockPrimary.setFocusable(false);
        unlockPrimary.setOnClickListener(v -> actions.fillUnlock());
        unlockPillIcon = ui.icon("key", Color.WHITE);
        unlockPrimary.addView(unlockPillIcon, ui.size(16, 16));
        unlockPillLabel = ui.text(L10n.tr("填入解锁"), 13, true);
        unlockPillLabel.setTextColor(Color.WHITE);
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(-2, -2);
        labelLp.leftMargin = ui.dp(6);
        unlockPrimary.addView(unlockPillLabel, labelLp);
        unlockPill.addView(unlockPrimary);
        unlockPillKeyboard = new FrameLayout(context);
        unlockPillKeyboard.setContentDescription(L10n.tr("键盘"));
        unlockPillKeyboard.setClickable(true);
        unlockPillKeyboard.setFocusable(false);
        unlockPillKeyboard.setBackground(FlPressEffect.inkDrawable(Color.TRANSPARENT, ui.dp(20), false, true));
        unlockPillKeyboard.addView(ui.icon("keyboard", 0xFFD4D6DA), new LayoutParams(ui.dp(15), ui.dp(15), Gravity.CENTER));
        unlockPillKeyboard.setOnClickListener(v -> toggleKeyboard());
        LinearLayout.LayoutParams kbLp = ui.size(40, 40);
        kbLp.setMarginStart(ui.dp(4));
        unlockPill.addView(unlockPillKeyboard, kbLp);
        unlockPillEdit = new FrameLayout(context);
        unlockPillEdit.setContentDescription(L10n.tr("修改锁屏密码"));
        unlockPillEdit.setClickable(true);
        unlockPillEdit.setFocusable(false);
        unlockPillEdit.setBackground(FlPressEffect.inkDrawable(Color.TRANSPARENT, ui.dp(20), false, true));
        unlockPillEdit.addView(ui.icon("settings", 0xFFD4D6DA), new LayoutParams(ui.dp(16), ui.dp(16), Gravity.CENTER));
        unlockPillEdit.setOnClickListener(v -> actions.editFillUnlock());
        LinearLayout.LayoutParams editLp = ui.size(40, 40);
        editLp.setMarginStart(ui.dp(2));
        unlockPill.addView(unlockPillEdit, editLp);
        LayoutParams unlockLayout = new LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        unlockLayout.setMargins(ui.dp(12), ui.dp(14), ui.dp(12), 0);
        unlockPill.setVisibility(GONE);
        addView(unlockPill, unlockLayout);
        orb = new FrameLayout(context);
        orb.setContentDescription(L10n.tr("展开远程控制菜单"));
        orb.setFocusable(true);
        orb.setVisibility(GONE);
        orb.setClipChildren(false);
        addView(orb, new LayoutParams(ui.dp(54), ui.dp(54)));
        // [custom] True circular floating orb with crisp solid platter, cropped brand emblem,
        // single circular outline shadow, and zero translucent ghost background.
        orbFace = new FrameLayout(context);
        orbFace.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        android.graphics.drawable.GradientDrawable orbBg = new android.graphics.drawable.GradientDrawable();
        orbBg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        orbBg.setColor(Color.WHITE);
        orbBg.setStroke(Math.max(1, ui.dp(1.25f)), ui.dark ? 0x44FFFFFF : 0x26000000);
        orbFace.setBackground(orbBg);
        orbFace.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline outline) {
                outline.setOval(0, 0, v.getWidth(), v.getHeight());
            }
        });
        orbFace.setClipToOutline(true);
        orbFace.setElevation(ui.dp(6));
        orb.addView(orbFace, new LayoutParams(ui.dp(48), ui.dp(48), Gravity.CENTER));
        ImageView brand = new ImageView(context);
        brand.setImageResource(R.drawable.mobile_brand);
        brand.setScaleType(ImageView.ScaleType.CENTER_CROP);
        // Slightly zoom inside the 48dp clipped circle so the PNG's baked-in outer drop shadow is cropped out cleanly.
        brand.setScaleX(1.14f);
        brand.setScaleY(1.14f);
        brand.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        orbFace.addView(brand, new LayoutParams(-1, -1));
        drag(orb,orb,()->{if(menu==null)openMenu("controls");else closeMenu();});
        orbY = ui.dp(17);
        orb.setOnHoverListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_HOVER_ENTER ||
                    event.getActionMasked() == MotionEvent.ACTION_HOVER_EXIT) {
                orbHovered = event.getActionMasked() == MotionEvent.ACTION_HOVER_ENTER;
                updateOrbIdleTimer();
            }
            return false;
        });
    }
    private String hostPlatform = "";
    public void setHostPlatform(String platform){
        hostPlatform = platform == null ? "" : platform;
        keyboard.setPlatform(platform);
        refreshUnlockPill();
    }
    private NativeSession gameSession;
    private RemoteVideoView gameVideo;
    private SharedPreferences inputDefaults;

    public void attachGamePad(NativeSession session, RemoteVideoView video, SharedPreferences defaults) {
        gameSession = session;
        gameVideo = video;
        inputDefaults = defaults;
        refreshTouchCapability();
        video.setStreamFrameRate(settings.applied.frameRate);
        refreshUnlockPill();
    }
    public void refreshTouchCapability() {
        if (gameVideo == null) return;
        // Disable native touch so finger and stylus always stay in relative mouse-pointer mode.
        gameVideo.setNativeTouch(false);
        positionMouse();
        if (menu != null && menuPage.equals("controls")) openMenu("controls");
    }
    private android.graphics.drawable.Drawable sessionStatusBackground() {
        // [custom] In-activity overlays above a video SurfaceView have no window blur; keep high frosted opacity.
        return ui.liquidGlass
                ? new FlLiquidGlass.GlassDrawable(true, ui.dp(20), ui.density, 0xFF24262A, false)
                : ui.background(0xEB24262A, 20);
    }
    public void showViewOnlyNotice() {
        hideViewOnlyNotice();
        TextView notice = ui.text(L10n.tr("当前处于仅观看模式"), 20, false);
        notice.setGravity(Gravity.CENTER);
        notice.setTextColor(Color.WHITE);
        notice.setBackground(sessionStatusBackground());
        notice.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12));
        LayoutParams layout = new LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        layout.setMargins(ui.dp(16), ui.dp(64), ui.dp(16), 0);
        addView(notice, layout);
        viewOnlyNotice = notice;
        notice.postDelayed(this::hideViewOnlyNotice, 3000);
    }
    private void hideViewOnlyNotice() {
        if (viewOnlyNotice == null) return;
        removeView(viewOnlyNotice);
        viewOnlyNotice = null;
    }
    private void toggleViewOnly() {
        if (gameSession == null) return;
        boolean enable = !gameSession.isViewOnly();
        actions.releasePhysicalKeys();
        if (enable) closeMenu();
        closeKeyboard();
        cancelMouseInput();
        gameSession.setViewOnly(enable);
        if (!enable) hideViewOnlyNotice();
        gameVideo.updateGestureExclusion();
        refreshTouchCapability();
        refreshUnlockPill();
    }
    public void attachMouseBar(FrameLayout safeArea, int controlsIndex, VirtualMouseBar bar) {
        mouseBar=bar;
        // Keep the bar above the video for split touch, and below the orb and menu.
        safeArea.addView(bar,controlsIndex,new FrameLayout.LayoutParams(ui.dp(VirtualMouseBar.WIDTH_DP),ui.dp(VirtualMouseBar.HEIGHT_DP),Gravity.TOP|Gravity.LEFT));
        drag(bar.dragHandle,bar,null);
        bar.setVisibility(GONE);
    }
    public void cancelMouseInput(){if(gameVideo!=null)gameVideo.releaseMouse();if(mouseBar!=null)mouseBar.cancelInput();}
    public void setPictureInPicture(boolean value){
        pictureInPicture=value;
        if(value){cancelMouseInput();closeMenu();closeKeyboard();}
        setVisibility(value?GONE:VISIBLE);positionMouse();updateOrbIdleTimer();refreshUnlockPill();
    }
    private void toggleMouse(){cancelMouseInput();closeMenu();actions.virtualMouse();}
    /** The preference is owned by the activity so the settings page shares it. */
    public void setVirtualMouseVisible(boolean value){if(mouseVisible==value)return;mouseVisible=value;positionMouse();}
    private void positionMouse(){
        if(mouseBar==null)return;
        boolean visible = gameSession != null && !gameSession.isViewOnly() &&
                VirtualMousePreference.shown(mouseVisible, pictureInPicture, waiting.getVisibility() != GONE);
        if (!visible) {
            if (mouseBar.getVisibility() == VISIBLE) cancelMouseInput();
            mouseBar.setVisibility(GONE);
            gameVideo.positionMouseBar(null, 0, 0);
            return;
        }
        float height = ui.dp(gameVideo.mouseBarHeightDp());
        float maxY = getHeight() - height - ui.dp(8);
        gameVideo.positionMouseBar(mouseBar, getWidth() - ui.dp(VirtualMouseBar.WIDTH_DP + 8), maxY);
        // Keep the pointer and viewport geometry while the panel temporarily hides the bar.
        mouseBar.setVisibility(menu == null ? VISIBLE : INVISIBLE);
    }
    public void refreshSessionControls() { if (menu != null && menuPage.equals("controls")) openMenu("controls"); }
    public void setMuted(boolean value){muted=value;if(menu!=null&&menuPage.equals("controls"))openMenu("controls");}
    public boolean acceptsTouchpadScroll() { return menu == null && waiting.getVisibility() == GONE; }
    public boolean acceptsRemappedMouseButton() {
        return acceptsTouchpadScroll() && !keyboard.isOpen();
    }
    public boolean menuOpen() { return menu != null; }
    public boolean dismissPanelOnBack() {
        if (remoteList != null) openMenu("files");
        else if (menuOpen()) closeMenu();
        else if (keyboard.isOpen()) closeKeyboard();
        else return false;
        return true;
    }
    public void connectionProgress(boolean visible, boolean connecting, String message, boolean retry) {
        boolean wasVisible = waiting.getVisibility() == VISIBLE;
        if (visible) {
            waitingVisible = true;
            waiting.animate().cancel();
            if (!wasVisible) {
                closeMenu();
                closeKeyboard();
            }
            if (!wasVisible || waiting.getAlpha() < 1f) {
                waiting.setVisibility(VISIBLE);
                if (ValueAnimator.areAnimatorsEnabled()) {
                    if (!wasVisible) waiting.setAlpha(0f);
                    waiting.animate().alpha(1f).setDuration(180).start();
                } else {
                    waiting.setAlpha(1f);
                }
            }
            orb.setVisibility(GONE);
            String title = L10n.tr(connecting ? "正在连接" : "等待远端画面");
            if (!android.text.TextUtils.equals(waitingTitle.getText(), title)) waitingTitle.setText(title);
            String safeMessage = message == null ? "" : message;
            if (!android.text.TextUtils.equals(waitingMessage.getText(), safeMessage)) waitingMessage.setText(safeMessage);
            waitingMessage.setVisibility(safeMessage.isEmpty() ? GONE : VISIBLE);
            waitingSpinner.setVisibility(retry ? GONE : VISIBLE);
            waitingRetry.setVisibility(retry ? VISIBLE : GONE);
            String exit = L10n.tr(connecting ? "取消连接" : "断开连接");
            if (!android.text.TextUtils.equals(waitingExit.getText(), exit)) waitingExit.setText(exit);
        } else {
            waitingVisible = false;
            if (wasVisible && ValueAnimator.areAnimatorsEnabled()) {
                waiting.animate().cancel();
                waiting.animate().alpha(0f).setDuration(160).withEndAction(() -> {
                    if (waitingVisible) return;
                    waiting.setVisibility(GONE);
                    waiting.setAlpha(1f);
                    positionMouse();
                    refreshUnlockPill();
                }).start();
            } else {
                waiting.setVisibility(GONE);
                waiting.setAlpha(1f);
            }
            orb.setVisibility(VISIBLE);
        }
        positionMouse();
        updateOrbIdleTimer();
        refreshUnlockPill();
    }
    public void resetVideoStatistics(){statistics(new RemoteNetworkStatistics.Snapshot(network.report,0,0,0,Double.NaN,network.rtt,network.remoteEncoder,network.localDecoder,network.host,network.captureMethod));}
    public void statistics(RemoteNetworkStatistics.Snapshot value){network=value;renderNetwork();}
    public void videoSettings(RemoteVideoSettings value){
        settings=value;
        if(gameVideo!=null)gameVideo.setStreamFrameRate(value.applied.frameRate);
        renderVideoSettings();
    }
    public void displayResolutions(RemoteDisplayResolutions value,int display){resolutions=value;resolutionDisplay=display;renderResolutions();}
    public void privacyScreen(RemotePrivacyScreen value){privacy=value;renderPrivacy();}
    public void videoBottomChanged(int bottom) {
        if (bottom == videoBottom) return;
        videoBottom = bottom;
        positionPrivacyNotice();
    }

    private void positionPrivacyNotice() {
        if (privacyNotice.getVisibility() != VISIBLE || privacyNotice.getHeight() == 0) return;
        int gap = ui.dp(12);
        int limit = keyboard.isOpen() ? keyboard.getTop() : getHeight();
        int lowestTop = limit - privacyNotice.getHeight() - gap;
        // Use the letterbox below the video when available, or overlay its lower edge.
        float y = videoBottom > 0 ? Math.min(videoBottom + gap, lowestTop) : lowestTop;
        y = aboveOverlappingControl(y, mouseBar, gap);
        y = aboveOverlappingControl(y, orb, gap);
        privacyNotice.setY(Math.max(0, y));
    }

    private float aboveOverlappingControl(float y, View control, int gap) {
        if (control != null && control.getVisibility() == VISIBLE &&
                privacyNotice.getRight() > control.getX() && privacyNotice.getLeft() < control.getX() + control.getWidth() &&
                y + privacyNotice.getHeight() > control.getY() && y < control.getY() + control.getHeight()) {
            return control.getY() - privacyNotice.getHeight() - gap;
        }
        return y;
    }
    public void filesChanged() {
        if (gameSession == null) return;
        if (fileList != null) fileList.notifyDataSetChanged();
        if (transferButton == null) return;
        SessionFiles files = gameSession.files;
        transferLabel(sendLabel, files.sendStatus());
        transferLabel(receiveLabel, files.receiveStatus());
        SessionFiles.Transfer only = files.size() == 1 ? files.get(0) : null;
        String title = files.size() == 0 ? "" : L10n.tr("文件传输") + " (" + files.size() + ")";
        if (only != null && only.canSave())
            title = L10n.tr(only.state == SessionFiles.State.SAVE_FAILED ? "重试" : "保存收到的文件");
        transferLabel(transferButton, title);
    }

    private void showTransfers() {
        SessionFiles files = gameSession.files;
        if (files.size() == 1 && files.get(0).canSave()) actions.saveFile(files.get(0).file);
        else if (files.size() > 0) openMenu("files");
    }

    private void transferLabel(TextView label, String status) {
        if (!status.contentEquals(label.getText())) label.setText(status);
        label.setVisibility(status.isEmpty() ? GONE : VISIBLE);
    }

    private static final PathInterpolator MENU_OUT = new PathInterpolator(0.4f, 0f, 1f, 1f);
    private static final PathInterpolator ORB_SNAP = new PathInterpolator(0.22f, 1f, 0.36f, 1f);
    private static final android.view.animation.DecelerateInterpolator ORB_IDLE_DECEL = new android.view.animation.DecelerateInterpolator();

    private void closeMenu(){closeMenu(true, true);}
    private void closeMenu(boolean restoreMouse){closeMenu(restoreMouse, false);}
    private void closeMenu(boolean restoreMouse, boolean animateExit){
        if (remoteList != null) { remoteList.close(); remoteList = null; }
        if (resolutionDialog != null) { resolutionDialog.dismiss(); resolutionDialog = null; }
        resolutionButton = resolutionFeedback = null;
        final LinearLayout closingMenu = menu;
        final View closingShield = shield;
        menu = null;
        shield = null;
        menuScroll = null;
        if (closingMenu != null) {
            closingMenu.animate().cancel();
            if (animateExit && ValueAnimator.areAnimatorsEnabled()) {
                closingMenu.animate().alpha(0f).scaleX(0.94f).scaleY(0.94f).setDuration(150)
                        .setInterpolator(MENU_OUT).withEndAction(() -> removeView(closingMenu)).start();
            } else {
                removeView(closingMenu);
            }
        }
        if (closingShield != null) {
            closingShield.setClickable(false);
            closingShield.setOnClickListener(null);
            closingShield.animate().cancel();
            if (animateExit && ValueAnimator.areAnimatorsEnabled()) {
                closingShield.animate().alpha(0f).setDuration(150)
                        .setInterpolator(MENU_OUT).withEndAction(() -> removeView(closingShield)).start();
            } else {
                removeView(closingShield);
            }
        }
        videoFeedback = sendLabel = receiveLabel = transferButton = null;
        fileList = null;
        privacyFeedback = privacyCaption = null;
        privacyButton = null;
        privacyIcon = null;
        trafficCells = null;
        trafficRows = null;
        networkDetails = null;
        encryptionLock = encryptionOpen = null;
        settingRows.clear();
        orb.setContentDescription(L10n.tr("展开远程控制菜单"));
        if (restoreMouse) positionMouse();
        updateOrbIdleTimer();
    }
    private void openMenu(String page){
        boolean firstOpen = menu == null;
        cancelMouseInput();
        closeMenu(false);menuPage=page;
        lastPrivacyButtonState = -1;
        menuMeasureDirty = true;
        shield=new View(getContext());
        // [custom] Subtle scrim separates the floating menu cleanly from bright remote desktops.
        shield.setBackgroundColor(0x38000000);
        shield.setOnClickListener(v->closeMenu());addView(shield,new LayoutParams(-1,-1));
        MobileUi panelUi = ui.elevated();
        menu=ui.column();menu.setPadding(ui.dp(14),ui.dp(14),ui.dp(14),ui.dp(14));
        // [custom] No window blur exists for in-activity panels over video; use crisp high-opacity frosted
        // surface without elevation shadow bleed behind translucent alpha.
        if (ui.liquidGlass) {
            menu.setBackground(panelUi.glassSurface(panelUi.card, 26, 0, false));
        } else {
            SuperellipseDrawable solid = new SuperellipseDrawable(panelUi.card, ui.dp(26));
            solid.setStroke(Math.max(1, ui.dp(0.75f)), panelUi.dividerColor);
            menu.setBackground(solid);
        }
        SuperellipseDrawable.clipView(menu, ui.dp(26));
        menu.setClickable(true);
        menu.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout header=ui.row();
        if (!page.equals("controls")) {
            boolean browser = page.equals("browser");
            LinearLayout.LayoutParams backLp = ui.size(36, 36);
            backLp.rightMargin = ui.dp(4);
            header.addView(panelUi.ghostIconButton("back", L10n.tr(browser ? "文件传输" : "返回控制栏"),
                    panelUi.ink, 18, () -> openMenu(browser ? "files" : "controls")), backLp);
        }
        String label = switch (page) {
            case "controls" -> "已连接";
            case "video" -> "画面设置";
            case "browser" -> "远端文件";
            case "files" -> "文件传输";
            default -> "网络状态";
        };
        boolean filePage = page.equals("files") || page.equals("browser");
        if (page.equals("controls")) {
            View statusDot = new View(getContext());
            statusDot.setBackground(ui.background(ui.green, 4));
            LinearLayout.LayoutParams dotLp = ui.size(8, 8);
            dotLp.leftMargin = ui.dp(4);
            dotLp.rightMargin = ui.dp(7);
            header.addView(statusDot, dotLp);
        }
        TextView title = ui.text(L10n.tr(label), filePage ? 17 : 15, true);
        header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        header.addView(panelUi.ghostIconButton("close",L10n.tr("关闭控制栏"),panelUi.secondary,18,this::closeMenu),ui.size(36,36));
        menu.addView(header);ui.gap(menu,9);
        if(page.equals("video")){videoFeedback=ui.text("",12,false);videoFeedback.setOnClickListener(v -> actions.retryVideoSettings());videoFeedback.setPadding(0,0,0,ui.dp(9));menu.addView(videoFeedback);}
        LinearLayout body = ui.column();
        if (page.equals("browser")) {
            remoteList = new RemoteFileList(panelUi, menu, gameSession, () -> openMenu("files"));
        } else if (page.equals("files")) {
            if (!gameSession.isViewOnly()) {
                LinearLayout buttons = ui.row();
                buttons.addView(FileUi.button(panelUi, "upload", L10n.tr("发送文件"), panelUi.blue,
                        FileUi.tint(panelUi.blue), actions::sendFile), new LinearLayout.LayoutParams(0, ui.dp(50), 1));
                buttons.addView(new View(getContext()), ui.size(10, 1));
                int teal = FileUi.teal(panelUi);
                buttons.addView(FileUi.button(panelUi, "display", L10n.tr("远端文件"), teal,
                        FileUi.tint(teal), () -> openMenu("browser")), new LinearLayout.LayoutParams(0, ui.dp(50), 1));
                menu.addView(buttons);
                ui.gap(menu, 8);
            }
            fileList = new SessionFileList(panelUi, gameSession.files, actions::saveFile,
                    gameSession.isViewOnly() ? null : gameSession::retryFile);
            fileList.attach(menu);
        } else {
            menuScroll = new ScrollView(getContext());
            menu.addView(menuScroll, new LinearLayout.LayoutParams(-1, 0, 1));
            menuScroll.addView(body);
            if (page.equals("network")) {
                // Reserve the scrollbar's width plus a gap before right-aligned statistics.
                menuScroll.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_INSET);
                body.setPadding(0, 0, ui.dp(6), 0);
            }
        }
        if(page.equals("controls")){
            boolean viewOnly = gameSession != null && gameSession.isViewOnly();
            boolean inverted = inputDefaults != null && inputDefaults.getBoolean(VirtualMousePreference.INVERT_WHEEL_KEY, false);
            java.util.List<ControlTile> visibleControls = new java.util.ArrayList<>();
            if (gameSession != null) {
                visibleControls.add(new ControlTile(L10n.tr("仅观看"), "monitor_eye", viewOnly, false, this::toggleViewOnly));
            }
            if (!viewOnly) {
                visibleControls.add(new ControlTile(L10n.tr("键盘"), "keyboard", false, false, () -> { closeMenu(); toggleKeyboard(); }));
                visibleControls.add(new ControlTile(mouseVisible ? L10n.tr("收起鼠标") : L10n.tr("虚拟鼠标"), "mouse", false, false, this::toggleMouse));
                if (gameSession != null && gameSession.supportsCredentialFill() && gameSession.isRemoteLocked())
                    visibleControls.add(new ControlTile(L10n.tr("填入密码"), "key", false, false, () -> { closeMenu(); actions.editFillUnlock(); }));
                if (gameVideo != null) {
                    visibleControls.add(new ControlTile(L10n.tr("翻转滚轮方向"), "invert_wheel", inverted, false, () -> {
                        gameVideo.setInvertWheel(!inverted);
                        inputDefaults.edit().putBoolean(VirtualMousePreference.INVERT_WHEEL_KEY, !inverted).apply();
                        openMenu("controls");
                    }));
                }
            }
            visibleControls.add(new ControlTile(L10n.tr("显示器"), "display", false, false, actions::display));
            visibleControls.add(new ControlTile(L10n.tr("画面设置"), "sliders", false, false, () -> openMenu("video")));
            visibleControls.add(new ControlTile(L10n.tr("旋转屏幕"), "rotate", false, false, () -> { closeMenu(); actions.rotateScreen(); }));
            visibleControls.add(new ControlTile(muted ? L10n.tr("静音") : L10n.tr("声音"), "audio", false, false, actions::mute));
            if (!viewOnly && gameSession != null && gameSession.supportsMicrophone) {
                String micLabel = L10n.tr(gameSession.microphoneSharing ? "停止共享麦克风"
                        : gameSession.microphonePending() ? "连接中…" : "共享麦克风");
                visibleControls.add(new ControlTile(micLabel, "microphone", gameSession.microphoneSharing, false, actions::toggleMicrophone));
            }
            if (!viewOnly) {
                visibleControls.add(new ControlTile(L10n.tr("剪贴板"), "clipboard",
                        gameSession != null && gameSession.clipboardSync.enabled(), false, actions::clipboard));
                visibleControls.add(new ControlTile(L10n.tr("文件传输"), "folder", false, false, () -> openMenu("files")));
            }
            visibleControls.add(new ControlTile(L10n.tr("网络状态"), "chart", false, false, () -> openMenu("network")));
            if (!viewOnly && (privacy.desktopAvailable || privacy.active())) {
                visibleControls.add(new ControlTile(L10n.tr("隐私屏"), "eye", false, true, actions::togglePrivacy));
            }
            menuColumns=controlColumns();
            int controlCount=visibleControls.size();
            boolean tabletPanel=getMeasuredWidth()>=ui.dp(600);
            int tileHeightDp=tabletPanel?68:62;
            int iconSizeDp=tabletPanel?22:20;
            int captionMaxSp=tabletPanel?11:10;
            int captionMinSp=tabletPanel?9:8;
            for(int row=0;row<(controlCount+menuColumns-1)/menuColumns;row++){LinearLayout line=ui.row();for(int col=0;col<menuColumns;col++){int position=row*menuColumns+col;if(position>=controlCount){View spacer=new View(getContext());LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,ui.dp(tileHeightDp),1);if(col>0)p.leftMargin=ui.dp(8);line.addView(spacer,p);continue;}
                    ControlTile tile = visibleControls.get(position);
                    LinearLayout control=ui.column();control.setGravity(Gravity.CENTER);
                    control.setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6));
                    int tileBg = tile.active ? panelUi.primaryFill : panelUi.block;
                    int tileFg = tile.active ? Color.WHITE : panelUi.ink;
                    control.setBackground(FlPressEffect.inkDrawable(tileBg, ui.dp(16), tile.active, ui.dark));
                    FlPressEffect.attachTint(control, ui.dark);
                    MobileUi.Icon icon=ui.icon(tile.icon, tileFg);
                    icon.setFilled(tile.active);
                    control.addView(icon, ui.size(iconSizeDp,iconSizeDp));
                    ui.gap(control,5);TextView caption=ui.text(tile.label,captionMaxSp,tile.active);caption.setTextColor(tileFg);caption.setMaxLines(2);caption.setAutoSizeTextTypeUniformWithConfiguration(captionMinSp,captionMaxSp,1,android.util.TypedValue.COMPLEX_UNIT_SP);caption.setGravity(Gravity.CENTER);control.addView(caption);control.setContentDescription(tile.label);control.setClickable(true);control.setFocusable(true);control.setOnClickListener(v->tile.action.run());
                    if (tile.active) control.setSelected(true);
                    if (tile.isPrivacy) { privacyButton = control; privacyIcon = icon; privacyCaption = caption; }
                    LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,ui.dp(tileHeightDp),1);if(col>0)p.leftMargin=ui.dp(8);line.addView(control,p);
                }body.addView(line);if((row+1)*menuColumns<controlCount)ui.gap(body,8);}
            // Adjust live using the active global/device profile, then save on release.
            if (gameVideo != null && inputDefaults != null && !viewOnly) {
                ui.gap(body,12);
                body.addView(new PointerSensitivityControl(panelUi, inputDefaults, gameVideo::setPointerSensitivity));
            }
            privacyFeedback=ui.text("",11,false);privacyFeedback.setTextColor(ui.secondary);privacyFeedback.setPadding(0,ui.dp(7),0,0);privacyFeedback.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);body.addView(privacyFeedback);renderPrivacy();
            ui.gap(body,7);
            sendLabel=ui.text("",11,false);sendLabel.setTextColor(ui.secondary);sendLabel.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);body.addView(sendLabel);
            receiveLabel=ui.text("",11,false);receiveLabel.setTextColor(ui.secondary);receiveLabel.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);body.addView(receiveLabel);
            transferButton = ui.action("", ui.blue, this::showTransfers);
            transferButton.setTextSize(13);
            transferButton.setMinHeight(ui.dp(38));
            transferButton.setPadding(ui.dp(12), 0, ui.dp(12), 0);
            transferButton.setBackground(FlPressEffect.inkDrawable(FileUi.tint(ui.blue), ui.dp(14), false, ui.dark));
            FlPressEffect.attachTint(transferButton, ui.dark);
            LinearLayout.LayoutParams transferLp = ui.size(-1, 38);
            transferLp.topMargin = ui.dp(4);
            body.addView(transferButton, transferLp);
            filesChanged();
        }else if(page.equals("network")){
            networkPage(body);
        }else if(page.equals("video")){
            TextView resolutionTitle=ui.text(L10n.tr("被控端分辨率"),12,false);resolutionTitle.setTextColor(ui.secondary);body.addView(resolutionTitle);ui.gap(body,5);
            resolutionButton=ui.action("",panelUi.ink,this::chooseResolution);resolutionButton.setTextSize(13);resolutionButton.setMinHeight(ui.dp(40));resolutionButton.setBackground(FlPressEffect.inkDrawable(panelUi.block,ui.dp(14),false,ui.dark));FlPressEffect.attachTint(resolutionButton,ui.dark);body.addView(resolutionButton,ui.size(-1,40));
            resolutionFeedback=ui.text("",12,false);resolutionFeedback.setTextColor(ui.secondary);resolutionFeedback.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);body.addView(resolutionFeedback);ui.gap(body,12);renderResolutions();
            settingRows.add(new SettingRow(panelUi,body,0,L10n.tr("画面质量"),new String[]{L10n.tr("低"),L10n.tr("中"),L10n.tr("高")},new int[]{0,1,2}));ui.gap(body,12);
            settingRows.add(new SettingRow(panelUi,body,1,L10n.tr("画面采集帧率"),new String[]{"30 fps","60 fps","120 fps","144 fps"},new int[]{30,60,120,144}));ui.gap(body,12);
            settingRows.add(new SettingRow(panelUi,body,2,L10n.tr("画面偏好"),RemoteVideoSettings.preferences(),new int[]{0,1,2}));renderVideoSettings();
        }
        if (!filePage) {
            ui.gap(menu, 10);
            TextView disconnect = ui.action(L10n.tr("断开连接"), Color.WHITE, () -> {
                closeMenu(); closeKeyboard(); actions.disconnect();
            });
            disconnect.setMinHeight(ui.dp(40));
            disconnect.setTextSize(14);
            disconnect.setBackground(FlPressEffect.inkDrawable(ui.destructive, ui.dp(20), true, ui.dark));
            FlPressEffect.attachTint(disconnect, ui.dark);
            menu.addView(disconnect, ui.size(-1, 40));
        }
        addView(menu,new LayoutParams(panelWidth(getWidth()),panelHeight(getHeight())));orb.bringToFront();orb.setContentDescription(L10n.tr("收起远程控制菜单"));
        if (ValueAnimator.areAnimatorsEnabled()) {
            shield.setAlpha(firstOpen ? 0f : 1f);
            if (firstOpen) {
                shield.animate().alpha(1f).setDuration(200).start();
            }
            menu.setAlpha(0f);
            if (firstOpen) {
                menu.setScaleX(0.92f);
                menu.setScaleY(0.92f);
                menu.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(240)
                        .setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f)).start();
            } else {
                menu.animate().alpha(1f).setDuration(180).start();
            }
        }
        positionMouse();
        updateOrbIdleTimer();
    }
    // [custom] Show floating fill/unlock capsule only while Windows is on lock-screen/credential-ui.
    public void refreshUnlockPill() {
        boolean visible = gameSession != null && !gameSession.isViewOnly() && !pictureInPicture
                && waiting.getVisibility() == GONE
                && ("windows".equals(hostPlatform) || hostPlatform.isEmpty())
                && gameSession.isRemoteLocked();
        unlockPill.setVisibility(visible ? VISIBLE : GONE);
        if (!visible) return;
        boolean supported = gameSession.supportsCredentialFill();
        boolean hasSaved = supported && actions.hasSavedFillUnlock();
        unlockPillIcon.setName(!supported ? "keyboard" : hasSaved ? "unlock" : "key");
        String label = unlockProgress.isEmpty() ? L10n.tr(!supported ? "打开键盘" :
                hasSaved ? "一键解锁" : "填入解锁") : unlockProgress;
        if (!android.text.TextUtils.equals(unlockPillLabel.getText(), label)) unlockPillLabel.setText(label);
        unlockPrimary.setEnabled(unlockProgress.isEmpty());
        unlockPillKeyboard.setVisibility(supported ? VISIBLE : GONE);
        unlockPillEdit.setVisibility(hasSaved && unlockProgress.isEmpty() ? VISIBLE : GONE);
    }
    public void unlockProgress(String message) { unlockProgress = message; refreshUnlockPill(); }
    public void openRemoteKeyboard() { if (!keyboard.isOpen()) toggleKeyboard(); }
    private void renderPrivacy(){
        refreshUnlockPill();
        boolean showPrivacy = (privacy.desktopAvailable || privacy.active()) && (gameSession == null || !gameSession.isViewOnly());
        if (menu != null && menuPage.equals("controls") && (privacyButton != null) != showPrivacy) {
            openMenu("controls");return;
        }
        long now=android.os.SystemClock.elapsedRealtime();privacy.tick(now);
        String warning = privacy.sessionWarning(now);
        // Acknowledging a warning hides it until the privacy state changes.
        if (!android.text.TextUtils.equals(privacyNoticeText.getText(), warning)) {
            privacyNotice.setVisibility(warning.isEmpty() ? GONE : VISIBLE);
            privacyNoticeText.setText(warning);
        }
        if (privacyFeedback != null) {
            String feedback = privacy.feedback(now);
            if (!android.text.TextUtils.equals(privacyFeedback.getText(), feedback)) privacyFeedback.setText(feedback);
            privacyFeedback.setVisibility(feedback.isEmpty() ? GONE : VISIBLE);
        }
        if(privacyButton==null)return;
        boolean enabled=privacy.enabled(now);String action=privacy.active()?L10n.tr("关闭隐私屏"):L10n.tr("开启隐私屏");
        int privacyState = enabled ? 1 : 0;
        privacyIcon.setName(enabled?"eye_off":"eye");
        privacyIcon.setColor(enabled ? Color.WHITE : ui.ink);
        privacyIcon.setFilled(enabled);
        privacyCaption.setText(privacy.buttonTitle(now));
        privacyCaption.setTextColor(enabled ? Color.WHITE : ui.ink);
        if (privacyState != lastPrivacyButtonState) {
            lastPrivacyButtonState = privacyState;
            privacyButton.setBackground(FlPressEffect.inkDrawable(
                    enabled ? ui.primaryFill : (ui.dark ? ui.inset : ui.block), ui.dp(16), enabled, ui.dark));
        }
        privacyButton.setSelected(enabled);
        privacyButton.setContentDescription(action+"，"+privacy.status(now));
        privacyButton.setEnabled(privacy.canToggle(now));privacyButton.setAlpha(privacyButton.isEnabled()?1f:.45f);
    }
    private final class SettingRow {
        public final int field;public final int[] values;public final SegmentedControl group;
        public SettingRow(MobileUi rowUi,LinearLayout body,int field,String title,String[] labels,int[] values){
            this.field=field;this.values=values;
            TextView label=ui.text(title,12,false);label.setTextColor(ui.secondary);body.addView(label);ui.gap(body,5);
            group=new SegmentedControl(rowUi,labels,selectionIndex(),settings.supported,index->actions.videoSettings(field,values[index]));
            group.setPadding(ui.dp(2),ui.dp(2),ui.dp(2),ui.dp(2));body.addView(group);
            for(int i=0;i<labels.length;i++){
                TextView button=(TextView)group.getChildAt(i);button.setTextSize(12);button.setMinHeight(ui.dp(28));button.setSingleLine();button.setAutoSizeTextTypeUniformWithConfiguration(9,12,1,android.util.TypedValue.COMPLEX_UNIT_SP);button.setContentDescription(title+"，"+labels[i]);
                button.setLayoutParams(new LinearLayout.LayoutParams(0,ui.dp(28),1));
            }
        }
        public int selectionIndex(){
            if (!settings.pending && settings.appliedRequestId < 0) return -1;
            int selected=field==0?settings.selection.quality:field==1?settings.selection.frameRate:settings.selection.preference;
            for(int i=0;i<values.length;i++)if(values[i]==selected)return i;return 0;
        }
        public void render(){
            group.setSelection(selectionIndex());group.setOptionsEnabled(settings.supported);
            if(field==1) for(int i=0;i<values.length;i++)
                group.getChildAt(i).setVisibility(values[i]<=60||settings.highFrameRate?VISIBLE:GONE);
        }
    }
    private void renderResolutions(){
        if(resolutionButton==null)return;
        RemoteDisplayResolutions.Display display=resolutions.display(resolutionDisplay);
        boolean enabled=(gameSession == null || !gameSession.isViewOnly()) && display!=null&&!display.modes.isEmpty()&&!resolutions.pending;
        resolutionButton.setText(display==null?L10n.tr("设备不支持"):display.current.label()+" ▾");
        resolutionButton.setEnabled(enabled);resolutionButton.setAlpha(enabled?1f:.45f);
        String feedback=resolutions.feedback();resolutionFeedback.setText(feedback);resolutionFeedback.setVisibility(feedback.isEmpty()?GONE:VISIBLE);
    }
    private void chooseResolution(){
        RemoteDisplayResolutions.Display display=resolutions.display(resolutionDisplay);
        if(display==null||resolutions.pending||display.modes.isEmpty())return;
        MobileUi dialogUi = ui.elevated();
        LinearLayout list = dialogUi.column();
        dialogUi.card(list, 20);
        final android.app.Dialog[] holder = {null};
        for (int i = 0; i < display.modes.size(); i++) {
            final int index = i;
            boolean selected = display.current.same(display.modes.get(i));
            if (i > 0) dialogUi.divider(list);
            LinearLayout item = dialogUi.row();
            item.setPadding(dialogUi.dp(14), dialogUi.dp(12), dialogUi.dp(14), dialogUi.dp(12));
            item.setMinimumHeight(dialogUi.dp(48));
            FlPressEffect.attachInk(item, Color.TRANSPARENT, 0, false, dialogUi.dark);
            TextView label = dialogUi.text(display.modes.get(i).label(), 15, selected);
            label.setTextColor(selected ? dialogUi.blue : dialogUi.ink);
            label.setFontFeatureSettings("tnum");
            item.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
            if (selected) item.addView(dialogUi.icon("check", dialogUi.blue), dialogUi.size(18, 18));
            item.setClickable(true);
            item.setFocusable(true);
            item.setOnClickListener(v -> {
                if (holder[0] != null) holder[0].dismiss();
                resolutionDialog = null;
                RemoteDisplayResolutions.Display current = resolutions.display(resolutionDisplay);
                if (current != null && current.id == display.id && current.key.equals(display.key)) {
                    actions.displayResolution(display.modes.get(index));
                }
            });
            list.addView(item);
        }
        holder[0] = new FlDialog(dialogUi)
                .title(L10n.tr("被控端分辨率"))
                .view(list)
                .action(L10n.tr("取消"), FlDialog.ButtonTone.NEUTRAL, null)
                .show();
        resolutionDialog = holder[0];
    }
    private void renderVideoSettings(){
        if (videoFeedback != null) {
            String feedback = settings.feedback();
            videoFeedback.setText(feedback);
            videoFeedback.setEnabled(settings.failed);
            videoFeedback.setTextColor(settings.failed ? ui.blue : ui.secondary);
            videoFeedback.setVisibility(feedback.isEmpty() ? GONE : VISIBLE);
        }
        for(SettingRow row:settingRows)row.render();
    }
    private void networkPage(LinearLayout body){
        endpointsExpanded = false;
        trafficCells=new TextView[4][3];trafficRows=new LinearLayout[4];String[] names={L10n.tr("视频"),L10n.tr("音频"),L10n.tr("数据"),L10n.tr("合计")};
        LinearLayout heading=trafficRow(body,"",new TextView[3],false);((TextView)heading.getChildAt(1)).setText(L10n.tr("接收"));((TextView)heading.getChildAt(2)).setText(L10n.tr("发送"));((TextView)heading.getChildAt(3)).setText(L10n.tr("丢包率"));
        for(int i=0;i<heading.getChildCount();i++)((TextView)heading.getChildAt(i)).setTextColor(ui.secondary);
        for(int i=0;i<4;i++)trafficRows[i]=trafficRow(body,names[i],trafficCells[i],i==3);
        ui.gap(body,10);ui.divider(body);ui.gap(body,10);
        String[] titles={L10n.tr("帧率"),L10n.tr("分辨率"),L10n.tr("画面延时"),L10n.tr("连接延时（RTT）"),L10n.tr("连接方式"),L10n.tr("本端地址"),L10n.tr("对端地址"),L10n.tr("媒体加密"),L10n.tr("控制端"),L10n.tr("被控端"),L10n.tr("采集方式"),L10n.tr("被控端编码器"),L10n.tr("控制端解码器")};networkDetails=new TextView[titles.length];
        for(int i=0;i<titles.length;i++){LinearLayout row=ui.row();
            boolean longValue=i>=LOCAL_ENDPOINT && i!=ENCRYPTION;
            TextView title=ui.text(titles[i],12,false);title.setTextColor(ui.secondary);row.addView(title,longValue?new LinearLayout.LayoutParams(-2,-2):new LinearLayout.LayoutParams(0,-2,1));
            if(i==ENCRYPTION){encryptionLock=ui.icon("lock",ui.green);encryptionOpen=ui.icon("unlock",ui.secondary);for(View icon:new View[]{encryptionLock,encryptionOpen}){LinearLayout.LayoutParams p=ui.size(14,14);p.rightMargin=ui.dp(4);row.addView(icon,p);}}
            TextView value=ui.text("—",12,false);value.setFontFeatureSettings("tnum");
            if(longValue){value.setGravity(Gravity.END);value.setSingleLine();value.setEllipsize(android.text.TextUtils.TruncateAt.MARQUEE);value.setMarqueeRepeatLimit(-1);value.setSelected(true);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.leftMargin=ui.dp(8);row.addView(value,p);}else row.addView(value);
            if(i==CONNECTION_MODE) {
                row.setOnClickListener(v -> { endpointsExpanded=!endpointsExpanded; renderNetwork(); });
            }
            networkDetails[i]=value;
            LinearLayout.LayoutParams layout=new LinearLayout.LayoutParams(-1,-2);
            if(i>0)layout.topMargin=ui.dp(7);
            body.addView(row,layout);
        }
        renderNetwork();
    }
    private LinearLayout trafficRow(LinearLayout body,String title,TextView[] cells,boolean total){
        LinearLayout row=ui.row();row.setPadding(ui.dp(6),ui.dp(6),ui.dp(6),ui.dp(6));body.addView(row);if(total)row.setBackground(ui.background(ui.block,10));
        TextView label=ui.text(title,11,total);row.addView(label,ui.size(28,-2));
        for(int i=0;i<3;i++){TextView cell=ui.text("—",11,total);cell.setGravity(Gravity.END);cell.setSingleLine();cell.setFontFeatureSettings("tnum");cell.setAutoSizeTextTypeUniformWithConfiguration(8,11,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            LinearLayout.LayoutParams p=i==2?ui.size(46,16):new LinearLayout.LayoutParams(0,ui.dp(16),1);p.leftMargin=ui.dp(4);row.addView(cell,p);cells[i]=cell;}
        return row;
    }
    private void renderNetwork(){
        if(trafficCells==null)return;
        String[] names={L10n.tr("视频"),L10n.tr("音频"),L10n.tr("数据"),L10n.tr("合计")};
        for(int i=0;i<4;i++){
            RemoteNetworkStatistics.Traffic traffic=network.report==null?null:network.report.traffic[i];
            String in=RemoteNetworkStatistics.bitrate(traffic==null?-1:traffic.inbound),out=RemoteNetworkStatistics.bitrate(traffic==null?-1:traffic.outbound),loss=RemoteNetworkStatistics.loss(traffic==null?Double.NaN:traffic.loss);
            trafficCells[i][0].setText(in);trafficCells[i][1].setText(out);trafficCells[i][2].setText(loss);trafficRows[i].setContentDescription(L10n.format("{0}，接收 {1}，发送 {2}，丢包率 {3}",names[i],in,out,loss));
        }
        boolean direct=network.report!=null && network.report.mode==0
                && !network.report.localEndpoint.isEmpty() && !network.report.remoteEndpoint.isEmpty();
        if(!direct) endpointsExpanded=false;
        View modeRow=(View)networkDetails[CONNECTION_MODE].getParent();
        modeRow.setClickable(direct);
        modeRow.setFocusable(direct);
        String mode=network.mode();
        if(direct) mode+=endpointsExpanded?"  ▾":"  ▸";
        String[] values={network.fps+" FPS",network.resolution(),RemoteNetworkStatistics.latency(network.latency),
                RemoteNetworkStatistics.latency(network.rtt),mode,direct?network.report.localEndpoint:"",
                direct?network.report.remoteEndpoint:"",network.report==null?"—":network.report.srtp?L10n.tr("SRTP 已启用"):L10n.tr("未启用"),
                "Android / "+BuildConfig.VERSION_NAME,network.host,network.captureMethod.isEmpty()?"—":network.captureMethod,
                network.remoteEncoder.isEmpty()?"—":network.remoteEncoder,network.localDecoder.isEmpty()?"—":network.localDecoder};
        for(int i=LOCAL_ENDPOINT;i<=REMOTE_ENDPOINT;i++)
            ((View)networkDetails[i].getParent()).setVisibility(endpointsExpanded?VISIBLE:GONE);
        // Reassigning identical text every statistics tick restarts the marquee.
        for(int i=0;i<values.length;i++)if(!android.text.TextUtils.equals(networkDetails[i].getText(),values[i]))networkDetails[i].setText(values[i]);
        networkDetails[CONNECTION_MODE].setTextColor(direct?ui.blue:ui.ink);
        networkDetails[2].setTextColor(Double.isNaN(network.latency) ? ui.ink : ui.delayColor(Math.round(network.latency)));
        networkDetails[3].setTextColor(network.rtt <= 0 ? ui.ink : ui.delayColor(Math.round(network.rtt)));
        networkDetails[ENCRYPTION].setTextColor(network.report!=null&&network.report.srtp?ui.green:ui.secondary);
        encryptionLock.setVisibility(network.report!=null&&network.report.srtp?VISIBLE:GONE);encryptionOpen.setVisibility(network.report!=null&&!network.report.srtp?VISIBLE:GONE);
    }

    private static final class ControlTile {
        public final String label, icon;
        public final boolean active, isPrivacy;
        public final Runnable action;
        public ControlTile(String label, String icon, boolean active, boolean isPrivacy, Runnable action) {
            this.label = label; this.icon = icon; this.active = active; this.isPrivacy = isPrivacy; this.action = action;
        }
    }

    private int controlColumns(){return (getMeasuredWidth()>=ui.dp(600)||(getMeasuredHeight()<ui.dp(400)&&getMeasuredWidth()>=ui.dp(400)))?4:3;}
    private int panelWidth(int width){
        if(width>=ui.dp(600))return Math.max(1,Math.min(width-ui.dp(32),ui.dp(424)));
        return Math.max(1,Math.min(width-ui.dp(16),controlColumns()==4?ui.dp(380):Math.max(ui.dp(280),Math.min(ui.dp(340),width-ui.dp(160)))));
    }
    private int panelHeight(int height){
        if (remoteList != null) return Math.min(ui.dp(566), Math.max(1, height - ui.dp(16)));
        if (fileList != null) {
            int rows = Math.max(2, Math.min(6, fileList.getCount()));
            return Math.min(ui.dp((gameSession.isViewOnly() ? 104 : 162) + 70 * rows), Math.max(1, height - ui.dp(16)));
        }
        // First measure every row at its natural height, then cap only to the
        // safe viewport. The weighted ScrollView takes any remaining space.
        LinearLayout.LayoutParams scrollParams=(LinearLayout.LayoutParams)menuScroll.getLayoutParams();
        scrollParams.height=LayoutParams.WRAP_CONTENT;scrollParams.weight=0;
        menu.measure(MeasureSpec.makeMeasureSpec(panelWidth(getMeasuredWidth()),MeasureSpec.EXACTLY),
                     MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
        int contentHeight=menu.getMeasuredHeight();
        scrollParams.height=0;scrollParams.weight=1;
        menu.forceLayout();menuScroll.forceLayout();
        return Math.min(contentHeight,Math.max(1,height-ui.dp(16)));
    }
    private void positionMenu(){if(menu==null)return;float x=orbDockedLeft?orb.getRight()+ui.dp(12):orb.getLeft()-ui.dp(12)-menu.getWidth();menu.setX(bound(x,ui.dp(8),getWidth()-menu.getWidth()-ui.dp(8)));menu.setY(bound(orb.getY(),ui.dp(8),getHeight()-menu.getHeight()-ui.dp(8)));}
    private void layoutOrb() {
        int width = orb.getMeasuredWidth(), height = orb.getMeasuredHeight();
        int maxX = Math.max(0, getWidth() - width);
        int left = orbDragging ? Math.round(bound(orbDragX, 0, maxX)) : (orbDockedLeft ? 0 : maxX);
        int top = Math.round(bound(orbY, ui.dp(8), getHeight() - height - ui.dp(8)));
        orb.layout(left, top, left + width, top + height);
    }
    private void setOrbIdle(boolean idle) {
        if (orbIdle == idle) return;
        orbIdle = idle;
        float halfWidth = orb.getWidth() / 2f;
        orbFace.animate().withLayer()
                .translationX(idle ? (orbDockedLeft ? -halfWidth : halfWidth) : 0)
                .alpha(idle ? 0.55f : 1f).setDuration(160)
                .setInterpolator(ORB_IDLE_DECEL).start();
    }
    private void updateOrbIdleTimer() {
        removeCallbacks(hideIdleOrb);
        if (isAttachedToWindow() && hasWindowFocus() && !pictureInPicture &&
                menu == null && !orbPressed && !orbHovered) {
            if (!orbIdle) postDelayed(hideIdleOrb, 3000);
        } else {
            setOrbIdle(false);
        }
    }
    private void finishOrbTouch() {
        if (orbDragging) {
            int previousLeft = orb.getLeft();
            orbDockedLeft = previousLeft + orb.getWidth() / 2f < getWidth() / 2f;
            orbDragging = false;
            int maxX = Math.max(0, getWidth() - orb.getMeasuredWidth());
            int targetLeft = orbDockedLeft ? 0 : maxX;
            layoutOrb();
            if (ValueAnimator.areAnimatorsEnabled() && Math.abs(previousLeft - targetLeft) > 1) {
                orb.animate().cancel();
                orb.setTranslationX(previousLeft - targetLeft);
                orb.animate().translationX(0f).setDuration(260).setInterpolator(ORB_SNAP).start();
                orb.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            } else {
                orb.setTranslationX(0f);
            }
            positionPrivacyNotice();
        }
        orbPressed = false;
        if (ValueAnimator.areAnimatorsEnabled()) {
            orbFace.animate().scaleX(1f).scaleY(1f).setDuration(160)
                    .setInterpolator(ORB_SNAP).start();
        } else {
            orbFace.setScaleX(1f);
            orbFace.setScaleY(1f);
        }
        updateOrbIdleTimer();
    }
    public boolean closeKeyboard(){return keyboard.close();}
    public void resetKeyboardContext(){keyboard.resetContext();}
    public void keyboardInsets(int height,boolean visible,int navigation){keyboard.updateInsets(height,visible,navigation);}
    private void toggleKeyboard(){keyboard.bringToFront();keyboard.toggle();}
    @android.annotation.SuppressLint("ClickableViewAccessibility") // Tap dispatches performClick; dragging is an additional action.
    private void drag(View handle,View target,Runnable tap){
        if (tap != null) handle.setOnClickListener(v -> tap.run());
        final int orbDragThreshold = Math.max(ui.dp(10), ViewConfiguration.get(getContext()).getScaledTouchSlop());
        handle.setOnTouchListener(new View.OnTouchListener() {
            float startX, startY, originX, originY;
            boolean moved;
            int pointer = -1;

            private void updateDrag(MotionEvent event, int index) {
                // Indexed raw coordinates require API 29. Both handles use translation only.
                float rawX = event.getRawX() + (event.getX(index) - event.getX());
                float rawY = event.getRawY() + (event.getY(index) - event.getY());
                float dx = rawX - startX, dy = rawY - startY;
                double distance = Math.hypot(dx, dy);
                if (target == orb) {
                    if (!orbPressed || (!moved && distance < orbDragThreshold)) return;
                    orbDragging = true;
                    orbDragX = originX + dx;
                    orbY = bound(originY + dy, ui.dp(8), getHeight() - orb.getHeight() - ui.dp(8));
                    if (menu != null) closeMenu();
                    layoutOrb();
                } else {
                    if (!moved && distance <= ui.dp(4)) return;
                    gameVideo.dragMouseGrip(dx, dy);
                    startX = rawX; startY = rawY;
                }
                moved = true;
                positionPrivacyNotice();
            }

            @Override public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        if (target == orb) {
                            cancelMouseInput();
                            orbPressed = true;
                            if (ValueAnimator.areAnimatorsEnabled()) {
                                orbFace.animate().scaleX(0.92f).scaleY(0.92f).setDuration(110).start();
                            }
                            updateOrbIdleTimer();
                            originX = orb.getLeft(); originY = orb.getTop();
                        }
                        pointer = event.getPointerId(0);
                        startX = event.getRawX(); startY = event.getRawY();
                        moved = false;
                        break;
                    case MotionEvent.ACTION_MOVE:
                        int index = event.findPointerIndex(pointer);
                        if (index >= 0) updateDrag(event, index);
                        break;
                    case MotionEvent.ACTION_POINTER_UP:
                    case MotionEvent.ACTION_UP:
                        if (event.getPointerId(event.getActionIndex()) == pointer) {
                            updateDrag(event, event.getActionIndex());
                            if (!moved && tap != null && (target != orb || orbPressed)) v.performClick();
                            if (target == orb) finishOrbTouch();
                            pointer = -1;
                        }
                        break;
                    case MotionEvent.ACTION_CANCEL:
                        if (target == orb) finishOrbTouch();
                        pointer = -1;
                        break;
                }
                return true;
            }
        });
    }
    public void constrainPanels(){
        cancelMouseInput();
        if(menu!=null&&menuPage.equals("controls")&&menuColumns!=controlColumns())openMenu("controls");
        layoutOrb();
        if(menu!=null||keyboard.isOpen())requestLayout();
        positionMouse();
    }
    @Override protected void onMeasure(int widthSpec,int heightSpec){
        super.onMeasure(widthSpec,heightSpec);
        boolean resized=false;
        if(menu!=null){
            int mw = getMeasuredWidth(), mh = getMeasuredHeight();
            if (menuMeasureDirty || mw != lastMenuViewportW || mh != lastMenuViewportH) {
                menuMeasureDirty = false;
                lastMenuViewportW = mw;
                lastMenuViewportH = mh;
                ViewGroup.LayoutParams p=menu.getLayoutParams();
                int width=panelWidth(mw),height=panelHeight(mh);
                if (p.width != width || p.height != height) {
                    p.width=width;p.height=height;resized=true;
                }
            }
        }
        if(keyboard.isOpen()){
            LayoutParams p=(LayoutParams)keyboard.getLayoutParams();
            int height=keyboard.preferredHeight(),inset=keyboard.bottomInset();
            if(p.height!=height||p.bottomMargin!=inset){p.height=height;p.bottomMargin=inset;resized=true;}
        }
        if(resized)super.onMeasure(widthSpec,heightSpec);
    }
    @Override protected void onLayout(boolean changed,int left,int top,int right,int bottom){
        super.onLayout(changed,left,top,right,bottom);
        keyboardInsetChanged.accept(keyboard.isOpen() ? getHeight() - keyboard.getTop() : 0);
        layoutOrb();
        // New/rebuilt menus have real dimensions now; position them in the same frame.
        positionMenu();
        positionMouse();
        positionPrivacyNotice();
    }
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused) { orbHovered = false; finishOrbTouch(); }
        else updateOrbIdleTimer();
    }
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();if(android.os.Build.VERSION.SDK_INT<30)getViewTreeObserver().addOnGlobalLayoutListener(legacyKeyboardLayout);updateOrbIdleTimer();}
    @Override protected void onDetachedFromWindow(){
        if (resolutionDialog != null) { resolutionDialog.dismiss(); resolutionDialog = null; }
        waiting.animate().cancel();
        removeCallbacks(hideIdleOrb);
        getViewTreeObserver().removeOnGlobalLayoutListener(legacyKeyboardLayout);
        cancelMouseInput();
        super.onDetachedFromWindow();
    }
    @Override protected void onSizeChanged(int width,int height,int oldWidth,int oldHeight){super.onSizeChanged(width,height,oldWidth,oldHeight);post(this::constrainPanels);}
    private static float bound(float value,float min,float max){return Math.max(min,Math.min(value,Math.max(min,max)));}
}
