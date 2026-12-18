package cn.crossdesk.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.UiModeManager;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.hardware.input.InputManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.*;
import android.text.method.PasswordTransformationMethod;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static cn.crossdesk.mobile.MobileUi.DANGER_FILL;

public final class MainActivity extends Activity implements NativeSession.Listener {
    private MobileUi ui;
    private PageHost pageHost;
    private FrameLayout activityRoot;
    private FlNavigationDock navigationDock;
    private boolean imeOpenOnNonSession;
    private FlToastHost toastHost;
    private AboutPages aboutPages;
    private AppUpdateChecker appUpdates;
    private AppUpdateInstaller appUpdateInstaller;
    private View settingsUpdateDot, aboutUpdateDot, settingsUpdateButton, aboutUpdateRow;
    private TextView aboutUpdateLabel;
    private boolean navigatingBack;
    private FrameLayout canvas, safeArea;
    private FlTopBar activeTopBar;
    private int lastSafeLeft, lastSafeTop, lastSafeRight, lastSafeBottom;
    private View buttonBar;
    // A per-app night override can mask system changes from onConfigurationChanged.
    private final BroadcastReceiver systemAppearance=new BroadcastReceiver() {
        @Override public void onReceive(Context context,Intent intent) { applySystemBars(); }
    };
    private LinearLayout root;
    private EditText remote, remotePort;
    private boolean connectViewOnly;
    private TextView status, signalBadge, identitySummary;
    private AnnouncementInbox announcementInbox;
    private AnnouncementView announcementView;
    private TextView announcementBadge;
    private View announcementRefresh;
    private String announcementServer="";
    private static final String FIXED_PICTURE = "fixedPicture";
    private static final String AUTO_PICTURE_IN_PICTURE = "autoPictureInPicture";
    private static final String RIGHT_CTRL_AS_WIN = "rightCtrlAsWin", ALT_CAPS_AS_ALT_TAB = "altCapsAsAltTab";
    // [custom] Switchable IP-direct-only mode (default on) & configurable default direct port (default 52888).
    private static final String IP_DIRECT_ONLY = "ipDirectOnly";
    private static final String DIRECT_PORT = "directPort";
    private static final int DEFAULT_DIRECT_PORT = 52888;
    boolean isIpDirectOnly() { return preferences != null && preferences.getBoolean(IP_DIRECT_ONLY, true); }
    int directPort() {
        int value = preferences == null ? DEFAULT_DIRECT_PORT : preferences.getInt(DIRECT_PORT, DEFAULT_DIRECT_PORT);
        return value >= 1 && value <= 65535 ? value : DEFAULT_DIRECT_PORT;
    }
    static String[] splitDirectEndpoint(String value) {
        if (value == null) return new String[]{"", ""};
        String trimmed = value.trim();
        if (trimmed.isEmpty()) return new String[]{"", ""};
        if (trimmed.startsWith("[")) {
            int close = trimmed.indexOf(']');
            if (close > 1) {
                String hostPart = trimmed.substring(1, close);
                if (close + 2 < trimmed.length() && trimmed.charAt(close + 1) == ':') {
                    String portPart = trimmed.substring(close + 2);
                    if (portPart.matches("[0-9]{1,5}")) return new String[]{hostPart, portPart};
                }
                return new String[]{hostPart, ""};
            }
            return new String[]{trimmed, ""};
        }
        int colon = trimmed.indexOf(':');
        if (colon > 0 && trimmed.indexOf(':', colon + 1) < 0) {
            String portPart = trimmed.substring(colon + 1);
            if (portPart.matches("[0-9]{1,5}")) return new String[]{trimmed.substring(0, colon), portPart};
        }
        return new String[]{trimmed, ""};
    }
    private SharedPreferences preferences;
    private ThemeMode.Choice themeMode;
    private String settingsDeviceId;
    private boolean recreatingForTheme, skipThemeConsent;
    private RecentConnections history;
    private final RecentConnectionPresence recentPresence=new RecentConnectionPresence();
    private LinearLayout recentGrid;
    private TextView recentCount, recentFilterButton;
    private String recentFilter, recentFilterServer;
    private int recentColumns=1;
    private final Runnable presenceTick=new Runnable(){public void run(){
        if(!recentPresence.isConnected())return;
        recentPresence.maintain(android.os.SystemClock.elapsedRealtime());
        mainHandler.postDelayed(this,1000);
    }};
    private RemotePreviewStore previews;
    private RemotePreviewStore.Capture previewCapture;
    private boolean previewCopying,updatingPreviewSwitch;
    private int previewAttempts;
    private FlSwitch previewSwitch;
    private TextView clearPreviewsButton,previewCleanupError;
    private Dialog previewDialog;
    private Dialog clipboardDialog;
    private final java.util.List<Runnable> previewCards=new java.util.ArrayList<>();
    private final Runnable previewChanged=this::renderPreviews;
    private NativeSession session, signaling;
    private final android.net.ConnectivityManager.NetworkCallback signalingNetwork =
        new android.net.ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(android.net.Network network) {
                runOnUiThread(() -> verifySignaling());
            }
        };
    private void verifySignaling() {
        if ((signaling == null && session == null) || !hasNetworkConsent()) return;
        boolean canResume = foreground && resumed && !isInPictureInPictureMode() &&
                getSystemService(android.net.ConnectivityManager.class).getActiveNetwork() != null;
        if (signaling != null) signaling.verifySignaling(canResume);
        if (session != null && session != signaling) session.verifySignaling(canResume);
    }
    private void markSignalingBackgrounded() {
        if (signaling != null) signaling.markBackgrounded();
        if (session != null && session != signaling) session.markBackgrounded();
    }
    private String signalingServer="", localIdentity="", signalError="";
    private int signalState=-1;
    private boolean foreground, resumed;
    private boolean keyboardCaptureRequested;
    private boolean pictureInPictureUi;
    private boolean enteredPictureInPicture;
    private BackgroundSession backgroundSession;
    private int videoWidth,videoHeight;
    private final RemotePictureInPicture pictureInPicture=new RemotePictureInPicture();
    private final RemoteOrientation remoteOrientation=new RemoteOrientation();
    private RemoteVideoView video;
    private SessionControls controls;
    private Dialog passwordDialog, progressDialog, privacyDialog;
    private Dialog disconnectDialog;
    private TextView disconnectMessage, lockAction, disconnectAction, cancelDisconnect;
    private Dialog connectionDialog;
    private String pendingConnectionMessage="";
    private AlertDialog remoteUpdateDialog;
    private Dialog privacyUnlockDialog, windowsUnlockDialog;
    // [custom] UU-Remote-style lock-screen fill unlock dialog and pending task.
    private Dialog fillUnlockDialog;
    private Runnable pendingFillUnlockTask;
    private TextView privacyUnlockMessage, privacyLockButton;
    private RemoteVersionCheck remoteVersionCheck;
    private String host, connectedRemote="", hostPlatform="", remoteClipboard="", pendingPassword="", page="home";
    private int port,selectedDisplay;
    private JSONArray displays=new JSONArray();
    private boolean muted,ready,rememberPassword;
    private boolean remoteServiceAvailable;
    private NativeSession documentSession;
    private java.io.File documentToSave;
    // 每次选择使用独立请求号，防止旧会话的迟到结果覆盖当前正在选择的文件。
    private int documentRequest,nextDocumentRequest=1000;
    private final Runnable documentTimeout=()->{if(documentSession!=null&&!foreground)end(L10n.tr("文件选择已超时，会话已结束"));};
    private RemoteVideoSettings videoSettings=new RemoteVideoSettings(1);
    private SharedPreferences sessionDefaults;
    private final android.os.Handler mainHandler=new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable videoSettingsTimeout;
    private RemoteDisplayResolutions displayResolutions=new RemoteDisplayResolutions();
    private Runnable displayResolutionTimeout;
    private final RemotePhysicalKeyboard physicalKeyboard = new RemotePhysicalKeyboard((code, down) -> {
        if (session != null) session.key(code, down);
    }, this::sendText);
    private final InputManager.InputDeviceListener inputDevices = new InputManager.InputDeviceListener() {
        @Override public void onInputDeviceAdded(int id) {}
        @Override public void onInputDeviceChanged(int id) { physicalKeyboard.releaseDevice(id); }
        @Override public void onInputDeviceRemoved(int id) {
            physicalKeyboard.releaseDevice(id);
            if (video != null) video.inputDeviceRemoved(id);
        }
    };
    private Runnable backAction;

    @Override public void onCreate(Bundle state){
        preferences=getSharedPreferences("settings",MODE_PRIVATE);
        themeMode=ThemeMode.read(preferences);
        ThemeMode.applyToSystem(this,themeMode);
        setTheme(themeMode.isDark(getResources().getConfiguration())?R.style.AppThemeDark:R.style.AppThemeLight);
        super.onCreate(state);
        // Configure edge-to-edge before installing the decor, including on recreation.
        if (Build.VERSION.SDK_INT>=35) getWindow().setDecorFitsSystemWindows(false);
        connectViewOnly = state != null && state.getBoolean("connectViewOnly");
        getSystemService(InputManager.class).registerInputDeviceListener(inputDevices, null);
        getSystemService(android.net.ConnectivityManager.class).registerDefaultNetworkCallback(signalingNetwork);
        ui=new MobileUi(this);history=new RecentConnections(this);
        pageHost=new PageHost(ui);
        activityRoot=new FrameLayout(this);
        activityRoot.setClipChildren(false);
        activityRoot.setClipToPadding(false);
        activityRoot.addView(pageHost,new FrameLayout.LayoutParams(-1,-1));
        // [custom] 2-tab Floating Pill NavigationDock (Home + Settings; About is a sub-page of Settings).
        navigationDock=new FlNavigationDock(
                ui,
                new String[]{"display","settings"},
                new String[]{L10n.tr("连接"),L10n.tr("设置")},
                0,
                index -> {
                    if (index == 0) home("");
                    else settings();
                });
        FrameLayout.LayoutParams dockLp=new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
        dockLp.leftMargin=dp(20);dockLp.rightMargin=dp(20);dockLp.bottomMargin=dp(12);
        navigationDock.setBackdropSource(pageHost);
        activityRoot.addView(navigationDock,dockLp);
        toastHost=new FlToastHost(ui);
        toastHost.setBackdropSource(pageHost);
        pageHost.setOnFrameChanged(() -> {
            navigationDock.invalidateBackdrop();
            toastHost.invalidateBackdrop();
        });
        FrameLayout.LayoutParams toastLp=new FrameLayout.LayoutParams(-1,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        toastLp.topMargin=dp(8);
        activityRoot.addView(toastHost,toastLp);
        activityRoot.setOnApplyWindowInsetsListener((view,insets)->{
            int topInset;
            int navBottom;
            boolean imeVisible;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                topInset = bars.top;
                navBottom = bars.bottom;
                imeVisible = insets.isVisible(WindowInsets.Type.ime());
            } else {
                topInset = insets.getSystemWindowInsetTop();
                int bottomInset = insets.getSystemWindowInsetBottom();
                imeVisible = bottomInset > dp(100);
                navBottom = imeVisible ? 0 : bottomInset;
            }
            FrameLayout.LayoutParams dlp=(FrameLayout.LayoutParams)navigationDock.getLayoutParams();
            int nextBottom = navBottom + dp(12);
            if (dlp.bottomMargin != nextBottom) { dlp.bottomMargin = nextBottom; navigationDock.setLayoutParams(dlp); }
            FrameLayout.LayoutParams tlp=(FrameLayout.LayoutParams)toastHost.getLayoutParams();
            int nextTop = topInset + dp(6);
            if (tlp.topMargin != nextTop) { tlp.topMargin = nextTop; toastHost.setLayoutParams(tlp); }
            if (!"session".equals(page) && imeVisible != imeOpenOnNonSession) {
                imeOpenOnNonSession = imeVisible;
                syncDock(page, false);
            }
            return insets;
        });
        setContentView(activityRoot);
        if (Build.VERSION.SDK_INT>=35) {
            // The decor reads the theme's contrast policy during setContentView.
            getWindow().setNavigationBarContrastEnforced(false);
            registerReceiver(systemAppearance,new IntentFilter(Intent.ACTION_CONFIGURATION_CHANGED),RECEIVER_NOT_EXPORTED);
        }
        // Session menus, editors and view-only mode can change within the
        // same window. Observe the activity tree once across reconnections.
        if (Build.VERSION.SDK_INT >= 36 && Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1) {
            pageHost.getViewTreeObserver().addOnGlobalLayoutListener(this::syncKeyboardCapture);
            pageHost.getViewTreeObserver().addOnGlobalFocusChangeListener((old, next) -> syncKeyboardCapture());
        }
        host=preferences.getString("host","api.crossdesk.cn");port=preferences.getInt("port",9099);
        physicalKeyboard.setRightCtrlAsWin(preferences.getBoolean(RIGHT_CTRL_AS_WIN, false));
        physicalKeyboard.setAltCapsAsAltTab(preferences.getBoolean(ALT_CAPS_AS_ALT_TAB, false));
        recentPresence.sender=ids->{if(signaling!=null&&!signaling.isClosed())signaling.presenceRequest(ids);};
        recentPresence.changed=this::renderRecentConnections;
        sessionDefaults = preferences;
        remoteVersionCheck=new RemoteVersionCheck(this::showRemoteUpdate);
        appUpdates=new AppUpdateChecker(applicationVersion(),this::renderAppUpdates);
        // [custom] Clean up any previously staged APK on startup so no stale installer lingers.
        AppUpdateInstaller.cleanup(this);
        appUpdateInstaller=new AppUpdateInstaller(this::renderAppUpdates);
        previews=RemotePreviewStore.get(this);previews.addListener(previewChanged);previews.enforceConsent();
        if (getLastNonConfigurationInstance() instanceof AnnouncementInbox inbox
                && state != null && serverKey().equals(state.getString("themeServer"))) {
            announcementInbox=inbox;
            announcementServer=serverKey();
        } else {
            announcementInbox=new AnnouncementInbox(new java.io.File(getNoBackupFilesDir(),"AnnouncementReads"));
        }
        announcementInbox.sender=(request,id)->{if(signaling!=null&&!signaling.isClosed())signaling.announcementRequest(request,id);else announcementInbox.failed(id);};
        announcementInbox.changed=this::renderAnnouncements;
        restoreThemePage(state);
    }
    // Keep the in-memory catalog across a theme change, including paged and offline items.
    // close() detaches the old activity's callbacks before the new one binds them.
    @Override public Object onRetainNonConfigurationInstance() {
        return recreatingForTheme ? announcementInbox : null;
    }
    private void restoreThemePage(Bundle state) {
        if (state == null || !state.containsKey("themePage")) { home(""); return; }
        skipThemeConsent=state.getBoolean("skipThemeConsent");
        updateHomeOrientation();
        recentFilter=state.getString("themeRecentFilter");
        recentFilterServer=state.getString("themeServer");
        String savedPage=state.getString("themePage", "home");
        switch (savedPage) {
            case "settings" -> settings(state.getBoolean("serverExpanded"));
            case "device-settings" -> {
                JSONObject device=serverKey().equals(state.getString("themeServer"))
                        ? history.find(serverKey(),state.getString("themeDevice","")) : null;
                if (device!=null) deviceSettings(device);
                else home("");
            }
            case "privacy" -> privacyPage();
            case "privacy-policy" -> privacyPolicyPage();
            case "announcements" -> announcements();
            case "announcement-detail" -> {
                AnnouncementInbox.Item item=announcementInbox.find(state.getLong("themeAnnouncement"),
                        state.getLong("themeRevision"));
                if (item!=null) announcementDetail(item);
                else announcements();
            }
            case "home", "session" -> {
                home(state.getString("themeConnectionMessage", ""));
                if (state.containsKey("themeRemoteInput") && remote != null) remote.setText(state.getString("themeRemoteInput"));
                if (state.containsKey("themeRemotePortInput") && remotePort != null) remotePort.setText(state.getString("themeRemotePortInput"));
            }
            default -> aboutPages().restore(savedPage);
        }
    }
    private boolean themeChanged() {
        return themeMode.isDark(getResources().getConfiguration())!=ui.dark;
    }
    private void recreateForTheme() {
        if (recreatingForTheme || isFinishing()) return;
        recreatingForTheme=true;
        pageHost.finish();
        skipThemeConsent=foreground&&(privacyDialog==null||!privacyDialog.isShowing());
        recreate();
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("connectViewOnly", connectViewOnly);
        if (!recreatingForTheme) return;
        state.putString("themePage",page);
        state.putString("themeServer",serverKey());
        state.putString("themeRecentFilter",recentFilter);
        if ("device-settings".equals(page)) state.putString("themeDevice",settingsDeviceId);
        if ("settings".equals(page) && root != null) {
            View serverFields = root.findViewById(R.id.server_fields);
            state.putBoolean("serverExpanded", serverFields != null && serverFields.getVisibility() == View.VISIBLE);
        }
        if ("announcement-detail".equals(page) && announcementView != null) {
            state.putLong("themeAnnouncement", announcementView.id);
            state.putLong("themeRevision", announcementView.revision);
        }
        state.putBoolean("skipThemeConsent",skipThemeConsent);
        state.putString("themeConnectionMessage",pendingConnectionMessage);
        if ("home".equals(page) && remote!=null) state.putString("themeRemoteInput",remote.getText().toString());
        if ("home".equals(page) && remotePort!=null) state.putString("themeRemotePortInput",remotePort.getText().toString());
    }
    private int dp(float value){return ui.dp(value);}
    private LinearLayout column(){return ui.column();}
    private LinearLayout row(){return ui.row();}
    private TextView text(String title,int size,boolean bold){return ui.text(title,size,bold);}
    private String serverKey(){return host+":"+port;}
    private void toast(String value){showToast(value, FlToastHost.Tone.INFO);}
    void showToast(String value, FlToastHost.Tone tone){
        if (toastHost != null) toastHost.show(value, tone);
        else Toast.makeText(this, value, Toast.LENGTH_SHORT).show();
    }
    private static boolean isRootTab(String name) {
        return "home".equals(name) || "settings".equals(name);
    }
    private void syncDock(String nextPage, boolean sessionPage) {
        if (navigationDock == null) return;
        boolean showDock = !sessionPage && isRootTab(nextPage) && !imeOpenOnNonSession;
        if (showDock) {
            int idx = "home".equals(nextPage) ? 0 : 1;
            navigationDock.setSelectedIndex(idx, navigationDock.getVisibility() == View.VISIBLE);
            if (navigationDock.getVisibility() != View.VISIBLE) {
                navigationDock.setVisibility(View.VISIBLE);
                if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
                    navigationDock.setTranslationY(dp(24));
                    navigationDock.setAlpha(0f);
                    navigationDock.animate().translationY(0f).alpha(1f).setDuration(240)
                            .setInterpolator(new android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)).start();
                } else {
                    navigationDock.setTranslationY(0f);
                    navigationDock.setAlpha(1f);
                }
            }
        } else {
            navigationDock.animate().cancel();
            navigationDock.setVisibility(View.GONE);
        }
    }
    private void hideKeyboard(){
        if(root==null)return;
        InputMethodManager imm=(InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
        if(imm!=null)imm.hideSoftInputFromWindow(root.getWindowToken(),0);
        root.clearFocus();
    }
    // Legacy inset handling also includes the IME on non-session pages. The
    // per-page decor-fitting call below is restricted to Android 11–14.
    @SuppressWarnings("deprecation")
    private void installRoot(String nextPage,boolean sessionPage){
        PageHost.Motion motion=PageHost.Motion.NONE;
        if(canvas!=null&&foreground&&!page.equals(nextPage)){
            if(nextPage.equals("session"))motion=PageHost.Motion.SESSION_IN;
            else if(page.equals("session"))motion=PageHost.Motion.SESSION_OUT;
            else if(isRootTab(page)&&isRootTab(nextPage))motion=PageHost.Motion.TAB_FADE;
            else motion=navigatingBack||nextPage.equals("home")?PageHost.Motion.POP:PageHost.Motion.PUSH;
        }
        if(root!=null)hideKeyboard();page=nextPage;
        imeOpenOnNonSession=false;
        syncDock(nextPage, sessionPage);
        if (toastHost != null) toastHost.setBackdropSource(sessionPage ? null : pageHost);
        syncKeyboardCapture();
        // Remote controls own the IME inset. Android 11–14 otherwise also resize
        // the content, unlike Android 15's enforced edge-to-edge layout.
        if(Build.VERSION.SDK_INT>=30&&Build.VERSION.SDK_INT<35)getWindow().setDecorFitsSystemWindows(!sessionPage);
        signalBadge=null;identitySummary=null;announcementBadge=null;announcementView=null;announcementRefresh=null;
        activeTopBar=null;
        settingsUpdateDot=null;aboutUpdateDot=null;settingsUpdateButton=null;aboutUpdateRow=null;aboutUpdateLabel=null;
        previewSwitch=null;clearPreviewsButton=null;previewCleanupError=null;previewCards.clear();recentGrid=null;
        canvas=new FrameLayout(this);canvas.setBackgroundColor(sessionPage?Color.BLACK:ui.background);
        safeArea=new FrameLayout(this);canvas.addView(safeArea,new FrameLayout.LayoutParams(-1,-1));
        root=ui.pageColumn(sessionPage?0:nextPage.equals("home")?1200:nextPage.equals("settings")?1080:720);
        safeArea.addView(root,new FrameLayout.LayoutParams(-1,-1,Gravity.TOP|Gravity.CENTER_HORIZONTAL));
        buttonBar=null;
        if (Build.VERSION.SDK_INT>=35 && !sessionPage) {
            buttonBar=new View(this);
            canvas.addView(buttonBar,new FrameLayout.LayoutParams(0,0));
        }
        safeArea.setOnApplyWindowInsetsListener((view,insets)->{
            if (view==safeArea) layoutButtonBar(insets);
            if(sessionPage&&(pictureInPictureUi||isInPictureInPictureMode())){view.setPadding(0,0,0,0);return insets;}
            if(sessionPage&&Build.VERSION.SDK_INT>=30){
                android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                view.setPadding(bars.left,bars.top,bars.right,bars.bottom);
                if(controls!=null)controls.keyboardInsets(Math.max(0,insets.getInsets(WindowInsets.Type.ime()).bottom-bars.bottom),insets.isVisible(WindowInsets.Type.ime()),bars.bottom);
            } else {
                int left = insets.getSystemWindowInsetLeft();
                int top = insets.getSystemWindowInsetTop();
                int right = insets.getSystemWindowInsetRight();
                int bottom = insets.getSystemWindowInsetBottom();
                lastSafeLeft = left;
                lastSafeTop = top;
                lastSafeRight = right;
                lastSafeBottom = bottom;
                if (activeTopBar != null) {
                    view.setPadding(left, 0, right, bottom);
                    activeTopBar.setTopInset(top);
                } else {
                    view.setPadding(left, top, right, bottom);
                }
            }
            return insets;
        });
        root.setFocusableInTouchMode(true);pageHost.show(canvas,motion);
        applySystemBars();
    }
    // Some Android 15 taskbars tint the three buttons with the system palette even
    // when the app requests another appearance. Leave gesture insets transparent.
    private void layoutButtonBar(WindowInsets insets) {
        if (Build.VERSION.SDK_INT<35 || buttonBar==null) return;
        android.graphics.Insets buttons=android.graphics.Insets.min(
                insets.getInsets(WindowInsets.Type.navigationBars()),
                insets.getInsets(WindowInsets.Type.tappableElement()));
        int side=Math.max(buttons.left,buttons.right);
        int width=side>0?side:FrameLayout.LayoutParams.MATCH_PARENT;
        int height=side>0?FrameLayout.LayoutParams.MATCH_PARENT:buttons.bottom;
        int gravity=side==0?Gravity.BOTTOM:buttons.left>0?Gravity.LEFT:Gravity.RIGHT;
        FrameLayout.LayoutParams params=(FrameLayout.LayoutParams)buttonBar.getLayoutParams();
        if (params.width==width && params.height==height && params.gravity==gravity) return;
        buttonBar.setLayoutParams(new FrameLayout.LayoutParams(width,height,gravity));
        applySystemBars();
    }

    // Android 8–10 require system UI flags instead of WindowInsetsController.
    @SuppressWarnings("deprecation")
    private void applySystemBars() {
        boolean sessionPage = "session".equals(page);
        boolean immersive = sessionPage && !isInMultiWindowMode();
        boolean lightBars = !sessionPage && !ui.dark;
        if (Build.VERSION.SDK_INT < 35) {
            int color = sessionPage ? Color.BLACK : ui.background;
            getWindow().setStatusBarColor(color);
            getWindow().setNavigationBarColor(color);
        }
        if (video != null) {
            video.setSessionGestureExclusion(immersive && !isInPictureInPictureMode());
        }
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller == null) return;
            int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            boolean lightNavigation=lightBars;
            if (buttonBar!=null && buttonBar.getLayoutParams().height!=0) {
                UiModeManager uiModeManager = getSystemService(UiModeManager.class);
                lightNavigation = uiModeManager == null ? lightBars : switch(uiModeManager.getNightMode()) {
                    case UiModeManager.MODE_NIGHT_YES -> false;
                    case UiModeManager.MODE_NIGHT_NO -> true;
                    default -> lightBars;
                };
                buttonBar.setBackgroundColor(getColor(lightNavigation?R.color.app_background_light:R.color.app_background_dark));
            }
            int appearance=(lightBars?WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS:0)
                    | (lightNavigation?WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS:0);
            controller.setSystemBarsAppearance(appearance,light);
            int bars = WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars();
            if (immersive) {
                controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                controller.hide(bars);
            } else {
                controller.show(bars);
            }
        } else {
            int flags = lightBars ? View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR : 0;
            if (immersive) flags |= View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION;
            getWindow().getDecorView().setSystemUiVisibility(flags);
        }
    }
    private EditText field(String hint,int type){
        return field(ui, hint, type);
    }
    private EditText field(MobileUi fieldUi,String hint,int type){
        EditText v=new EditText(this);v.setHint(hint);v.setContentDescription(hint);v.setInputType(type);v.setSingleLine(true);v.setTextSize(15);v.setTextColor(fieldUi.ink);v.setHintTextColor(fieldUi.secondary);
        v.setPadding(dp(14),0,dp(14),0);v.setBackground(fieldUi.fieldBackground());v.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);return v;
    }
    private CheckBox styledCheckBox(String label) {
        CheckBox box = new CheckBox(this);
        box.setText(label);
        box.setTextColor(ui.ink);
        box.setTextSize(14);
        box.setButtonTintList(ColorStateList.valueOf(ui.blue));
        box.setMinHeight(dp(42));
        return box;
    }
    private void attachTopBar(FlTopBar topBar, View scrollView, View scrollInnerContent, int topGapPx) {
        activeTopBar = topBar;
        topBar.attachScroll(root, scrollView, scrollInnerContent, topGapPx);
        safeArea.addView(topBar, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        safeArea.setPadding(lastSafeLeft, 0, lastSafeRight, lastSafeBottom);
        topBar.setTopInset(lastSafeTop);
        safeArea.requestApplyInsets();
    }
    private LinearLayout navigationBar(String title, Runnable back) {
        LinearLayout bar = row();
        bar.setPadding(dp(16), 0, dp(16), 0);
        bar.addView(ui.iconButton("back", L10n.tr("返回"), this::navigateBack), ui.size(40, 40));
        TextView label = text(title, 16, true);
        label.setGravity(Gravity.CENTER);
        label.setSingleLine();
        label.setEllipsize(TextUtils.TruncateAt.END);
        bar.addView(label, new LinearLayout.LayoutParams(0, -1, 1));
        bar.addView(new View(this), ui.size(40, 40));
        backAction = back;
        return bar;
    }
    private LinearLayout navigation(String title, Runnable back) {
        LinearLayout bar = navigationBar(title, back);
        root.addView(bar, ui.size(-1, 54));
        return bar;
    }
    LinearLayout formRootPage(String name, String title) {
        return formRootPage(name, title, 720);
    }
    LinearLayout formRootPage(String name, String title, int maxWidthDp) {
        installRoot(name, false);
        LinearLayout bar = row();
        bar.setPadding(dp(16), dp(10), dp(16), dp(4));
        bar.addView(ui.pageTitle(title), new LinearLayout.LayoutParams(0, -2, 1));
        backAction = () -> home("");
        ScrollView scroll = new ScrollView(this);
        scroll.setId(R.id.page_scroll);
        scroll.setFillViewport(true);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, -1));
        LinearLayout content = column();
        content.setClipChildren(false);
        content.setClipToPadding(false);
        content.setPadding(dp(16), dp(8), dp(16), dp(104));
        scroll.addView(content);
        attachTopBar(new FlTopBar(ui, bar, 52, maxWidthDp), scroll, content, dp(8));
        return content;
    }
    LinearLayout formPage(String name, String title, Runnable back) {
        installRoot(name, false);
        LinearLayout bar = navigationBar(title, back);
        ScrollView scroll = new ScrollView(this);
        scroll.setId(R.id.page_scroll);
        scroll.setFillViewport(true);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, -1));
        LinearLayout content = column();
        content.setClipChildren(false);
        content.setClipToPadding(false);
        content.setPadding(dp(16), dp(10), dp(16), dp(28));
        scroll.addView(content);
        attachTopBar(new FlTopBar(ui, bar, 54, 720), scroll, content, dp(10));
        return content;
    }
    LinearLayout section(LinearLayout content,String title){
        return section(content,title,MobileUi.SETTINGS_CARD_RADIUS);
    }
    LinearLayout section(LinearLayout content,String title,int radius){
        return section(content,title,radius,null);
    }
    private LinearLayout section(LinearLayout content,String title,int radius,String help){
        if(!title.isEmpty()){
            TextView label=text(title,13,true);label.setTextColor(ui.secondary);label.setPadding(dp(12),dp(12),dp(12),dp(6));
            if(help!=null)label.setTooltipText(help);
            content.addView(label);
        }
        LinearLayout card=column();ui.card(card,radius);content.addView(card);return card;
    }
    void footer(LinearLayout content,String title){TextView v=text(title,12,false);v.setTextColor(ui.secondary);v.setLineSpacing(dp(3),1);v.setPadding(dp(12),dp(6),dp(12),dp(10));content.addView(v);}
    LinearLayout link(LinearLayout parent,String title,String detail,Runnable action){
        LinearLayout item=linkRow(parent,title,detail);
        item.setOnClickListener(v->action.run());
        return item;
    }
    private LinearLayout linkRow(LinearLayout parent,String title,String detail){
        LinearLayout item=row();item.setPadding(dp(16),dp(12),dp(14),dp(12));item.setMinimumHeight(dp(50));
        FlPressEffect.attachInk(item, Color.TRANSPARENT, 0, false, ui.dark);
        item.addView(text(title,15,false),new LinearLayout.LayoutParams(0,-2,1));
        TextView value=text(detail,13,false);value.setTextColor(ui.secondary);value.setPadding(0,0,dp(6),0);item.addView(value);
        item.addView(ui.icon("chevron",ui.mutedIcon),ui.size(16,16));
        item.setContentDescription(title+(detail.isEmpty()?"":"，"+detail));item.setClickable(true);item.setFocusable(true);parent.addView(item);
        return item;
    }
    private boolean isTablet(){
        boolean tablet=getResources().getConfiguration().smallestScreenWidthDp>=600;
        if(android.os.Build.VERSION.SDK_INT>=30){
            android.graphics.Rect bounds=getWindowManager().getMaximumWindowMetrics().getBounds();
            tablet|=Math.min(bounds.width(),bounds.height())>=dp(600);
        }
        return tablet;
    }
    // [custom] Follow system auto-rotate across non-session pages as well (instead of locking portrait on phones).
    private void updateHomeOrientation(){
        /* [upstream default]
        int orientation=isTablet()||isInMultiWindowMode()?ActivityInfo.SCREEN_ORIENTATION_FULL_USER:ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
        if(getRequestedOrientation()!=orientation)setRequestedOrientation(orientation);
        */
        remoteOrientation.reset(this);
    }
    private void home(String message){
        backAction=null;updateHomeOrientation();installRoot("home",false);
        LinearLayout toolbar=row();toolbar.setPadding(dp(16),dp(10),dp(16),dp(4));
        toolbar.addView(ui.pageTitle("CrossDesk"),new LinearLayout.LayoutParams(0,-2,1));
        signalBadge=text("",11,true);signalBadge.setGravity(Gravity.CENTER);signalBadge.setPadding(dp(10),0,dp(10),0);signalBadge.setSingleLine(true);
        signalBadge.setOnClickListener(v->{
            if(!preferences.getBoolean("networkConsent",false))consent(this::renderSignaling);
            else if(signalState==1)toast(L10n.tr("已连接 ")+serverKey());
            else {stopSignaling();ensureSignaling();}
        });renderSignaling();
        if (isIpDirectOnly()) {
            signalBadge.setVisibility(View.GONE);
            // [custom] Show the user-configured direct port dynamically and let users tap to edit it.
            LinearLayout modeChip = ui.chip(L10n.tr("IP 直连") + " · " + directPort(), ui.blue, ui.card, ui.secondary);
            modeChip.setBackground(FlPressEffect.inkDrawable(ui.card, dp(14), false, ui.dark));
            FlPressEffect.attachTint(modeChip, ui.dark);
            modeChip.setClickable(true);
            modeChip.setFocusable(true);
            modeChip.setOnClickListener(v -> editDirectPort());
            toolbar.addView(modeChip, ui.size(-2, 28));
        } else {
            toolbar.addView(signalBadge,ui.size(-2,28));
        }
        /* [custom] Official announcements toolbar button & top settings shortcut commented out (NavigationDock hosts Settings/About).
        FrameLayout announcementButton=(FrameLayout)ui.iconButton("envelope",L10n.tr("通知公告"),this::announcements);announcementButton.setClipChildren(false);toolbar.setClipChildren(false);toolbar.setClipToPadding(false);
        announcementBadge=text("",10,true);announcementBadge.setTextColor(Color.WHITE);announcementBadge.setGravity(Gravity.CENTER);announcementBadge.setMinWidth(dp(16));announcementBadge.setPadding(dp(4),0,dp(4),0);announcementBadge.setBackground(ui.background(DANGER_FILL,12));announcementBadge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout.LayoutParams badgePosition=new FrameLayout.LayoutParams(-2,dp(16),Gravity.TOP|Gravity.END);badgePosition.topMargin=-dp(3);badgePosition.setMarginEnd(-dp(5));announcementButton.addView(announcementBadge,badgePosition);renderAnnouncements();
        toolbar.addView(announcementButton,ui.size(40,40));View spacer=new View(this);toolbar.addView(spacer,ui.size(12,1));
        FrameLayout settingsButton=(FrameLayout)ui.iconButton("settings",L10n.tr("设置"),this::settings);settingsButton.setClipChildren(false);settingsUpdateButton=settingsButton;
        TextView updateBadge=text("!",10,true);updateBadge.setTextColor(Color.WHITE);updateBadge.setGravity(Gravity.CENTER);updateBadge.setIncludeFontPadding(false);updateBadge.setBackground(ui.background(DANGER_FILL,8));updateBadge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);settingsUpdateDot=updateBadge;
        FrameLayout.LayoutParams updatePosition=new FrameLayout.LayoutParams(dp(16),dp(16),Gravity.TOP|Gravity.END);updatePosition.topMargin=-dp(3);updatePosition.setMarginEnd(-dp(5));settingsButton.addView(settingsUpdateDot,updatePosition);
        toolbar.addView(settingsButton,ui.size(40,40));
        */
        renderAppUpdates();
        HomeLayout layout=new HomeLayout(ui);root.addView(layout,new LinearLayout.LayoutParams(-1,-1));
        attachTopBar(new FlTopBar(ui, toolbar, 52, 1200), layout, layout.panels, dp(8));
        LinearLayout content=layout.panels;

        // [custom] Redesigned spacious 3-tier Quick Connect card (Header+ViewOnly -> Full-width Input -> Full-width CTA).
        LinearLayout connection=column();connection.setPadding(dp(16),dp(14),dp(16),dp(16));content.addView(ui.shadowCard(connection,24));
        LinearLayout connectionHeader = row();
        MobileUi.Icon remoteIcon = ui.icon("display", ui.blue);
        LinearLayout.LayoutParams iconLp = ui.size(16, 16);
        iconLp.rightMargin = dp(8);
        connectionHeader.addView(remoteIcon, iconLp);
        connectionHeader.addView(text(L10n.tr("远程桌面"), 15, true), new LinearLayout.LayoutParams(0, -2, 1));
        TextView viewOnlyLabel = text(L10n.tr("仅观看"), 12, false);
        viewOnlyLabel.setTextColor(ui.secondary);
        viewOnlyLabel.setPadding(dp(6), dp(4), dp(8), dp(4));
        connectionHeader.addView(viewOnlyLabel);
        FlSwitch viewOnly = new FlSwitch(ui);
        viewOnly.setContentDescription(L10n.tr("仅观看"));
        viewOnly.setChecked(connectViewOnly);
        viewOnlyLabel.setOnClickListener(v -> viewOnly.performClick());
        connectionHeader.addView(viewOnly);
        connection.addView(connectionHeader, ui.size(-1, -2));
        ui.gap(connection, 12);

        String savedRemote = preferences.getString("lastRemote", "");
        String[] savedParts = splitDirectEndpoint(savedRemote);
        FrameLayout entryBox = new FrameLayout(this);
        remote=field(L10n.tr(isIpDirectOnly() ? "输入 IP 或域名，可指定端口" : "输入设备 ID、IP 或域名"), InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_URI | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        remote.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_GO | android.view.inputmethod.EditorInfo.IME_FLAG_FORCE_ASCII);
        remote.setTextSize(15);
        remote.setFontFeatureSettings("tnum");
        remote.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        remote.setPadding(dp(14), 0, dp(40), 0);
        remote.setText(isIpDirectOnly() ? savedParts[0] : formatId(savedRemote));
        entryBox.addView(remote, new FrameLayout.LayoutParams(-1, dp(46)));

        FrameLayout clearBtn = new FrameLayout(this);
        clearBtn.setContentDescription(L10n.tr("清空"));
        clearBtn.setBackground(FlPressEffect.inkDrawable(Color.TRANSPARENT, dp(18), false, ui.dark));
        clearBtn.setClickable(true);
        clearBtn.setFocusable(true);
        clearBtn.addView(ui.icon("close", ui.mutedIcon), new FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER));
        clearBtn.setOnClickListener(v -> { remote.setText(""); remote.requestFocus(); });
        FrameLayout.LayoutParams clearLp = new FrameLayout.LayoutParams(dp(34), dp(34), Gravity.END | Gravity.CENTER_VERTICAL);
        clearLp.rightMargin = dp(4);
        entryBox.addView(clearBtn, clearLp);

        if (isIpDirectOnly()) {
            // [custom] Dedicated inline port input alongside IP/domain (defaults to configured directPort, overridable per connection).
            LinearLayout inputRow = row();
            inputRow.addView(entryBox, new LinearLayout.LayoutParams(0, dp(46), 1));
            TextView colon = text(":", 15, true);
            colon.setTextColor(ui.secondary);
            colon.setPadding(dp(6), 0, dp(6), 0);
            inputRow.addView(colon, ui.size(-2, -2));
            remotePort = field(String.valueOf(directPort()), InputType.TYPE_CLASS_NUMBER);
            remotePort.setContentDescription(L10n.tr("端口"));
            remotePort.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_GO);
            remotePort.setGravity(Gravity.CENTER);
            remotePort.setPadding(dp(8), 0, dp(8), 0);
            remotePort.setFontFeatureSettings("tnum");
            remotePort.setFilters(new InputFilter[]{new InputFilter.LengthFilter(5)});
            remotePort.setText(savedParts[1]);
            remotePort.setOnEditorActionListener((v, actionId, event) -> {
                if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_GO
                        || actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                    if (!id().isEmpty()) promptHomeConnection();
                    return true;
                }
                return false;
            });
            inputRow.addView(remotePort, ui.size(84, 46));
            connection.addView(inputRow, ui.size(-1, 46));
        } else {
            remotePort = null;
            connection.addView(entryBox, ui.size(-1, 46));
        }
        ui.gap(connection, 12);

        TextView connect=ui.primary(L10n.tr(connectViewOnly ? "仅观看连接" : "连接远程桌面"),this::promptHomeConnection);
        connect.setContentDescription(L10n.tr("连接"));
        connection.addView(connect, ui.size(-1, 44));
        viewOnly.setOnCheckedChangeListener((button, checked) -> {
            connectViewOnly = checked;
            connect.setText(L10n.tr(checked ? "仅观看连接" : "连接远程桌面"));
        });
        remote.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_GO
                    || actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                if (!id().isEmpty()) promptHomeConnection();
                return true;
            }
            return false;
        });
        Runnable update=()->{
            boolean empty = id().isEmpty();
            connect.setEnabled(!empty);
            connect.setAlpha(empty ? .45f : 1f);
            clearBtn.setVisibility(remote.getText().length() > 0 ? View.VISIBLE : View.GONE);
        };update.run();
        remote.addTextChangedListener(new TextWatcher(){boolean editing;public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){update.run();}public void afterTextChanged(Editable value){if(editing||isIpDirectOnly())return;String formatted=formatId(value.toString());if(!formatted.equals(value.toString())){editing=true;int cursor=remote.getSelectionStart(),digits=value.subSequence(0,Math.max(0,cursor)).toString().replaceAll("[^0-9]","").length();remote.setText(formatted);remote.setSelection(Math.min(formatted.length(),digits+Math.max(0,digits-1)/3));editing=false;}}});

        LinearLayout recent = column();
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(18);content.addView(recent,p);
        JSONArray records=history.list(serverKey());recentPresence.watch(records,android.os.SystemClock.elapsedRealtime());
        LinearLayout heading=row();heading.setPadding(dp(4),dp(2),dp(4),dp(8));
        TextView recentHeading = text(L10n.tr("最近连接"), 13, true);
        recentHeading.setTextColor(ui.secondary);
        heading.addView(recentHeading, new LinearLayout.LayoutParams(0, -2, 1));
        if(!serverKey().equals(recentFilterServer)){recentFilter=null;recentFilterServer=serverKey();}
        if(records.length()>0){
            recentCount=text("",12,false);recentCount.setTextColor(ui.secondary);recentCount.setFontFeatureSettings("tnum");heading.addView(recentCount);
            recentFilterButton=text("",12,true);recentFilterButton.setTextColor(ui.blue);
            recentFilterButton.setSingleLine();recentFilterButton.setEllipsize(TextUtils.TruncateAt.END);
            recentFilterButton.setMaxWidth(dp(120));recentFilterButton.setPadding(dp(10),dp(4),dp(10),dp(4));
            recentFilterButton.setBackground(FlPressEffect.inkDrawable(ui.card, dp(14), false, ui.dark));
            recentFilterButton.setGravity(Gravity.CENTER);recentFilterButton.setOnClickListener(v->showRecentFilter());
            LinearLayout.LayoutParams flp = ui.size(-2, 28);flp.leftMargin = dp(8);
            heading.addView(recentFilterButton, flp);
        }
        recent.addView(heading);
        if(records.length()==0){
            LinearLayout empty = column();
            ui.card(empty, 22);
            empty.setPadding(dp(20), dp(26), dp(20), dp(26));
            empty.setGravity(Gravity.CENTER);
            recent.addView(empty, new LinearLayout.LayoutParams(-1, -2));
            empty.addView(ui.icon("history",ui.mutedIcon),ui.size(30,30));ui.gap(empty,10);
            TextView emptyTitle=text(L10n.tr("还没有连接记录"),15,true);emptyTitle.setGravity(Gravity.CENTER);empty.addView(emptyTitle);ui.gap(empty,6);TextView hint=text(L10n.tr("成功连接后，这里会显示最近的远程设备。"),12,false);hint.setTextColor(ui.secondary);hint.setGravity(Gravity.CENTER);empty.addView(hint);
        }else{
            recentGrid = column();
            recent.addView(recentGrid, new LinearLayout.LayoutParams(-1, -2));
            recentGrid.addOnLayoutChangeListener((view,left,top,right,bottom,oldLeft,oldTop,oldRight,oldBottom)->{
                int width=right-left;if(width<=0)return;
                // [custom] Narrow areas (<400dp) use compact single-column cards; tablet landscape right panes (>=400dp) use 2–3 preview columns.
                int columns = width < dp(400) ? 1 : Math.max(2, Math.min(3, (width + dp(12)) / dp(216)));
                if(columns!=recentColumns){recentColumns=columns;view.post(()->{if(view==recentGrid)renderRecentConnections();});}
            });renderRecentConnections();
        }
        if(!message.isEmpty())pendingConnectionMessage=message;
        showConnectionMessage();
    }
    private void showConnectionMessage(){
        if(pendingConnectionMessage.isEmpty()||!foreground||isFinishing()||isDestroyed())return;
        if(connectionDialog!=null)connectionDialog.dismiss();
        String msg = pendingConnectionMessage;
        pendingConnectionMessage = "";
        connectionDialog = new FlDialog(ui)
                .title(L10n.tr("连接提示"))
                .message(msg)
                .action(L10n.tr("复制最近故障信息"), FlDialog.ButtonTone.NEUTRAL, () -> copyDiagnostics(true))
                .action(L10n.tr("确定"), FlDialog.ButtonTone.PRIMARY, null)
                .show();
        connectionDialog.setOnDismissListener(dialog -> connectionDialog = null);
    }
    private String id(){String value=remote.getText().toString().trim();return value.matches("[0-9 ]+")?value.replace(" ",""):value;}
    static String formatId(String value) {
        String target = value.replace(" ", "");
        return target.matches("[0-9]{1,9}") ? target.replaceAll("(.{3})(?=.)", "$1 ") : value;
    }
    private void renderRecentConnections(){
        if(recentGrid==null)return;
        JSONArray all = history.list(serverKey());
        if (recentFilter != null && !recentFilter.isEmpty() && !RecentConnections.availableGroups(all).contains(recentFilter)) {
            recentFilter = null;
        }
        JSONArray records = recentPresence.ordered(all, android.os.SystemClock.elapsedRealtime());
        if (recentFilter != null) {
            JSONArray filtered = new JSONArray();
            for (int i = 0; i < records.length(); i++) {
                JSONObject item = records.optJSONObject(i);
                Set<String> groups = RecentConnections.groups(item);
                if (recentFilter.isEmpty() ? groups.isEmpty() : groups.contains(recentFilter)) filtered.put(item);
            }
            records = filtered;
        }
        recentCount.setText(L10n.format("{0} 台设备",records.length()));
        recentFilterButton.setText(recentGroupLabel(recentFilter)+" ▾");
        recentFilterButton.setContentDescription(L10n.tr("分组")+" · "+recentGroupLabel(recentFilter));
        recentGrid.removeAllViews();previewCards.clear();
        if(records.length()==0){
            TextView empty=text(L10n.tr("该分组暂无近期连接"),13,false);
            empty.setGravity(Gravity.CENTER);empty.setTextColor(ui.secondary);recentGrid.addView(empty,ui.size(-1,64));
        }
        if (recentColumns == 1) {
            for (int i = 0; i < records.length(); i++) {
                if (i > 0) ui.gap(recentGrid, 10);
                recentGrid.addView(recentCompactCard(records.optJSONObject(i)), new LinearLayout.LayoutParams(-1, -2));
            }
        } else {
            for(int i=0;i<records.length();i+=recentColumns){LinearLayout line=row();line.setGravity(Gravity.TOP);recentGrid.addView(line);for(int j=i;j<i+recentColumns;j++){View card=j<records.length()?recentCard(records.optJSONObject(j)):new View(this);LinearLayout.LayoutParams cell=new LinearLayout.LayoutParams(0,-2,1);if(j>i)cell.setMarginStart(dp(12));line.addView(card,cell);}ui.gap(recentGrid,12);}
        }
    }
    private String recentGroupLabel(String filter) {
        if (filter == null) return L10n.tr("全部设备");
        return filter.isEmpty() ? L10n.tr("未分组") : filter;
    }
    private void showRecentFilter() {
        String server = serverKey();
        List<String> filters = new ArrayList<>();
        filters.add(null);
        filters.add("");
        String[] groups = RecentConnections.availableGroups(history.list(server)).toArray(new String[0]);
        java.util.Collections.addAll(filters, groups);
        MobileUi sheetUi = ui.elevated();
        LinearLayout body = sheetUi.column();
        body.setPadding(dp(18), dp(6), dp(18), dp(18));
        TextView heading = sheetUi.text(L10n.tr("分组"), 16, true);
        heading.setPadding(dp(8), dp(4), dp(8), dp(10));
        body.addView(heading);
        LinearLayout list = sheetUi.column();
        sheetUi.card(list, 20);
        final Dialog[] holder = {null};
        for (int i = 0; i < filters.size(); i++) {
            String value = filters.get(i);
            boolean active = java.util.Objects.equals(value, recentFilter);
            if (i > 0) sheetUi.divider(list);
            LinearLayout row = sheetUi.row();
            row.setPadding(dp(16), dp(12), dp(16), dp(12));
            row.setMinimumHeight(dp(48));
            FlPressEffect.attachInk(row, Color.TRANSPARENT, 0, false, ui.dark);
            TextView label = sheetUi.text(recentGroupLabel(value), 15, active);
            label.setTextColor(active ? sheetUi.blue : sheetUi.ink);
            row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
            if (active) row.addView(sheetUi.icon("check", sheetUi.blue), ui.size(16, 16));
            row.setClickable(true);
            row.setFocusable(true);
            row.setOnClickListener(v -> {
                if (holder[0] != null) holder[0].dismiss();
                if (!server.equals(serverKey())) return;
                recentFilter = value;
                renderRecentConnections();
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
        MobileUi sheetUi = ui.elevated();
        LinearLayout body = sheetUi.column();
        body.setPadding(dp(18), dp(6), dp(18), dp(18));
        TextView heading = sheetUi.text(L10n.tr("删除分组"), 16, true);
        heading.setPadding(dp(8), dp(4), dp(8), dp(10));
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
            row.setPadding(dp(16), 0, dp(16), 0);
            FlPressEffect.attachInk(row, Color.TRANSPARENT, 0, false, ui.dark);
            list.addView(row, ui.size(-1, 48));
        }
        body.addView(list);
        holder[0] = FlSnapSheet.show(ui, body, true, true, false, null);
    }
    private void confirmDeleteGroup(String server, String group) {
        new FlDialog(ui)
                .title(group)
                .message(L10n.tr("组内设备和连接记录将保留。"))
                .action(L10n.tr("取消"), FlDialog.ButtonTone.NEUTRAL, null)
                .action(L10n.tr("删除分组"), FlDialog.ButtonTone.DESTRUCTIVE, () -> {
                    if (!server.equals(serverKey())) return;
                    if (!history.deleteGroup(server, group)) toast(L10n.tr("保存失败，请重试"));
                    renderRecentConnections();
                }).show();
    }
    /** [custom] Compact single-column horizontal device card for phones (full address visibility, no thumbnail overlap). */
    private View recentCompactCard(JSONObject item) {
        if (item == null) return new View(this);
        String id = item.optString("id"), platform = item.optString("platform");
        String server = serverKey();
        LinearLayout card = row();
        card.setPadding(dp(12), dp(11), dp(8), dp(11));
        card.setBackground(FlPressEffect.inkDrawable(ui.card, dp(20), false, ui.dark));
        SuperellipseDrawable.clipView(card, dp(20));

        FrameLayout thumb = new FrameLayout(this);
        int color = platform.equals("windows") ? 0xFF2E6BC6 : platform.equals("macos") ? 0xFF7B57C4 : platform.equals("linux") ? 0xFFB5662B : 0xFF606C7D;
        thumb.setBackground(ui.background(color, 12));
        SuperellipseDrawable.clipView(thumb, dp(12));
        String shortPlatform = platform.equals("windows") ? "Win" : platform.equals("macos") ? "Mac" : platform.equals("linux") ? "Linux" : "PC";
        TextView badge = text(shortPlatform, 12, true);
        badge.setGravity(Gravity.CENTER);
        badge.setTextColor(Color.WHITE);
        thumb.addView(badge, new FrameLayout.LayoutParams(-1, -1));
        ImageView image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setVisibility(View.GONE);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        thumb.addView(image, new FrameLayout.LayoutParams(-1, -1));
        Runnable load = () -> {
            if (!image.isAttachedToWindow()) return;
            Object binding = new Object();
            image.setTag(binding);
            image.setImageDrawable(null);
            image.setVisibility(View.GONE);
            badge.setVisibility(View.VISIBLE);
            previews.load(server, id, bitmap -> {
                if (image.getTag() != binding || !image.isAttachedToWindow()) {
                    if (bitmap != null) bitmap.recycle();
                    return;
                }
                if (bitmap != null) {
                    image.setImageBitmap(bitmap);
                    image.setVisibility(View.VISIBLE);
                    badge.setVisibility(View.GONE);
                }
            });
        };
        previewCards.add(load);
        image.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            public void onViewAttachedToWindow(View view) { load.run(); }
            public void onViewDetachedFromWindow(View view) { image.setTag(null); }
        });
        if (image.isAttachedToWindow()) load.run();
        card.addView(thumb, ui.size(64, 42));

        String title = RecentConnections.displayName(item);
        boolean online = recentPresence.isOnline(id, android.os.SystemClock.elapsedRealtime());
        String availability = id.contains(":") ? "IP" : online ? L10n.tr("在线") : L10n.tr("离线");

        LinearLayout info = column();
        info.setPaddingRelative(dp(12), 0, dp(4), 0);
        LinearLayout topLine = row();
        TextView name = text(title, 14, true);
        name.setSingleLine();
        name.setEllipsize(TextUtils.TruncateAt.END);
        topLine.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        TextView presence = text(availability, 11, true);
        presence.setSingleLine();
        presence.setTextColor(id.contains(":") ? ui.blue : online ? ui.green : ui.secondary);
        LinearLayout.LayoutParams pLp = ui.size(-2, -2);
        pLp.leftMargin = dp(6);
        topLine.addView(presence, pLp);
        info.addView(topLine);
        ui.gap(info, 4);

        LinearLayout bottomLine = row();
        TextView detail = text(id.contains(":") ? id : "ID " + id, 12, false);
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
            keySize.leftMargin = dp(5);
            bottomLine.addView(key, keySize);
        }
        Set<String> groups = RecentConnections.groups(item);
        if (!groups.isEmpty()) {
            TextView groupNames = text("· " + TextUtils.join(" · ", groups), 11, false);
            groupNames.setTextColor(ui.secondary);
            groupNames.setSingleLine();
            groupNames.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams gLp = ui.size(-2, -2);
            gLp.leftMargin = dp(5);
            bottomLine.addView(groupNames, gLp);
        }
        info.addView(bottomLine);
        card.addView(info, new LinearLayout.LayoutParams(0, -2, 1));

        Runnable actions = () -> showRecentActions(server, item);
        ImageButton more = new ImageButton(this);
        more.setImageResource(R.drawable.ic_more_horizontal);
        more.setScaleType(ImageView.ScaleType.CENTER);
        more.setBackground(FlPressEffect.inkDrawable(Color.TRANSPARENT, dp(18), false, ui.dark));
        more.setPadding(0, 0, 0, 0);
        more.setColorFilter(ui.mutedIcon);
        more.setContentDescription(L10n.tr("更多操作"));
        FlPressEffect.attachElastic(more);
        more.setOnClickListener(v -> actions.run());
        card.addView(more, ui.size(36, 36));

        card.setContentDescription(L10n.tr("连接 ") + title + "，ID " + id + (item.optBoolean("remember") ? L10n.tr("，已保存密码") : "") + "，" + availability);
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(v -> promptConnection(id));
        card.setOnLongClickListener(v -> { actions.run(); return true; });
        return card;
    }

    private View recentCard(JSONObject item){
        if(item==null)return new View(this);String id=item.optString("id"),platform=item.optString("platform");
        LinearLayout card=column();
        card.setBackground(FlPressEffect.inkDrawable(ui.card, dp(20), false, ui.dark));
        SuperellipseDrawable.clipView(card, dp(20));
        FrameLayout preview=new FrameLayout(this){@Override protected void onMeasure(int w,int h){super.onMeasure(w,MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(w)*9/16,MeasureSpec.EXACTLY));}};
        int color=platform.equals("windows")?0xFF2E6BC6:platform.equals("macos")?0xFF7B57C4:platform.equals("linux")?0xFFB5662B:0xFF606C7D;preview.setBackgroundColor(color);
        TextView label=text(platform.equals("windows")?"Windows":platform.equals("macos")?"macOS":platform.equals("linux")?"Linux":L10n.tr("远程电脑"),14,true);label.setGravity(Gravity.CENTER);label.setTextColor(Color.WHITE);preview.addView(label,new FrameLayout.LayoutParams(-1,-1));card.addView(preview,ui.size(-1,80));
        ImageView image=new ImageView(this);image.setScaleType(ImageView.ScaleType.CENTER_CROP);image.setVisibility(View.GONE);image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);preview.addView(image,new FrameLayout.LayoutParams(-1,-1));
        String server=serverKey();Runnable load=()->{if(!image.isAttachedToWindow())return;Object binding=new Object();image.setTag(binding);image.setImageDrawable(null);image.setVisibility(View.GONE);label.setVisibility(View.VISIBLE);
            previews.load(server,id,bitmap->{if(image.getTag()!=binding||!image.isAttachedToWindow()){if(bitmap!=null)bitmap.recycle();return;}if(bitmap!=null){image.setImageBitmap(bitmap);image.setVisibility(View.VISIBLE);label.setVisibility(View.GONE);}});};previewCards.add(load);image.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){public void onViewAttachedToWindow(View view){load.run();}public void onViewDetachedFromWindow(View view){image.setTag(null);}});if(image.isAttachedToWindow())load.run();
        Runnable actions=()->showRecentActions(server,item);
        ImageButton more = new ImageButton(this);
        more.setImageResource(R.drawable.ic_more_horizontal);
        more.setScaleType(ImageView.ScaleType.CENTER);
        more.setBackground(new InsetDrawable(FlPressEffect.inkDrawable(ui.floating, dp(12), false, ui.dark), dp(6), dp(8), dp(6), dp(8)));
        more.setPadding(0, 0, 0, 0);
        more.setColorFilter(ui.ink);
        more.setContentDescription(L10n.tr("更多操作"));
        FlPressEffect.attachElastic(more);
        more.setOnClickListener(v -> actions.run());
        preview.addView(more, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.TOP | Gravity.END));
        String title=RecentConnections.displayName(item);
        LinearLayout caption=column();caption.setPadding(dp(12),dp(9),dp(12),dp(10));TextView name=text(title,14,true);name.setSingleLine();name.setEllipsize(TextUtils.TruncateAt.END);caption.addView(name);ui.gap(caption,4);
        Set<String> groups=RecentConnections.groups(item);
        if(!groups.isEmpty()){
            TextView groupNames=text(TextUtils.join(" · ",groups),11,false);groupNames.setTextColor(ui.secondary);
            groupNames.setSingleLine();groupNames.setEllipsize(TextUtils.TruncateAt.END);caption.addView(groupNames);ui.gap(caption,3);
        }
        LinearLayout details=row();TextView detail=text(id.contains(":") ? id : "ID "+id,11,false);detail.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));detail.setFontFeatureSettings("tnum");detail.setTextColor(ui.secondary);detail.setSingleLine();detail.setEllipsize(TextUtils.TruncateAt.END);details.addView(detail,new LinearLayout.LayoutParams(0,-2,1));
        if(item.optBoolean("remember")){View key=ui.icon("key",ui.secondary);key.setContentDescription(L10n.tr("已保存密码"));LinearLayout.LayoutParams keySize=ui.size(11,11);keySize.leftMargin=dp(4);details.addView(key,keySize);}
        boolean online=recentPresence.isOnline(id,android.os.SystemClock.elapsedRealtime());String availability=id.contains(":")?"IP":online?L10n.tr("在线"):L10n.tr("离线");TextView presence=text(availability,11,true);presence.setSingleLine();presence.setTextColor(id.contains(":")?ui.blue:online?ui.green:ui.secondary);LinearLayout.LayoutParams presenceSize=ui.size(-2,-2);presenceSize.leftMargin=dp(6);details.addView(presence,presenceSize);caption.addView(details);card.addView(caption);
        card.setContentDescription(L10n.tr("连接 ")+title+"，ID "+id+(item.optBoolean("remember")?L10n.tr("，已保存密码"):"")+"，"+availability);card.setClickable(true);card.setFocusable(true);card.setOnClickListener(v->promptConnection(id));
        card.setOnLongClickListener(v->{actions.run();return true;});return card;
    }
    private void showRecentActions(String server, JSONObject item) {
        String id = item.optString("id");
        List<String> actions = new ArrayList<>(Arrays.asList("仅观看", "修改名称", "修改分组", "修改连接密码"));
        if (RecentConnections.supportsWindowsUnlock(item)) actions.add("修改锁屏密码");
        actions.add("删除记录");
        MobileUi sheetUi = ui.elevated();
        LinearLayout body = sheetUi.column();
        body.setPadding(dp(18), dp(8), dp(18), dp(18));
        TextView heading = sheetUi.text(RecentConnections.displayName(item), 18, true);
        heading.setPadding(dp(8), dp(6), dp(8), dp(12));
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
                    case "仅观看" -> promptConnection(id, true);
                    case "修改名称" -> editRecentDevice(server, item, false);
                    case "修改分组" -> editRecentDevice(server, item, true);
                    case "修改连接密码" -> editRecentPassword(server, item, false);
                    case "修改锁屏密码" -> editRecentPassword(server, item, true);
                    case "删除记录" -> { history.delete(server, id); home(""); }
                }
            });
            row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            row.setTypeface(danger ? Typeface.create("sans-serif-medium", Typeface.BOLD) : Typeface.DEFAULT);
            row.setPadding(dp(18), 0, dp(18), 0);
            FlPressEffect.attachInk(row, Color.TRANSPARENT, 0, false, ui.dark);
            list.addView(row, ui.size(-1, 52));
        }
        body.addView(list);
        holder[0] = FlSnapSheet.show(ui, body, true, true, false, null);
    }
    private void editRecentPassword(String server, JSONObject item, boolean lock) {
        String id = item.optString("id");
        MobileUi dialogUi = ui.elevated();
        LinearLayout fields = column();
        fields.addView(text(RecentConnections.displayName(item) + " · " + id, 13, false));
        ui.gap(fields, 12);
        LinearLayout passwordRow = row();
        SuperellipseDrawable pwdBg = dialogUi.background(dialogUi.block, 14);
        pwdBg.setStroke(Math.max(1, dp(0.75f)), ui.dark ? 0x24FFFFFF : 0x16000000);
        passwordRow.setBackground(pwdBg);
        // [custom] Disable IME suggestions & allow visibility toggle so space characters in Windows lock passwords are preserved and verifiable.
        EditText password = field(dialogUi, lock ? L10n.tr("Windows 锁屏密码或 PIN") : L10n.tr("访问密码"),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        password.setBackgroundColor(Color.TRANSPARENT);
        password.setSaveEnabled(false);
        passwordRow.addView(password, new LinearLayout.LayoutParams(0, dp(48), 1));
        final FrameLayout[] eyeHolder = {null};
        eyeHolder[0] = ui.ghostIconButton("eye", L10n.tr("显示密码"), ui.secondary, 20, () -> {
            boolean hidden = password.getTransformationMethod() != null;
            password.setTransformationMethod(hidden ? null : PasswordTransformationMethod.getInstance());
            password.setSelection(password.length());
            ((MobileUi.Icon) eyeHolder[0].getChildAt(0)).setName(hidden ? "eye_off" : "eye");
        });
        LinearLayout.LayoutParams eyeLp = ui.size(40, 40);
        eyeLp.rightMargin = dp(4);
        passwordRow.addView(eyeHolder[0], eyeLp);
        fields.addView(passwordRow, ui.size(-1, -2));
        CheckBox blank = blankAccountOption(password);
        /* [upstream default] if (lock && "windows".equals(item.optString("platform"))) fields.addView(blank); */
        ui.gap(fields, 8);
        String hint = lock ? L10n.tr("保存在本机，供锁屏时一键填入并回车解锁；留空保存可清除。")
                : (id.contains(":") ? L10n.tr("访问密码必须为 6 位英文字母或数字，区分大小写。")
                : L10n.tr("请输入 1–6 位英文字母或数字密码"));
        TextView hintView = text(hint, 13, false);
        hintView.setTextColor(ui.secondary);
        fields.addView(hintView);
        final Dialog[] holder = {null};
        Runnable submitPassword = () -> {
            if (!server.equals(serverKey())) { if (holder[0] != null) holder[0].dismiss(); return; }
            String error = history.editPassword(server, id, lock, password.getText().toString(), blank.isChecked());
            if (!error.isEmpty()) { showToast(error, FlToastHost.Tone.ERROR); return; }
            if (holder[0] != null) holder[0].dismiss();
            renderRecentConnections();
        };
        password.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        password.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE
                    || actionId == android.view.inputmethod.EditorInfo.IME_ACTION_GO) {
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
    private CheckBox blankAccountOption(EditText password) {
        CheckBox blank = styledCheckBox(L10n.tr("此账号未设置密码"));
        blank.setOnCheckedChangeListener((button, checked) -> {
            password.setEnabled(!checked);
            if (checked) password.setText("");
        });
        return blank;
    }
    private void editRecentDevice(String server, JSONObject item, boolean editGroups) {
        String id = item.optString("id");
        String title = RecentConnections.displayName(item);
        MobileUi dialogUi = ui.elevated();
        LinearLayout fields = column();
        TextView sub = text(editGroups ? title + " · " + id : id, 12, false);
        sub.setTextColor(ui.secondary);
        fields.addView(sub);
        ui.gap(fields, 10);
        EditText input = field(dialogUi, editGroups ? L10n.tr("新建分组（可选）") : item.optString("name", id), InputType.TYPE_CLASS_TEXT);
        Set<String> selected = RecentConnections.groups(item);
        if (editGroups) {
            addGroupChoices(fields, input, selected, RecentConnections.availableGroups(history.list(server)));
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
                        history.edit(server, id, null, selected);
                    } else {
                        history.edit(server, id, value, null);
                    }
                    renderRecentConnections();
                }).show();
    }
    private void addGroupChoices(LinearLayout fields, EditText input, Set<String> selected, Set<String> groups) {
        CheckBox ungrouped = styledCheckBox(L10n.tr("未分组"));
        fields.addView(ungrouped);
        Runnable updateUngrouped = () -> ungrouped.setChecked(selected.isEmpty() && input.getText().toString().trim().isEmpty());
        List<CheckBox> choices = new ArrayList<>();
        for (String group : groups) {
            CheckBox choice = styledCheckBox(group);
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
    private void promptHomeConnection() {
        int fallbackPort = directPort();
        if (isIpDirectOnly() && remotePort != null) {
            String rawPort = remotePort.getText().toString().trim();
            if (!rawPort.isEmpty()) {
                int parsed;
                try { parsed = Integer.parseInt(rawPort); }
                catch (NumberFormatException error) { parsed = -1; }
                if (parsed < 1 || parsed > 65535) {
                    remotePort.setError(L10n.tr("请输入 1–65535 范围内的端口"));
                    remotePort.requestFocus();
                    return;
                }
                fallbackPort = parsed;
            }
        }
        promptConnection(id(), connectViewOnly, fallbackPort, true);
    }
    private void promptConnection(String id){
        promptConnection(id, connectViewOnly, directPort(), false);
    }
    private void promptConnection(String id, boolean viewOnly){
        promptConnection(id, viewOnly, directPort(), false);
    }
    private void promptConnection(String id, boolean viewOnly, int fallbackPort, boolean fromHomeInput){
        if (session != null || (passwordDialog != null && passwordDialog.isShowing()) ||
                (privacyDialog != null && privacyDialog.isShowing())) return;
        hideKeyboard();
        final String target;
        if (isIpDirectOnly()) {
            if (id.matches("[0-9]{9}")) {
                remote.setError(L10n.tr("当前为仅 IP 直连模式，请输入 IP 或域名"));
                remote.requestFocus();
                return;
            }
            target = NativeSession.directEndpoint(id, fallbackPort);
            if (target.isEmpty()) { remote.setError(L10n.tr("请输入有效的 IP 地址或域名")); remote.requestFocus(); return; }
            if (fromHomeInput) {
                String[] parts = splitDirectEndpoint(target);
                if (!parts[0].equals(remote.getText().toString().trim())) remote.setText(parts[0]);
                if (remotePort != null && !parts[1].equals(remotePort.getText().toString().trim())) remotePort.setText(parts[1]);
            }
            connectOrPrompt(target, viewOnly);
            return;
        }
        target = id.matches("[0-9]{9}") ? id : NativeSession.directEndpoint(id, fallbackPort);
        if (target.isEmpty()) { remote.setError(L10n.tr("请输入设备 ID、IP 或域名")); remote.requestFocus(); return; }
        if (fromHomeInput && !target.equals(id())) remote.setText(formatId(target));
        if(!preferences.getBoolean("networkConsent",false)){consent(()->connectOrPrompt(target, viewOnly));return;}connectOrPrompt(target, viewOnly);
    }
    private void connectOrPrompt(String id, boolean viewOnly){
        expectedHostKey=history.fingerprint(serverKey(),id);
        String stored;
        try{stored=history.password(serverKey(),id);}catch(Exception error){passwordSheet(id,L10n.tr("已保存密码无法读取，请重新输入"),true,viewOnly);return;}
        if(!stored.isEmpty()){rememberPassword=true;begin(id,stored,true,viewOnly);return;}
        boolean remember=history.remembersPassword(serverKey(),id);
        passwordSheet(id,remember?L10n.tr("已保存的密码未能保留，请重新输入一次"):"",remember,viewOnly);
    }
    private void consent(Runnable accepted){
        if(privacyDialog!=null&&privacyDialog.isShowing())return;
        Dialog dialog=new PrivacyConsentDialog(this,ui,()->{
            preferences.edit().putBoolean("networkConsent",true).apply();renderSignaling();ensureSignaling();accepted.run();
        });
        privacyDialog=dialog;dialog.setOnDismissListener(d->{if(privacyDialog==dialog)privacyDialog=null;});dialog.show();
    }
    private void passwordSheet(String id,String error,boolean rememberDefault,boolean viewOnly){
        MobileUi sheetUi = ui.elevated();
        LinearLayout sheet=sheetUi.column();sheet.setPadding(dp(22),dp(6),dp(22),dp(22));
        LinearLayout header=sheetUi.row(),titles=sheetUi.column();
        titles.addView(sheetUi.text(L10n.tr("连接远程桌面"),18,true));ui.gap(titles,4);
        TextView subtitle=sheetUi.text(id.contains(":") ? id : L10n.format("对端 ID  {0}",id),13,false);subtitle.setTextColor(sheetUi.secondary);titles.addView(subtitle);
        header.addView(titles,new LinearLayout.LayoutParams(0,-2,1));
        final Dialog[] holder = {null};
        header.addView(sheetUi.ghostIconButton("close",L10n.tr("关闭"),sheetUi.secondary,18,()->{if(holder[0]!=null)holder[0].dismiss();}),ui.size(36,36));
        sheet.addView(header);ui.gap(sheet,14);
        if(!error.isEmpty()&&!id.contains(":"))sheet.addView(sheetUi.tonalButton(L10n.tr("复制最近故障信息"),sheetUi.blue,()->copyDiagnostics(true)),ui.size(-1,42));
        LinearLayout passwordRow=sheetUi.row();
        SuperellipseDrawable pwdBg = sheetUi.background(sheetUi.block, 14);
        pwdBg.setStroke(Math.max(1, dp(0.75f)), ui.dark ? 0x24FFFFFF : 0x16000000);
        passwordRow.setBackground(pwdBg);
        EditText password=field(sheetUi, L10n.tr(id.contains(":") ? "IP 直连密码" : "访问密码"),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        password.setBackgroundColor(Color.TRANSPARENT);
        passwordRow.addView(password,new LinearLayout.LayoutParams(0,dp(46),1));
        final FrameLayout[] eyeHolder = {null};
        eyeHolder[0] = sheetUi.ghostIconButton("eye",L10n.tr("显示密码"),sheetUi.secondary,20,()->{
            boolean hidden=password.getTransformationMethod()!=null;
            password.setTransformationMethod(hidden?null:PasswordTransformationMethod.getInstance());
            password.setSelection(password.length());
            ((MobileUi.Icon) eyeHolder[0].getChildAt(0)).setName(hidden ? "eye_off" : "eye");
        });
        LinearLayout.LayoutParams eyeLp = ui.size(40, 40);
        eyeLp.rightMargin = dp(4);
        passwordRow.addView(eyeHolder[0], eyeLp);
        sheet.addView(passwordRow);ui.gap(sheet,14);
        LinearLayout save=sheetUi.row(),saveText=sheetUi.column();
        saveText.addView(sheetUi.text(L10n.tr("保存密码"),14,true));ui.gap(saveText,2);
        TextView security=sheetUi.text(L10n.tr("密码将加密保存在本机 Android Keystore 中"),12,false);security.setTextColor(sheetUi.secondary);saveText.addView(security);
        save.addView(saveText,new LinearLayout.LayoutParams(0,-2,1));
        FlSwitch remember=new FlSwitch(sheetUi);remember.setContentDescription(L10n.tr("保存密码"));remember.setChecked(rememberDefault);save.addView(remember);
        sheet.addView(save);ui.gap(sheet,16);
        Runnable submitConnect = () -> {
            if (holder[0]==null || !holder[0].isShowing() || session != null) return;
            String secret=password.getText().toString();
            if(secret.isEmpty()||secret.length()>128||secret.contains("@")||(id.contains(":")&&!secret.matches("[a-zA-Z0-9]{6}"))){password.setError(L10n.tr("请输入有效访问密码"));return;}
            rememberPassword=remember.isChecked();password.setText("");holder[0].dismiss();begin(id,secret,false,viewOnly);
        };
        password.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_GO);
        password.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_GO
                    || actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                submitConnect.run();
                return true;
            }
            return false;
        });
        TextView connect=sheetUi.primary(L10n.tr("连接"), submitConnect);connect.setContentDescription(L10n.tr("确认连接"));sheet.addView(connect,ui.size(-1,44));
        Dialog dialog = FlSnapSheet.show(ui, sheet, true, true, true, null, password);
        holder[0] = dialog;
        passwordDialog = dialog;
        password.requestFocus();
        if (!error.isEmpty()) password.setError(error);
        dialog.setOnDismissListener(d -> { password.setText(""); if (passwordDialog == dialog) passwordDialog = null; });
    }
    private void sizePasswordDialog(){
        // Handled dynamically by FlSnapSheet layout.
    }
    private String expectedHostKey = "";
    private void begin(String id,String secret,boolean saved,boolean viewOnly){
        if (session != null) return;
        videoWidth=videoHeight=0;enteredPictureInPicture=false;
        pictureInPicture.disconnect();updatePictureInPicture();
        remoteServiceAvailable=false;
        resetRemoteVersionCheck();
        sessionDefaults = defaultsForDevice(id);
        resetVideoSettings();
        previewCapture=previews.begin(serverKey(),id);previewCopying=false;previewAttempts=0;
        connectedRemote=id;pendingPassword=rememberPassword?secret:"";ready=false;muted=false;selectedDisplay=0;hostPlatform="";remoteClipboard="";displays=new JSONArray();preferences.edit().putString("lastRemote",id).apply();
        if (!id.contains(":")) {
            ensureSignaling();
            if(signaling==null){pendingPassword="";toast(L10n.tr("请先完成联网授权"));return;}
        }
        session=new NativeSession(this,host,port,id,secret,this);
        session.setViewOnly(viewOnly);
        /* [upstream default] session.windowsUnlockEnabled = rememberPassword; */
        // [custom] Disable legacy Windows Credential Provider auto-unlock; use UU-Remote-style PIN/password fill instead.
        session.windowsUnlockEnabled = false;
        session.setUnlockForeground(foreground && resumed);
        session.expectedKey=expectedHostKey;session.savedCredential=saved;
        showProgress();
        session.start();
        if(signalState==1)session.connectAs(localIdentity);
    }
    private void showProgress(){
        LinearLayout body = column();
        body.setGravity(Gravity.CENTER);
        FlSpinnerView spinner = new FlSpinnerView(this, ui.blue);
        body.addView(spinner, ui.size(38, 38));
        ui.gap(body, 16);
        TextView title = text(L10n.tr("正在连接"), 20, true);
        title.setGravity(Gravity.CENTER);
        body.addView(title);
        ui.gap(body, 8);
        status = text(L10n.tr(connectedRemote.contains(":") ? "正在建立安全连接…" : "正在连接信令服务器…"), 14, false);
        status.setGravity(Gravity.CENTER);
        status.setTextColor(ui.secondary);
        status.setMinHeight(dp(34));
        body.addView(status);
        progressDialog = new FlDialog(ui)
                .view(body)
                .cancelable(false)
                .onCancel(() -> end(""))
                .action(L10n.tr("取消连接"), FlDialog.ButtonTone.DESTRUCTIVE, () -> end(""))
                .show();
    }
    private void applySessionOrientation() {
        // [upstream default] remoteOrientation.apply(this, !isTablet() && !isInMultiWindowMode());
        // [custom] Allow manual session screen rotation on tablets as well (outside multi-window mode).
        remoteOrientation.apply(this, !isInMultiWindowMode());
    }

    private void sessionScreen(){
        installRoot("session",true);
        applySessionOrientation();
        video=new RemoteVideoView(this,session);
        cursorChanged(session.cursorShape, session.cursorBitmap, true);
        video.setSessionGestureExclusion(!isInMultiWindowMode() && !isInPictureInPictureMode());
        // [upstream default] video.setRelative(sessionDefaults.getBoolean("relativeMouse",true));
        // [custom] Enforce relative mouse-pointer mode ("鼠标指针") for both finger and stylus.
        video.setRelative(true);
        // [custom] Reapply the active global/device gain whenever the session view is created.
        video.setPointerSensitivity(PointerSensitivity.read(sessionDefaults));
        // [upstream default] video.setFixedMousePointer(sessionDefaults.getBoolean(VirtualMousePreference.FIXED_POINTER_KEY, false));
        video.setFixedMousePointer(false);
        video.setInvertWheel(sessionDefaults.getBoolean(VirtualMousePreference.INVERT_WHEEL_KEY, false));
        video.setFixedPicture(sessionDefaults.getBoolean(FIXED_PICTURE, false));
        VirtualMousePreference virtualMousePreference = new VirtualMousePreference(sessionDefaults);
        // Video, cursor and touch input must share the area inside system bars
        // and display cutouts; fitting to the outer canvas hides image edges.
        safeArea.addView(video,0,new FrameLayout.LayoutParams(-1,-1));
        controls=new SessionControls(this,ui,video::setKeyboardInset,new SessionControls.Actions(){
            public void disconnect(){confirmDisconnect();}public void display(){selectDisplay();}public void clipboard(){MainActivity.this.clipboard();}
            public void sendFile(){chooseFile();}public void saveFile(java.io.File file){saveReceivedFile(file);}public void secureAttention(){MainActivity.this.secureAttention();}
            public boolean layoutTextEnabled(){return useLayoutText() && !physicalKeyboard.hasShortcutModifier();}
            public void releasePhysicalKeys(){ releaseKeys(); }
            public void toggleMicrophone(){MainActivity.this.toggleMicrophone();}
            public void togglePrivacy(){if(ready&&session!=null)session.togglePrivacy();}
            // [custom] UU-Remote-style lock-screen PIN/password fill actions.
            public void fillUnlock(){MainActivity.this.fillUnlock();}
            public void editFillUnlock(){MainActivity.this.openFillUnlockDialog();}
            public boolean hasSavedFillUnlock(){return !connectedRemote.isEmpty() && !history.savedFillPassword(serverKey(), connectedRemote).isEmpty();}
            public void key(int code){sendKeyChord(code);}
            public boolean textEdit(int count,String value){return sendTextEdit(count,value);}
            public void chord(int code,int[] modifiers){sendKeyChord(code,modifiers);}public void shortcut(int code){MainActivity.this.shortcut(code);}public void text(String value){sendText(value);}
            public void mute(){muted=!muted;if(session!=null)session.control(2,muted?0:1);controls.setMuted(muted);}
            /* [upstream default]
            public void mouse(){boolean relative=!sessionDefaults.getBoolean("relativeMouse",true);sessionDefaults.edit().putBoolean("relativeMouse",relative).apply();video.setRelative(relative);controls.setRelative(relative);}
            */
            // [custom] Mode switching disabled; always stay in relative mouse-pointer mode.
            public void mouse(){}
            public void virtualMouse(){controls.setVirtualMouseVisible(virtualMousePreference.toggle());}
            /* [upstream default]
            public boolean autoRotate() { return RemoteOrientation.enabled(sessionDefaults, preferences); }
            public void setAutoRotate(boolean enabled) {
                RemoteOrientation.setEnabled(MainActivity.this, sessionDefaults, enabled);
                applySessionOrientation();
            }
            */
            public void rotateScreen() {
                remoteOrientation.rotateManually(MainActivity.this);
            }
            public void displayResolution(RemoteDisplayResolutions.Mode mode){updateDisplayResolution(mode);}
            public void videoSettings(int field, int value) {
                RemoteVideoSettings.Values old = MainActivity.this.videoSettings.selection;
                RemoteVideoSettings.Values requested = new RemoteVideoSettings.Values(
                        field == 0 ? value : old.quality, field == 1 ? value : old.frameRate,
                        field == 2 ? value : old.preference);
                int saveFields = field == 0 ? RemoteVideoSettings.SAVE_QUALITY
                        : field == 1 ? RemoteVideoSettings.SAVE_FRAME_RATE : RemoteVideoSettings.SAVE_PREFERENCE;
                updateVideoSettings(requested, saveFields);
            }
            public void retryVideoSettings() {
                if (videoSettings.failed) updateVideoSettings(videoSettings.lastRequested, videoSettings.lastSaveFields);
            }
        });controls.setHostPlatform(hostPlatform);
        // [upstream default] controls.setRelative(sessionDefaults.getBoolean("relativeMouse",true));
        controls.setRelative(true);
        controls.setMuted(muted);controls.videoSettings(videoSettings);controls.displayResolutions(displayResolutions,selectedDisplay);root.addView(controls,new LinearLayout.LayoutParams(-1,-1));getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        controls.setVirtualMouseVisible(virtualMousePreference.visible());
        controls.attachGamePad(session,video,sessionDefaults);
        video.videoBottomChanged = controls::videoBottomChanged;
        controls.attachMouseBar(safeArea,safeArea.indexOfChild(root),new VirtualMouseBar(ui,video.mouseInput));
        privacyChanged();
        video.remoteFocusChanged = () -> {
            physicalKeyboard.resetTextContext();
            if (controls != null) controls.resetKeyboardContext();
        };
        controls.requestApplyInsets();
        video.addOnLayoutChangeListener((view,left,top,right,bottom,oldLeft,oldTop,oldRight,oldBottom)->{
            if(!pictureInPictureUi&&!isInPictureInPictureMode())updatePictureInPicture();
        });
        pictureInPicture.connected();updatePictureInPicture();
        syncKeyboardCapture();
    }
    private void confirmDisconnect() {
        if (!ready || session == null || disconnectDialog != null) return;
        session.disconnectLockFailed = false;
        MobileUi dialogUi = ui.elevated();
        LinearLayout body = ui.column();
        disconnectMessage = ui.text("", 15, false);
        disconnectMessage.setTextColor(ui.secondary);
        disconnectMessage.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        body.addView(disconnectMessage);
        ui.gap(body, 16);
        disconnectAction = ui.action(L10n.tr("断开连接"), Color.WHITE, () -> end(""));
        disconnectAction.setBackground(FlPressEffect.inkDrawable(ui.destructive, ui.dp(24), true, ui.dark));
        FlPressEffect.attachTint(disconnectAction, ui.dark);
        lockAction = ui.primary(L10n.tr("锁屏并断开"), () -> session.requestDisconnectLock());
        cancelDisconnect = dialogUi.tonalButton(L10n.tr("取消"), ui.ink, () -> { if (disconnectDialog != null) disconnectDialog.dismiss(); });
        body.addView(disconnectAction, ui.size(-1, 48));
        LinearLayout.LayoutParams lockLp = ui.size(-1, 48);
        lockLp.topMargin = dp(8);
        body.addView(lockAction, lockLp);
        LinearLayout.LayoutParams cancelLp = ui.size(-1, 48);
        cancelLp.topMargin = dp(8);
        body.addView(cancelDisconnect, cancelLp);
        disconnectDialog = new FlDialog(ui)
                .title(L10n.tr("断开远程连接？"))
                .view(body)
                .show();
        disconnectDialog.setOnDismissListener(d -> {
            disconnectDialog = null;
            disconnectMessage = lockAction = disconnectAction = cancelDisconnect = null;
        });
        disconnectLockChanged();
    }
    @Override public void disconnectLockChanged() {
        if (disconnectDialog == null || session == null) return;
        boolean pending = session.lockPending();
        boolean manual = Boolean.FALSE.equals(session.lockOnDisconnect) && !session.isViewOnly();
        disconnectMessage.setText(pending ? L10n.tr("正在请求锁屏…")
                : session.disconnectLockFailed ? L10n.tr("未能确认锁屏，连接已保留。")
                : Boolean.TRUE.equals(session.lockOnDisconnect) ? L10n.tr("所有控制端断开后锁屏")
                : manual && session.otherControllersConnected ? L10n.tr("其他控制端正在使用此设备")
                : L10n.tr("断开后将返回首页"));
        lockAction.setVisibility(manual ? View.VISIBLE : View.GONE);
        lockAction.setEnabled(!pending && !session.otherControllersConnected);
        lockAction.setAlpha(lockAction.isEnabled() ? 1f : .45f);
        disconnectAction.setEnabled(!pending);
        cancelDisconnect.setEnabled(!pending);
        disconnectAction.setAlpha(pending ? .45f : 1f);
        cancelDisconnect.setAlpha(pending ? .45f : 1f);
        disconnectDialog.setCancelable(!pending);
    }
    private void end(String reason){
        if (disconnectDialog != null) disconnectDialog.dismiss();
        releaseKeys();
        dismissWindowsUnlock();
        dismissPrivacyUnlockDialog();
        if (clipboardDialog != null) clipboardDialog.dismiss();
        if(backgroundSession!=null){BackgroundSession retained=backgroundSession;backgroundSession=null;retained.detach(this);retained.finish(reason);}
        boolean closeWindow=isInPictureInPictureMode();
        pictureInPicture.disconnect();updatePictureInPicture();
        if(controls!=null)controls.cancelMouseInput();if(video!=null)video.releaseMouse();
        mainHandler.removeCallbacks(documentTimeout);documentSession=null;documentToSave=null;remoteServiceAvailable=false;
        resetRemoteVersionCheck();
        sessionDefaults = preferences;
        resetVideoSettings();
        previewCapture=null;previewCopying=false;
        if(progressDialog!=null){progressDialog.dismiss();progressDialog=null;}
        if(session!=null){session.close();session=null;}
        if(!foreground)stopSignaling();
        pendingPassword="";remoteClipboard="";hostPlatform="";displays=new JSONArray();ready=false;video=null;controls=null;getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if(closeWindow){finish();return;}
        if(themeChanged()&&!isFinishing()){
            pendingConnectionMessage=reason;
            recreateForTheme();
            return;
        }
        home(reason);
        appUpdates.checkNow();
    }
    private SharedPreferences defaultsForDevice(String id) {
        SharedPreferences profile = history.deviceProfile(serverKey(), id);
        return profile.getBoolean("enabled", false) ? profile : preferences;
    }

    private void showProfileSelector(LinearLayout content, JSONObject device) {
        JSONArray recent = history.list(serverKey());
        if (recent.length() == 0) return;
        LinearLayout section = section(content, L10n.tr("会话设置"));
        String global = L10n.tr("全局默认设置");
        String label = device == null ? global : RecentConnections.displayName(device);
        link(section, label, "", () -> {
            List<String> labels = new ArrayList<>();
            List<JSONObject> devices = new ArrayList<>();
            labels.add(global);
            devices.add(null);
            for (int index = 0; index < recent.length(); index++) {
                JSONObject item = recent.optJSONObject(index);
                if (item == null || item.optString("id").isEmpty()) continue;
                String id = item.optString("id"), name = RecentConnections.displayName(item);
                labels.add(name.equals(id) ? id : name + " · " + id);
                devices.add(item);
            }
            MobileUi sheetUi = ui.elevated();
            LinearLayout body = sheetUi.column();
            body.setPadding(dp(18), dp(6), dp(18), dp(18));
            TextView heading = sheetUi.text(L10n.tr("会话设置"), 16, true);
            heading.setPadding(dp(8), dp(4), dp(8), dp(10));
            body.addView(heading);
            LinearLayout list = sheetUi.column();
            sheetUi.card(list, 20);
            final Dialog[] holder = {null};
            for (int i = 0; i < labels.size(); i++) {
                final int idx = i;
                boolean active = (device == null && idx == 0)
                        || (device != null && devices.get(idx) != null
                        && device.optString("id").equals(devices.get(idx).optString("id")));
                if (i > 0) sheetUi.divider(list);
                LinearLayout row = sheetUi.row();
                row.setPadding(dp(16), dp(12), dp(16), dp(12));
                row.setMinimumHeight(dp(48));
                FlPressEffect.attachInk(row, Color.TRANSPARENT, 0, false, ui.dark);
                TextView title = sheetUi.text(labels.get(idx), 14, active);
                title.setTextColor(active ? sheetUi.blue : sheetUi.ink);
                title.setSingleLine();
                title.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
                if (active) row.addView(sheetUi.icon("check", sheetUi.blue), ui.size(16, 16));
                row.setClickable(true);
                row.setFocusable(true);
                row.setOnClickListener(v -> {
                    if (holder[0] != null) holder[0].dismiss();
                    if (idx == 0) settings(); else deviceSettings(devices.get(idx));
                });
                list.addView(row);
            }
            body.addView(list);
            holder[0] = FlSnapSheet.show(ui, body, true, true, false, null);
        });
    }

    private void deviceSettings(JSONObject device) {
        LinearLayout content = formPage("device-settings", L10n.tr("会话设置"), this::settings);
        showProfileSelector(content, device);
        settingsDeviceId = device.optString("id");
        SharedPreferences profile = history.deviceProfile(serverKey(), settingsDeviceId);
        LinearLayout customCard = section(content, "");
        LinearLayout customRow = row();
        customRow.setPadding(dp(16), dp(12), dp(14), dp(12));
        customRow.setMinimumHeight(dp(56));
        FlPressEffect.attachInk(customRow, Color.TRANSPARENT, 0, false, ui.dark);
        customRow.addView(text(L10n.tr("使用设备专属设置"), 16, false), new LinearLayout.LayoutParams(0, -2, 1));
        FlSwitch custom = new FlSwitch(ui);
        custom.setContentDescription(L10n.tr("使用设备专属设置"));
        custom.setChecked(profile.getBoolean("enabled", false));
        customRow.addView(custom);
        customRow.setClickable(true);
        customRow.setOnClickListener(v -> custom.performClick());
        customCard.addView(customRow);
        if (custom.isChecked()) sessionSettings(content, profile);
        custom.setOnCheckedChangeListener((button, enabled) -> {
            SharedPreferences.Editor edit = profile.edit().clear();
            if (enabled) {
                edit.putBoolean("enabled", true);
                RemoteOrientation.copyDefaults(preferences, edit);
                // [custom] New device profiles start with the current global pointer gain.
                edit.putInt(PointerSensitivity.KEY, PointerSensitivity.read(preferences));
                for (String key : new String[]{"relativeMouse", VirtualMousePreference.KEY, VirtualMousePreference.FIXED_POINTER_KEY,
                        VirtualMousePreference.INVERT_WHEEL_KEY, "gameMode", "nativeTouch", FIXED_PICTURE}) {
                    if (preferences.contains(key)) edit.putBoolean(key, preferences.getBoolean(key, false));
                }
                for (String key : new String[]{"videoPreference", RemoteVideoSettings.DEFAULT_QUALITY,
                        RemoteVideoSettings.DEFAULT_FRAME_RATE}) {
                    if (preferences.contains(key)) edit.putInt(key, preferences.getInt(key, 0));
                }
            }
            edit.apply();
            deviceSettings(device);
        });
    }

    private void addModeSwitch(LinearLayout section, String label, SharedPreferences defaults, String key, boolean defaultValue) {
        LinearLayout item = row();
        item.setPadding(dp(4), dp(9), dp(4), dp(9));
        item.setMinimumHeight(dp(46));
        FlPressEffect.attachInk(item, Color.TRANSPARENT, dp(12), false, ui.dark);
        item.addView(text(label, 14, false), new LinearLayout.LayoutParams(0, -2, 1));
        FlSwitch toggle = new FlSwitch(ui);
        toggle.setContentDescription(label);
        toggle.setChecked(defaults.getBoolean(key, defaultValue));
        toggle.setOnCheckedChangeListener((button, checked) -> defaults.edit().putBoolean(key, checked).apply());
        item.addView(toggle);
        item.setClickable(true);
        item.setOnClickListener(v -> toggle.performClick());
        section.addView(item, ui.size(-1, -2));
    }

    private void sessionSettings(LinearLayout content, SharedPreferences defaults) {
        VirtualMousePreference virtualMousePreference = new VirtualMousePreference(defaults);
        LinearLayout mouse=section(content,L10n.tr("鼠标控制"),MobileUi.SETTINGS_CARD_RADIUS);mouse.setPadding(dp(12),dp(12),dp(12),dp(10));
        // [upstream default] boolean relative=defaults.getBoolean("relativeMouse",true);
        // [upstream default] mouse.addView(text(L10n.tr("控制模式"),13,true));
        // [upstream default] ui.gap(mouse,6);
        // [upstream default] mouse.addView(segments(new String[]{L10n.tr("相对位置"),L10n.tr("绝对位置")},relative?0:1,true,index->defaults.edit().putBoolean("relativeMouse",index==0).apply()));
        // [custom] Fixed relative touchpad mode labeled "鼠标指针" (no toggle button); finger and stylus share the same cursor sliding behavior.
        LinearLayout modeRow = row();
        modeRow.addView(text(L10n.tr("控制模式"), 13, true), new LinearLayout.LayoutParams(0, -2, 1));
        modeRow.addView(ui.chip(L10n.tr("鼠标指针"), ui.primaryFill, FileUi.tint(ui.primaryFill), ui.primaryFill));
        mouse.addView(modeRow, ui.size(-1, -2));
        // [upstream default] TextView gestureHint = text(L10n.tr("单指轻点左击，滑动移动光标，长按后拖动。双指轻点右击，滑动滚动，捏合缩放。放大后三指平移画面。"), 12, false);
        TextView gestureHint = text(L10n.tr("单指或手写笔轻点左击，滑动移动光标，长按后拖动。双指轻点右击，滑动滚动，捏合缩放。放大后三指平移画面。"), 12, false);
        gestureHint.setTextColor(ui.secondary);
        gestureHint.setLineSpacing(dp(3), 1f);
        gestureHint.setPadding(dp(2), dp(8), dp(2), 0);
        mouse.addView(gestureHint);
        // [custom] Use the same picker and stored percentage as the live session menu.
        ui.gap(mouse,12);
        mouse.addView(new PointerSensitivityControl(ui, defaults, percent -> {}), ui.size(-1, -2));
        ui.gap(mouse,12);
        mouse.addView(text(L10n.tr("虚拟鼠标"),13,true));
        ui.gap(mouse,6);
        mouse.addView(segments(new String[]{L10n.tr("显示"),L10n.tr("隐藏")},virtualMousePreference.visible()?0:1,true,
                index->virtualMousePreference.setVisible(index==0)));
        ui.gap(mouse,6);
        // [upstream default] addModeSwitch(mouse, L10n.tr("固定虚拟鼠标指针"), defaults, VirtualMousePreference.FIXED_POINTER_KEY, false);
        addModeSwitch(mouse, L10n.tr("翻转滚轮方向"), defaults, VirtualMousePreference.INVERT_WHEEL_KEY, false);
        // [upstream default] addModeSwitch(mouse, L10n.tr("游戏模式"), defaults, "gameMode", false);
        // [upstream default] addModeSwitch(mouse, L10n.tr("原生触控"), defaults, "nativeTouch", false);
        LinearLayout panning = section(content, L10n.tr("光标贴边时画面行为"), MobileUi.SETTINGS_CARD_RADIUS,
                L10n.tr("放大后可用三指拖动画面。"));
        panning.setPadding(dp(12), dp(10), dp(12), dp(10));
        SegmentedControl edgeMode = segments(new String[]{L10n.tr("自动平移"), L10n.tr("保持原位")},
                defaults.getBoolean(FIXED_PICTURE, false) ? 1 : 0, true,
                index -> defaults.edit().putBoolean(FIXED_PICTURE, index == 1).apply());
        edgeMode.enableSliding();
        panning.addView(edgeMode);
        LinearLayout picture=section(content,L10n.tr("画面偏好"),MobileUi.SETTINGS_CARD_RADIUS);picture.setPadding(dp(12),dp(12),dp(12),dp(12));int preference=Math.max(0,Math.min(2,defaults.getInt("videoPreference",1)));
        picture.addView(text(L10n.tr("偏好模式"),13,true));
        ui.gap(picture, 6);
        picture.addView(segments(RemoteVideoSettings.preferences(),preference,true,index->defaults.edit().putInt("videoPreference",index).apply()));
        ui.gap(picture, 12);
        picture.addView(text(L10n.tr("画面质量"), 13, true));
        ui.gap(picture, 6);
        RemoteVideoSettings videoDefaults = loadVideoDefaults(defaults);
        String[] qualities = {L10n.tr("低"), L10n.tr("中"), L10n.tr("高")};
        int recommended = videoDefaults.recommendedQuality;
        qualities[recommended] = L10n.format("{0}（推荐）", qualities[recommended]);
        SegmentedControl qualityPicker = segments(qualities, videoDefaults.selection.quality, true,
                index -> defaults.edit().putInt(RemoteVideoSettings.DEFAULT_QUALITY, index).apply());
        TextView recommendedChoice = (TextView) qualityPicker.getChildAt(recommended);
        recommendedChoice.setSingleLine(false);
        recommendedChoice.setMaxLines(2);
        picture.addView(qualityPicker);
        ui.gap(picture, 12);
        picture.addView(text(L10n.tr("画面采集帧率"), 13, true));
        ui.gap(picture, 6);
        List<Integer> rates = Arrays.asList(30, 60, 120, 144);
        picture.addView(segments(new String[]{"30 fps", "60 fps", "120 fps", "144 fps"},
                rates.indexOf(videoDefaults.selection.frameRate), true,
                index -> defaults.edit().putInt(RemoteVideoSettings.DEFAULT_FRAME_RATE, rates.get(index)).apply()));
        /* [custom] Auto-rotate toggle removed from Settings; orientation follows system auto-rotate setting with manual rotate button in session controls.
        ui.gap(content, 14);
        LinearLayout direction = section(content, L10n.tr("屏幕方向"), MobileUi.SETTINGS_CARD_RADIUS);
        LinearLayout dirRow = row();
        dirRow.setPadding(dp(16), dp(10), dp(14), dp(10));
        dirRow.setMinimumHeight(dp(50));
        TextView dirLabel = text(L10n.tr("自动旋转屏幕"), 15, false);
        dirLabel.setTooltipText(L10n.tr("手机全屏会话中，开启后遵循系统旋转设置，关闭后锁定当前屏幕方向。"));
        dirRow.addView(dirLabel, new LinearLayout.LayoutParams(0, -2, 1));
        FlSwitch autoRotate = new FlSwitch(ui);
        autoRotate.setContentDescription(L10n.tr("自动旋转屏幕"));
        autoRotate.setChecked(RemoteOrientation.enabled(defaults, preferences));
        autoRotate.setOnCheckedChangeListener((button, checked) ->
                RemoteOrientation.setEnabled(this, defaults, checked));
        dirRow.addView(autoRotate);
        direction.addView(dirRow);
        */
        ui.gap(content, 14);
    }

    private void settings(){ settings(false); }
    private void settings(boolean serverExpanded){
        LinearLayout content=formRootPage("settings",L10n.tr("设置"),1080);
        LinearLayout leftCol = column();
        leftCol.setClipChildren(false);
        leftCol.setClipToPadding(false);
        LinearLayout rightCol = column();
        rightCol.setClipChildren(false);
        rightCol.setClipToPadding(false);
        LinearLayout columns = new LinearLayout(this) {
            @Override
            protected void onMeasure(int widthSpec, int heightSpec) {
                int avail = MeasureSpec.getSize(widthSpec);
                boolean wide = avail >= dp(800);
                setOrientation(wide ? HORIZONTAL : VERTICAL);
                if (getChildCount() == 2) {
                    LayoutParams lp0 = (LayoutParams) getChildAt(0).getLayoutParams();
                    LayoutParams lp1 = (LayoutParams) getChildAt(1).getLayoutParams();
                    if (wide) {
                        lp0.width = 0;
                        lp0.weight = 1;
                        lp0.gravity = Gravity.TOP;
                        lp1.width = 0;
                        lp1.weight = 1;
                        lp1.gravity = Gravity.TOP;
                        lp1.setMarginStart(dp(20));
                    } else {
                        int colWidth = avail >= dp(600) ? Math.min(avail, dp(680)) : -1;
                        int g = avail >= dp(600) ? Gravity.CENTER_HORIZONTAL : Gravity.TOP;
                        lp0.width = colWidth;
                        lp0.weight = 0;
                        lp0.gravity = g;
                        lp1.width = colWidth;
                        lp1.weight = 0;
                        lp1.gravity = g;
                        lp1.setMarginStart(0);
                    }
                    lp1.resolveLayoutDirection(getLayoutDirection());
                }
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        columns.setClipChildren(false);
        columns.setClipToPadding(false);
        columns.addView(leftCol, new LinearLayout.LayoutParams(-1, -2));
        columns.addView(rightCol, new LinearLayout.LayoutParams(-1, -2));
        content.addView(columns, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout appearance=section(leftCol,L10n.tr("外观"),MobileUi.SETTINGS_CARD_RADIUS);
        LinearLayout themeWrap = column();
        themeWrap.setPadding(dp(12), dp(10), dp(12), dp(10));
        themeWrap.addView(segments(ThemeMode.labels(),themeMode.ordinal(),true,index->{
            themeMode=ThemeMode.CHOICES[index];
            ThemeMode.save(preferences,themeMode);
            ThemeMode.applyToSystem(this,themeMode);
            if(themeChanged())recreateForTheme();
        }));
        appearance.addView(themeWrap);
        ui.divider(appearance);
        // [custom] Switchable Liquid Glass material (default ON).
        preferenceSwitch(appearance, L10n.tr("液态玻璃效果"), MobileUi.LIQUID_GLASS_PREF, true, checked -> recreateForTheme());
        ui.gap(leftCol,10);
        showProfileSelector(leftCol, null);
        sessionSettings(leftCol, preferences);

        LinearLayout background = section(rightCol, "", MobileUi.SETTINGS_CARD_RADIUS);
        preferenceSwitch(background, L10n.tr("切换应用时进入画中画"), AUTO_PICTURE_IN_PICTURE, true,
                checked -> updatePictureInPicture());
        ui.gap(rightCol, 14);
        LinearLayout hardwareKeys = section(rightCol, L10n.tr("实体按键替代"), MobileUi.SETTINGS_CARD_RADIUS);
        preferenceSwitch(hardwareKeys, L10n.tr("右 Ctrl → 远端 Win"), RIGHT_CTRL_AS_WIN, false, physicalKeyboard::setRightCtrlAsWin);
        ui.divider(hardwareKeys);
        preferenceSwitch(hardwareKeys, L10n.tr("Alt+Caps Lock → 远端 Alt+Tab"), ALT_CAPS_AS_ALT_TAB, false, physicalKeyboard::setAltCapsAsAltTab);
        footer(rightCol, L10n.tr("仅在前台远控时替代应用收到的实体按键，不拦截系统保留键。本机 Caps Lock 状态仍可能改变。"));
        ui.gap(rightCol, 10);
        // [custom] Switchable IP-direct-only mode (default ON) & configurable default direct port.
        LinearLayout connectionPolicy = section(rightCol, L10n.tr("连接模式"), MobileUi.SETTINGS_CARD_RADIUS);
        preferenceSwitch(connectionPolicy, L10n.tr("仅 IP 直连"), IP_DIRECT_ONLY, true, checked -> {
            if (checked) stopSignaling();
            else ensureSignaling();
            settings(false);
        });
        ui.divider(connectionPolicy);
        link(connectionPolicy, L10n.tr("默认直连端口"), String.valueOf(directPort()), this::editDirectPort);
        ui.gap(rightCol, 10);
        if (!isIpDirectOnly()) {
            LinearLayout relay = section(rightCol, "", MobileUi.SETTINGS_CARD_RADIUS);
            preferenceSwitch(relay, L10n.tr("强制中继连接"), NativeSession.FORCE_RELAY_PREFERENCE, false, checked -> {});
            ui.gap(rightCol, 10);
            serverSettings(rightCol, serverExpanded);
            identitySummary=text("",12,false);identitySummary.setTextColor(ui.secondary);identitySummary.setGravity(Gravity.CENTER);identitySummary.setPadding(dp(16),dp(10),dp(16),0);identitySummary.setTextIsSelectable(true);rightCol.addView(identitySummary);renderSignaling();
            TextView accessHint = text(L10n.tr("本设备仅作为控制端使用，无访问密码"), 12, false);
            accessHint.setTextColor(ui.secondary);
            accessHint.setGravity(Gravity.CENTER);
            accessHint.setPadding(dp(16), dp(4), dp(16), dp(12));
            rightCol.addView(accessHint);
        } else {
            identitySummary = null;
        }
        LinearLayout trust=section(rightCol,L10n.tr("本机配对信息"),MobileUi.SETTINGS_CARD_RADIUS);
        link(trust,L10n.tr("查看指纹"),"",this::showPairingInfo);ui.gap(rightCol,14);
        LinearLayout privacy=section(rightCol,L10n.tr("隐私"),MobileUi.SETTINGS_CARD_RADIUS);
        if (!isIpDirectOnly()) {
            link(privacy,L10n.tr("隐私与授权"),preferences.getBoolean("networkConsent",false)?L10n.tr("已授权"):L10n.tr("未授权"),this::privacyPage);ui.divider(privacy);
        }
        LinearLayout preview=row();preview.setPadding(dp(16),dp(10),dp(14),dp(10));preview.setMinimumHeight(dp(50));
        FlPressEffect.attachInk(preview, Color.TRANSPARENT, 0, false, ui.dark);
        preview.addView(text(L10n.tr("保存远程画面预览"),15,false),new LinearLayout.LayoutParams(0,-2,1));
        previewSwitch=new FlSwitch(ui);previewSwitch.setContentDescription(L10n.tr("保存远程画面预览"));preview.addView(previewSwitch);
        preview.setClickable(true);preview.setOnClickListener(v -> previewSwitch.performClick());
        privacy.addView(preview);
        previewSwitch.setOnCheckedChangeListener((button,checked)->{if(updatingPreviewSwitch)return;if(checked){renderPreviews();confirmPreviewSaving();}else previews.setEnabled(false);});
        ui.divider(privacy);
        clearPreviewsButton=ui.action(L10n.tr("清除预览图"),ui.destructive,this::confirmClearPreviews);
        clearPreviewsButton.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        clearPreviewsButton.setTypeface(Typeface.DEFAULT);
        clearPreviewsButton.setPadding(dp(16),0,dp(16),0);
        FlPressEffect.attachInk(clearPreviewsButton, Color.TRANSPARENT, 0, false, ui.dark);
        privacy.addView(clearPreviewsButton,ui.size(-1,50));
        previewCleanupError=text("",12,false);previewCleanupError.setTextColor(ui.red);previewCleanupError.setPadding(dp(16),dp(8),dp(16),dp(12));privacy.addView(previewCleanupError);renderPreviews();
        // [custom] About is a sub-page of Settings (FlNavigationDock keeps 2 tabs: Home + Settings).
        ui.gap(rightCol, 16);
        LinearLayout about = section(rightCol, "", MobileUi.SETTINGS_CARD_RADIUS);
        LinearLayout aboutLink = link(about, L10n.tr("关于"), applicationVersion(), this::about);
        aboutUpdateRow = aboutLink;
        aboutUpdateLabel = null;
        aboutUpdateDot = updateDot();
        LinearLayout.LayoutParams dotPosition = new LinearLayout.LayoutParams(dp(8), dp(8));
        dotPosition.setMarginEnd(dp(8));
        aboutLink.addView(aboutUpdateDot, 2, dotPosition);
        renderAppUpdates();
    }
    private EditText serverField(LinearLayout parent, int id, String title, String hint, int inputType) {
        TextView label = text(title, 14, false);
        parent.addView(label);
        ui.gap(parent, 6);
        EditText input = field(hint, inputType);
        input.setId(id);
        label.setLabelFor(input.getId());
        input.setContentDescription(title);
        input.setPaddingRelative(dp(14), dp(8), dp(14), dp(8));
        input.setMinHeight(dp(48));
        parent.addView(input, ui.size(-1, -2));
        return input;
    }

    private void serverSettings(LinearLayout content, boolean expanded) {
        boolean custom = !host.equals("api.crossdesk.cn") || port != 9099;
        LinearLayout card = section(content, "", MobileUi.SETTINGS_CARD_RADIUS);
        String title = L10n.tr("服务器");
        LinearLayout header = linkRow(card, title, custom ? L10n.tr("自定义") : L10n.tr("默认"));
        TextView detail = (TextView) header.getChildAt(1);
        View arrow = header.getChildAt(2);

        LinearLayout fields = column();
        fields.setId(R.id.server_fields);
        fields.setVisibility(expanded ? View.VISIBLE : View.GONE);
        arrow.setRotation(expanded ? 90 : 0);
        card.addView(fields);
        ui.divider(fields);
        LinearLayout form = column();
        form.setPaddingRelative(dp(16), dp(6), dp(16), dp(14));
        fields.addView(form);

        LinearLayout customRow = row();
        customRow.setMinimumHeight(dp(52));
        FlPressEffect.attachInk(customRow, Color.TRANSPARENT, dp(12), false, ui.dark);
        customRow.addView(text(L10n.tr("使用自定义服务器"), 16, false), new LinearLayout.LayoutParams(0, -2, 1));
        FlSwitch toggle = new FlSwitch(ui);
        toggle.setId(R.id.custom_server);
        toggle.setContentDescription(L10n.tr("使用自定义服务器"));
        toggle.setChecked(custom);
        customRow.addView(toggle);
        customRow.setClickable(true);
        customRow.setOnClickListener(v -> toggle.performClick());
        form.addView(customRow, ui.size(-1, -2));

        LinearLayout endpoint = column();
        form.addView(endpoint);
        int addressType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI;
        EditText address = serverField(endpoint, R.id.server_address, L10n.tr("服务器地址"), "server.example.com", addressType);
        address.setText(custom ? host : "");
        ui.gap(endpoint, 12);
        EditText number = serverField(endpoint, R.id.server_port, L10n.tr("服务器端口"), "9099", InputType.TYPE_CLASS_NUMBER);
        number.setText(custom ? String.valueOf(port) : "");
        ui.gap(endpoint, 12);
        endpoint.setVisibility(custom ? View.VISIBLE : View.GONE);
        toggle.setOnCheckedChangeListener((button, checked) -> {
            endpoint.setVisibility(checked ? View.VISIBLE : View.GONE);
            String value = checked ? L10n.tr("自定义") : L10n.tr("默认");
            detail.setText(value);
            header.setContentDescription(title + "，" + value);
        });

        EditText proxy = serverField(form, R.id.network_proxy, L10n.tr("网络代理"), "proxy:8080", addressType);
        proxy.setText(preferences.getString(NativeSession.PROXY_PREFERENCE, ""));
        ui.gap(form, 6);
        TextView hint = text(L10n.tr("留空时直接连接。"), 13, false);
        hint.setTextColor(ui.secondary);
        form.addView(hint);

        LinearLayout sessionProxyRow = row();
        sessionProxyRow.setMinimumHeight(dp(52));
        FlPressEffect.attachInk(sessionProxyRow, Color.TRANSPARENT, dp(12), false, ui.dark);
        sessionProxyRow.addView(text(L10n.tr("远控数据也使用代理"), 15, false), new LinearLayout.LayoutParams(0, -2, 1));
        FlSwitch sessionProxy = new FlSwitch(ui);
        sessionProxy.setId(R.id.session_proxy);
        sessionProxy.setContentDescription(L10n.tr("远控数据也使用代理"));
        sessionProxy.setChecked(preferences.getBoolean(NativeSession.SESSION_PROXY_PREFERENCE, false));
        sessionProxyRow.addView(sessionProxy);
        sessionProxyRow.setClickable(true);
        sessionProxyRow.setOnClickListener(v -> sessionProxy.performClick());
        form.addView(sessionProxyRow);
        Runnable saveAndCollapse = () -> {
            if (!saveNetworkSettings(toggle.isChecked(), address, number, proxy, sessionProxy.isChecked())) return;
            hideKeyboard();
            fields.setVisibility(View.GONE);
            arrow.animate().rotation(0f).setDuration(200).start();
            boolean savedCustom = !host.equals("api.crossdesk.cn") || port != 9099;
            toggle.setChecked(savedCustom);
            address.setText(savedCustom ? host : "");
            number.setText(savedCustom ? String.valueOf(port) : "");
            proxy.setText(preferences.getString(NativeSession.PROXY_PREFERENCE, ""));
        };
        ui.divider(fields);
        TextView doneBtn = ui.action(L10n.tr("完成"), ui.blue, saveAndCollapse);
        FlPressEffect.attachInk(doneBtn, Color.TRANSPARENT, 0, false, ui.dark);
        fields.addView(doneBtn);
        header.setOnClickListener(v -> {
            if (fields.getVisibility() == View.VISIBLE) {
                saveAndCollapse.run();
            } else {
                fields.setVisibility(View.VISIBLE);
                if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
                    fields.setAlpha(0f);
                    fields.animate().alpha(1f).setDuration(220).start();
                }
                arrow.animate().rotation(90f).setDuration(200).start();
            }
        });
        backAction = () -> {
            if (fields.getVisibility() != View.VISIBLE || saveNetworkSettings(toggle.isChecked(), address, number, proxy, sessionProxy.isChecked())) {
                hideKeyboard();
                home("");
            }
        };
    }
    private void preferenceSwitch(LinearLayout card, String label, String preference, boolean defaultValue,
                                  java.util.function.Consumer<Boolean> update) {
        LinearLayout item = row();
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setPadding(dp(16), dp(10), dp(14), dp(10));
        item.setMinimumHeight(dp(50));
        FlPressEffect.attachInk(item, Color.TRANSPARENT, 0, false, ui.dark);
        item.addView(text(label, 15, false), new LinearLayout.LayoutParams(0, -2, 1));
        FlSwitch toggle = new FlSwitch(ui);
        toggle.setContentDescription(label);
        toggle.setChecked(preferences.getBoolean(preference, defaultValue));
        toggle.setOnCheckedChangeListener((button, checked) -> {
            preferences.edit().putBoolean(preference, checked).apply();
            update.accept(checked);
        });
        item.addView(toggle);
        item.setClickable(true);
        item.setOnClickListener(v -> toggle.performClick());
        card.addView(item);
    }
    private void editDirectPort() {
        MobileUi dialogUi = ui.elevated();
        LinearLayout body = column();
        EditText input = field(dialogUi, String.valueOf(DEFAULT_DIRECT_PORT), InputType.TYPE_CLASS_NUMBER);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(5)});
        input.setFontFeatureSettings("tnum");
        input.setText(String.valueOf(directPort()));
        input.setSelectAllOnFocus(true);
        body.addView(input, ui.size(-1, 46));
        ui.gap(body, 8);
        TextView hint = text(L10n.tr("未指定端口时默认使用此端口（1–65535），连接时也可在首页端口框或输入 IP:端口 单独覆盖。"), 12, false);
        hint.setTextColor(ui.secondary);
        hint.setLineSpacing(dp(3), 1f);
        body.addView(hint);
        if (directPort() != DEFAULT_DIRECT_PORT) {
            ui.gap(body, 8);
            TextView reset = ui.action(L10n.tr("恢复默认端口（52888）"), ui.blue, () -> {
                input.setText(String.valueOf(DEFAULT_DIRECT_PORT));
                input.setSelection(input.length());
            });
            reset.setTextSize(13);
            reset.setMinHeight(dp(36));
            FlPressEffect.attachInk(reset, Color.TRANSPARENT, dp(12), false, ui.dark);
            body.addView(reset, ui.size(-1, 36));
        }
        final Dialog[] holder = {null};
        Runnable submitDirectPort = () -> {
            String raw = input.getText().toString().trim();
            int value;
            try { value = raw.isEmpty() ? DEFAULT_DIRECT_PORT : Integer.parseInt(raw); }
            catch (NumberFormatException error) { value = -1; }
            if (value < 1 || value > 65535) {
                input.setError(L10n.tr("请输入 1–65535 范围内的端口"));
                input.requestFocus();
                return;
            }
            preferences.edit().putInt(DIRECT_PORT, value).apply();
            if (holder[0] != null) holder[0].dismiss();
            showToast(L10n.tr("默认直连端口已更新为 ") + value, FlToastHost.Tone.SUCCESS);
            if ("settings".equals(page)) settings(false);
            else if ("home".equals(page)) {
                String hostDraft = remote == null ? "" : remote.getText().toString();
                String portDraft = remotePort == null ? "" : remotePort.getText().toString();
                home("");
                if (remote != null) remote.setText(hostDraft);
                if (remotePort != null) remotePort.setText(portDraft);
            }
        };
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE
                    || actionId == android.view.inputmethod.EditorInfo.IME_ACTION_GO) {
                submitDirectPort.run();
                return true;
            }
            return false;
        });
        holder[0] = new FlDialog(ui)
                .title(L10n.tr("默认直连端口"))
                .view(body)
                .focusInput(input)
                .action(L10n.tr("取消"), FlDialog.ButtonTone.NEUTRAL, null)
                .action(L10n.tr("保存"), FlDialog.ButtonTone.PRIMARY, false, submitDirectPort).show();
    }
    private void showPairingInfo(){
        NativeSession.pairingInfo(this,localIdentity,info->{
            if(isFinishing()||isDestroyed()||!page.equals("settings"))return;
            if(info==null){showToast(L10n.tr("安全存储不可用，请解锁设备后重试"), FlToastHost.Tone.WARNING);return;}
            TextView fingerprint=text(info.optString("fingerprint").replaceAll("(.{4})(?!$)","$1 "),14,false);
            fingerprint.setTypeface(android.graphics.Typeface.MONOSPACE);fingerprint.setTextIsSelectable(true);
            fingerprint.setPadding(dp(16),dp(14),dp(16),dp(14));
            fingerprint.setBackground(ui.background(ui.dark ? ui.inset : ui.block, 16));
            new FlDialog(ui)
                .title(L10n.tr("本机配对信息"))
                .message(L10n.tr("将配对信息添加到被控端的可信设备列表，并核对指纹。"))
                .view(fingerprint)
                .action(L10n.tr("取消"), FlDialog.ButtonTone.NEUTRAL, null)
                .action(L10n.tr("复制配对信息"), FlDialog.ButtonTone.PRIMARY, () -> {
                    try{((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("CrossDesk",info.getString("pairing")));showToast(L10n.tr("配对信息已复制。"), FlToastHost.Tone.SUCCESS);}
                    catch(Exception error){showToast(L10n.tr("无法复制配对信息，请重试。"), FlToastHost.Tone.ERROR);}
                }).show();
        });
    }
    private void confirmPreviewSaving(){
        previewDialog = new FlDialog(ui)
            .title(L10n.tr("保存远程画面预览？"))
            .message(L10n.tr("预览可能包含远程电脑上的个人或工作信息。开启后，每次连接会自动将一张画面保存在本机并显示在最近连接中。你可以随时关闭并清除。"))
            .action(L10n.tr("取消"), FlDialog.ButtonTone.NEUTRAL, null)
            .action(L10n.tr("开启保存"), FlDialog.ButtonTone.PRIMARY, () -> previews.setEnabled(true))
            .show();
        previewDialog.setOnDismissListener(d -> { previewDialog = null; renderPreviews(); });
    }
    private void confirmClearPreviews(){
        previewDialog = new FlDialog(ui)
            .title(L10n.tr("清除预览图？"))
            .message(L10n.tr("将删除本机保存的所有远程预览图，保留连接记录和密码。") + (previews.enabled() ? L10n.tr("后续连接仍会保存新的预览图。") : ""))
            .action(L10n.tr("取消"), FlDialog.ButtonTone.NEUTRAL, null)
            .action(L10n.tr("清除"), FlDialog.ButtonTone.DESTRUCTIVE, () -> previews.clear())
            .show();
        previewDialog.setOnDismissListener(d -> previewDialog = null);
    }
    private void renderPreviews(){
        if(previews==null)return;
        if(!previews.enabled()||previews.cleaning)previewCapture=null;
        if(previewSwitch!=null){updatingPreviewSwitch=true;previewSwitch.setChecked(previews.enabled());previewSwitch.setEnabled(hasNetworkConsent()&&!previews.cleaning);updatingPreviewSwitch=false;}
        if(clearPreviewsButton!=null){clearPreviewsButton.setText(previews.cleaning?L10n.tr("正在清除…"):L10n.tr("清除预览图"));clearPreviewsButton.setEnabled(!previews.cleaning);}
        if(previewCleanupError!=null){previewCleanupError.setText(previews.cleanupError);previewCleanupError.setVisibility(previews.cleanupError.isEmpty()?View.GONE:View.VISIBLE);}
        for(Runnable card:previewCards)card.run();
    }
    private void capturePreviewIfNeeded(){
        if(!ready||video==null||previewCapture==null||previewCopying||!previews.current(previewCapture))return;
        if(!history.contains(serverKey(),connectedRemote)){previewCapture=null;return;}
        RemotePreviewStore.Capture capture=previewCapture;NativeSession source=session;previewCopying=true;
        video.capturePreview(bitmap->{
            if(session!=source||previewCapture!=capture||!previews.current(capture)){if(bitmap!=null)bitmap.recycle();return;}
            previewCopying=false;
            if(bitmap!=null){previewCapture=null;previews.save(capture,bitmap);}
            else if(++previewAttempts>=3)previewCapture=null;
        });
    }
    private SegmentedControl segments(String[] titles,int selected,boolean enabled,java.util.function.IntConsumer changed){
        return new SegmentedControl(ui,titles,selected,enabled,changed);
    }
    private boolean saveNetworkSettings(boolean custom, EditText address, EditText number, EditText proxy, boolean full) {
        String name = "api.crossdesk.cn";
        int value = 9099;
        if (custom) {
            name = address.getText().toString().trim();
            if (name.length() > 253 || !name.matches("[A-Za-z0-9.-]+") || name.startsWith(".") || name.endsWith(".")) {
                address.setError(L10n.tr("填写主机名或 IPv4 地址，不含协议和路径"));
                return false;
            }
            try { value = Integer.parseInt(number.getText().toString()); }
            catch (NumberFormatException e) { number.setError(L10n.tr("请输入 1–65535 范围内的端口")); return false; }
            if (value < 1 || value > 65535) { number.setError(L10n.tr("端口范围为 1–65535")); return false; }
        }
        String normalized = NativeSession.normalizeProxy(proxy.getText().toString(), full);
        if (normalized == null) {
            proxy.setError(L10n.tr("请检查代理地址和账号设置。"));
            return false;
        }
        host = name;
        port = value;
        preferences.edit().putString("host", host).putInt("port", port)
                .putString(NativeSession.PROXY_PREFERENCE, normalized)
                .putBoolean(NativeSession.SESSION_PROXY_PREFERENCE, full && !normalized.isEmpty()).apply();
        ensureSignaling();
        return true;
    }
    private void announcements(){
        installRoot("announcements",false);LinearLayout bar=navigation(L10n.tr("通知公告"),()->home(""));
        bar.removeViewAt(bar.getChildCount()-1);announcementRefresh=ui.iconButton("refresh",L10n.tr("刷新公告"),announcementInbox::refresh);bar.addView(announcementRefresh,ui.size(44,44));
        announcementView=new AnnouncementView(ui,announcementInbox,null,this::announcementDetail,this::connectAnnouncements);
        root.addView(announcementView,new LinearLayout.LayoutParams(-1,0,1));announcementInbox.refresh();renderAnnouncements();
    }
    private void announcementDetail(AnnouncementInbox.Item item){
        installRoot("announcement-detail",false);navigation(L10n.tr("公告详情"),this::announcements);
        announcementView=new AnnouncementView(ui,announcementInbox,item,this::announcementDetail,this::connectAnnouncements);
        root.addView(announcementView,new LinearLayout.LayoutParams(-1,0,1));announcementInbox.markRead(item);
    }
    private void connectAnnouncements(){
        if(!preferences.getBoolean("networkConsent",false))consent(()->{ensureSignaling();renderAnnouncements();});
        else{stopSignaling();ensureSignaling();}
    }
    private void renderAnnouncements(){
        if(announcementBadge!=null){int unread=announcementInbox.unread;announcementBadge.setText(unread>99?"99+":String.valueOf(unread));announcementBadge.setVisibility(unread>0?View.VISIBLE:View.GONE);
            if(android.os.Build.VERSION.SDK_INT>=30)((View)announcementBadge.getParent()).setStateDescription(unread>0?L10n.format("{0} 条未读",unread):L10n.tr("无未读公告"));}
        if(announcementRefresh!=null){boolean enabled=announcementInbox.isConnected()&&!announcementInbox.loading;announcementRefresh.setEnabled(enabled);announcementRefresh.setAlpha(enabled?1:.4f);}
        if(announcementView!=null)announcementView.render();
    }
    @Override public void announcement(JSONObject message){
        if(!preferences.getBoolean("networkConsent",false)||signalState!=1)return;
        if("announcements_changed".equals(message.optString("type")))announcementInbox.catalogChanged(message.optBoolean("reset_pages"));else announcementInbox.receive(message);
    }
    @Override public void announcementFailed(String requestId){announcementInbox.failed(requestId);}
    private void privacyPage(){
        LinearLayout content=formPage("privacy",L10n.tr("隐私与授权"),this::settings);LinearLayout card=section(content,"");boolean consent=preferences.getBoolean("networkConsent",false);link(card,L10n.tr("授权状态"),consent?L10n.tr("已授权"):L10n.tr("未授权"),()->{});ui.divider(card);link(card,L10n.tr("隐私政策"),"",this::privacyPolicyPage);
        footer(content,L10n.tr("设备身份及选择保存的访问密码使用 Android Keystore 加密。连接记录仅保存在本机，不纳入设备备份。会话结束时清除应用内缓存的远端剪贴板文本。离开应用后通过画中画或连接通知保持会话，可在应用或通知中断开。"));
        if(consent)content.addView(ui.tonalButton(L10n.tr("撤回联网授权"),ui.destructive,()->new FlDialog(ui)
                .title(L10n.tr("撤回联网授权？"))
                .message(L10n.tr("撤回后将停止远程连接、关闭画面预览保存并清除已有预览。连接记录和密码会保留，重新连接前需再次授权。"))
                .action(L10n.tr("取消"),FlDialog.ButtonTone.NEUTRAL,null)
                .action(L10n.tr("撤回"),FlDialog.ButtonTone.DESTRUCTIVE,()->{preferences.edit().putBoolean("networkConsent",false).apply();appUpdates.setEnabled(false);previews.setEnabled(false);stopSignaling();announcementInbox.reset();privacyPage();})
                .show()), ui.size(-1, 44));
        else content.addView(ui.primary(L10n.tr("阅读并授权"),()->consent(this::privacyPage)), ui.size(-1, 44));
    }
    private void privacyPolicyPage(){
        installRoot("privacy-policy",false);navigation(L10n.tr("隐私政策"),this::privacyPage);
        ScrollView doc = new PrivacyPolicyDocument(this).view(ui);
        doc.setBackgroundColor(ui.surface);
        root.addView(doc,new LinearLayout.LayoutParams(-1,0,1));
    }
    String applicationVersion(){
        try{return getPackageManager().getPackageInfo(getPackageName(),0).versionName;}catch(android.content.pm.PackageManager.NameNotFoundException error){return "";}
    }
    View updateDot(){View dot=new View(this);dot.setBackground(ui.background(DANGER_FILL,4));dot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);return dot;}
    // [custom] In IP-direct-only mode, local sessions do not contact official servers,
    // so bypass the official network consent gate for local features (unlock, clipboard, PiP).
    boolean hasNetworkConsent(){return isIpDirectOnly() || preferences.getBoolean("networkConsent",false);}
    void checkAppUpdates(){
        // [custom] Strictly manual update check against custom GitHub Releases;
        // allowed directly in IP-direct-only mode without official network consent.
        if (appUpdateInstaller != null && appUpdateInstaller.isBusy()) return;
        appUpdates.checkManual();
    }
    void downloadOrInstallAppUpdate() {
        if (appUpdateInstaller == null) return;
        if (appUpdateInstaller.isBusy()) {
            appUpdateInstaller.cancel();
            return;
        }
        AppUpdateChecker.ReleasePackage pkg = appUpdates.availablePackage;
        if (pkg == null || !pkg.isValid()) return;
        if (appUpdateInstaller.isReadyFor(pkg.version)) {
            appUpdateInstaller.install(this);
            return;
        }
        appUpdateInstaller.startDownload(this, pkg, () -> appUpdateInstaller.install(this));
    }
    private void renderAppUpdates(){
        boolean available=appUpdates.updateAvailable();
        if (appUpdateInstaller != null) {
            appUpdateInstaller.resetIfVersionChanged(appUpdates.availableVersion);
        }
        if(navigationDock!=null)navigationDock.setBadgeVisible(1,available);
        if(settingsUpdateDot!=null)settingsUpdateDot.setVisibility(available?View.VISIBLE:View.GONE);
        if(aboutUpdateDot!=null)aboutUpdateDot.setVisibility(available?View.VISIBLE:View.GONE);
        if(aboutUpdateLabel!=null)aboutUpdateLabel.setVisibility(available?View.VISIBLE:View.GONE);
        if(settingsUpdateButton!=null)settingsUpdateButton.setContentDescription(available?L10n.tr("设置，有新版本"):L10n.tr("设置"));
        if(aboutUpdateRow!=null)aboutUpdateRow.setContentDescription(available?L10n.tr("关于，有新版本"):L10n.tr("关于"));
        if(aboutPages!=null&&page.equals("about"))aboutPages.renderUpdates();
    }
    private AboutPages aboutPages(){
        if(aboutPages==null)aboutPages=new AboutPages(this,ui,this::settings,appUpdates,appUpdateInstaller);
        return aboutPages;
    }
    private void about(){ aboutPages().show(); }
    private void sendText(String value){sendTextEdit(0,value);}
    private boolean sendTextEdit(int count,String value){
        if(session==null)return false;
        if(session.textEdit(count,value))return true;
        toast(L10n.tr("当前远端不支持直接输入此文本，请使用支持文本输入的被控端版本，或通过剪贴板发送"));return false;
    }
    private void sendKeyChord(int code, int... modifiers) {
        if (!ready || session == null) return;
        // Capture ownership on the input thread before queuing the chord on RTC.
        int[] addedModifiers = Arrays.stream(RemoteShortcuts.normalize(modifiers))
                .filter(modifier -> !physicalKeyboard.isHeld(modifier)).toArray();
        session.chord(code, addedModifiers, !physicalKeyboard.isHeld(code));
    }
    private void shortcut(int code){sendKeyChord(code, hostPlatform.equals("macos") ? 0x5B : 0x11);}
    private void selectDisplay(){
        if(!ready)return;int count=Math.min(displays.length(),8);if(count==0){toast(L10n.tr("等待远端屏幕信息"));return;}
        MobileUi sheetUi = ui.elevated();
        LinearLayout body = sheetUi.column();
        body.setPadding(dp(18), dp(6), dp(18), dp(18));
        TextView heading = sheetUi.text(L10n.tr("显示器"), 16, true);
        heading.setPadding(dp(8), dp(4), dp(8), dp(10));
        body.addView(heading);
        LinearLayout list = sheetUi.column();
        sheetUi.card(list, 20);
        final Dialog[] holder = {null};
        for (int i = 0; i < count; i++) {
            final int w = i;
            JSONObject display = displays.optJSONObject(i);
            String label = (i + 1) + " · " + (display == null ? L10n.tr("显示器") : display.optString("name", L10n.tr("显示器")));
            if (i > 0) sheetUi.divider(list);
            LinearLayout row = sheetUi.row();
            row.setPadding(dp(16), dp(12), dp(16), dp(12));
            row.setMinimumHeight(dp(48));
            FlPressEffect.attachInk(row, Color.TRANSPARENT, 0, false, ui.dark);
            boolean active = i == selectedDisplay;
            TextView tv = sheetUi.text(label, 14, active);
            tv.setTextColor(active ? sheetUi.blue : sheetUi.ink);
            row.addView(tv, new LinearLayout.LayoutParams(0, -2, 1));
            if (active) row.addView(sheetUi.icon("check", sheetUi.blue), ui.size(16, 16));
            row.setClickable(true);
            row.setFocusable(true);
            row.setOnClickListener(v -> {
                if (holder[0] != null) holder[0].dismiss();
                if (session != null) {
                    if (w != selectedDisplay && video != null) video.resetViewport();
                    selectedDisplay = w;
                    session.control(4, w);
                    if (controls != null) controls.displayResolutions(displayResolutions, selectedDisplay);
                    if (controls != null) controls.resetVideoStatistics();
                }
            });
            list.addView(row);
        }
        body.addView(list);
        holder[0] = FlSnapSheet.show(ui, body, true, true, false, null);
    }
    private void secureAttention(){
        if(!ready||session==null||!hostPlatform.equals("windows"))return;
        if(!remoteServiceAvailable){controlFeedback(L10n.tr("请在远端启用 CrossDesk 系统服务后重试"));return;}
        session.secureAttention();
    }
    private void chooseFile(){
        if(!ready||session==null)return;
        openDocument(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true),null);
    }
    private void saveReceivedFile(java.io.File file){
        if(session==null||!session.files.canSave(file))return;
        openDocument(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,file.getName()),file);
    }
    private void openDocument(Intent intent,java.io.File toSave){
        if(!ready||session==null||documentSession!=null)return;
        documentSession=session;documentToSave=toSave;releaseKeys();
        // 使用独立请求号，防止旧会话的迟到结果覆盖当前正在选择的文件。
        documentRequest=nextDocumentRequest++;
        if (nextDocumentRequest > 0xffff) nextDocumentRequest = 1000;
        pictureInPicture.choosingDocument(true);updatePictureInPicture();
        try{startActivityForResult(intent,documentRequest);mainHandler.postDelayed(documentTimeout,5*60*1000);}
        catch(android.content.ActivityNotFoundException error){documentSession=null;documentToSave=null;pictureInPicture.choosingDocument(false);updatePictureInPicture();controlFeedback(L10n.tr("此设备没有可用的文件选择器"));}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(documentSession==null||request!=documentRequest)return;
        NativeSession source=documentSession;java.io.File saved=documentToSave;
        documentSession=null;documentToSave=null;mainHandler.removeCallbacks(documentTimeout);
        pictureInPicture.choosingDocument(false);updatePictureInPicture();
        if(source!=session||!ready||result!=RESULT_OK||data==null)return;
        if(saved==null)source.sendFiles(pickedFiles(data));
        else if(isDocumentUri(data.getData()))source.saveFile(saved,data.getData());
    }
    static Set<Uri> pickedFiles(Intent data){
        Set<Uri> uris=new LinkedHashSet<>();
        ClipData clip=data.getClipData();
        if(clip!=null)for(int i=0;i<clip.getItemCount();i++){
            Uri uri=clip.getItemAt(i).getUri();
            if(isDocumentUri(uri))uris.add(uri);
        }
        // 单选提供者可能只返回 data，多选时也有提供者在两处返回同一个 URI。
        if(isDocumentUri(data.getData()))uris.add(data.getData());
        return uris;
    }
    private static boolean isDocumentUri(Uri uri){
        // 只接受系统文档提供者返回的授权 URI，避免读取或覆盖任意本地路径。
        return uri!=null&&"content".equals(uri.getScheme())&&!TextUtils.isEmpty(uri.getAuthority());
    }
    @Override public void fileBrowserChanged(JSONObject event) {
        if (ready && controls != null) controls.fileBrowserChanged(event);
    }
    @Override public void filesChanged(String feedback){
        if(!ready||session==null)return;
        if (controls != null) controls.filesChanged();
        if(!feedback.isEmpty())toast(feedback);
    }
    @Override public void controlFeedback(String message){
        toast(message);
    }
    private void updateClipboardFocus() {
        if (session == null) return;
        boolean focused = hasWindowFocus() || (clipboardDialog != null &&
                clipboardDialog.isShowing() && clipboardDialog.getWindow().getDecorView().hasWindowFocus());
        session.clipboardSync.setFocused(focused && foreground && resumed && ready && hasNetworkConsent() &&
                "session".equals(page) && !pictureInPictureUi && !isInPictureInPictureMode() &&
                !session.isClosed() && !session.isViewOnly());
    }

    private void clipboard() {
        NativeSession target = session;
        if (!ready || target == null || target.isViewOnly()) return;
        java.util.function.BooleanSupplier active = () -> ready && session == target && !target.isClosed() && !target.isViewOnly();
        MobileUi dialogUi = ui.elevated();
        LinearLayout panel = column();
        LinearLayout syncRow = row();
        syncRow.setMinimumHeight(dp(52));
        FlPressEffect.attachInk(syncRow, Color.TRANSPARENT, dp(12), false, ui.dark);
        TextView syncLabel = text(L10n.tr("双向自动同步文本剪贴板"), 15, true);
        syncRow.addView(syncLabel, new LinearLayout.LayoutParams(0, -2, 1));
        FlSwitch sync = new FlSwitch(dialogUi);
        sync.setContentDescription(L10n.tr("双向自动同步文本剪贴板"));
        sync.setChecked(target.clipboardSync.enabled());
        sync.setOnCheckedChangeListener((button, checked) -> {
            if (!active.getAsBoolean()) return;
            if (checked) updateClipboardFocus();
            target.clipboardSync.setEnabled(checked);
            button.setChecked(target.clipboardSync.enabled(), false);
            if (controls != null) controls.refreshSessionControls();
        });
        syncRow.addView(sync);
        syncRow.setClickable(true);
        syncRow.setOnClickListener(v -> sync.performClick());
        panel.addView(syncRow);
        TextView hint = text(L10n.tr("仅本次会话。返回前台时会发送新复制的文本。远端复制的文本会覆盖本机剪贴板。"), 12, false);
        hint.setTextColor(ui.secondary);
        panel.addView(hint);
        ui.gap(panel, 10);
        EditText input = field(dialogUi, L10n.tr("要发送到远端的文本"),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setSingleLine(false);
        input.setMinLines(2);
        input.setPadding(dp(14), dp(10), dp(14), dp(10));
        panel.addView(input);
        ui.gap(panel, 10);
        TextView feedback = text("", 13, false);
        feedback.setTextColor(ui.secondary);
        feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        LinearLayout first = row(), second = row();
        panel.addView(first);
        ui.gap(panel, 8);
        panel.addView(second);
        ui.gap(panel, 6);
        panel.addView(feedback);
        clipboardAction(first, L10n.tr("从本机粘贴"), () -> {
            if (!active.getAsBoolean()) return;
            try {
                String value = ClipboardSync.text(getSystemService(ClipboardManager.class).getPrimaryClip());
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
        clipboardAction(first, L10n.tr("发送文本"), () -> {
            if (!active.getAsBoolean()) return;
            target.sendClipboard(input.getText().toString(), error -> {
                if (active.getAsBoolean()) feedback.setText(error.isEmpty() ? L10n.tr("已发送，请在远端粘贴") : error);
            });
        });
        clipboardAction(second, L10n.tr("粘贴到远端"), () -> { if (active.getAsBoolean()) shortcut(86); });
        clipboardAction(second, L10n.tr("复制到本机"), () -> {
            if (!active.getAsBoolean()) return;
            if (remoteClipboard.isEmpty()) { feedback.setText(L10n.tr("尚未收到远端文本")); return; }
            try {
                target.clipboardSync.copy(remoteClipboard);
                feedback.setText(L10n.tr("已复制远端文本"));
            } catch (SecurityException denied) {
                feedback.setText(L10n.tr("复制失败，请重试"));
            }
        });
        clipboardDialog = new FlDialog(ui)
                .title(L10n.tr("剪贴板"))
                .view(panel)
                .action(L10n.tr("关闭"), FlDialog.ButtonTone.NEUTRAL, null)
                .show();
        syncKeyboardCapture();
        panel.getViewTreeObserver().addOnWindowFocusChangeListener(focused -> updateClipboardFocus());
        clipboardDialog.setOnDismissListener(dialog -> {
            if (clipboardDialog == dialog) clipboardDialog = null;
            updateClipboardFocus();
            syncKeyboardCapture();
        });
    }

    private void clipboardAction(LinearLayout row, String label, Runnable action) {
        TextView button = ui.elevated().tonalButton(label, ui.blue, action);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1);
        if (row.getChildCount() > 0) lp.leftMargin = dp(8);
        row.addView(button, lp);
    }
    void licenseDocument(String route,String title,String value,Runnable back){
        installRoot(route,false);navigation(title,back);
        // Bound each selectable accessibility node while keeping every character of long notices.
        java.util.List<String> chunks=new java.util.ArrayList<>();
        for(int start=0;start<value.length();){int end=Math.min(start+4000,value.length());if(end<value.length()){int newline=value.lastIndexOf('\n',end-1);if(newline>start)end=newline+1;else if(Character.isHighSurrogate(value.charAt(end-1)))end--;}chunks.add(value.substring(start,end));start=end;}
        ListView paragraphs=new ListView(this);paragraphs.setId(R.id.page_scroll);paragraphs.setBackgroundColor(ui.surface);paragraphs.setDivider(null);paragraphs.setClipToPadding(false);paragraphs.setPadding(0,dp(8),0,dp(8));
        paragraphs.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_list_item_1,chunks){
            @Override public View getView(int position,View reuse,ViewGroup parent){
                TextView item=(TextView)super.getView(position,reuse,parent);item.setTextColor(ui.ink);item.setTextSize(16);item.setAutoLinkMask(android.text.util.Linkify.WEB_URLS);item.setText(getItem(position));item.setTextIsSelectable(true);item.setLinksClickable(true);item.setLinkTextColor(ui.blue);item.setPadding(dp(16),dp(8),dp(16),dp(8));return item;
            }
        });root.addView(paragraphs,new LinearLayout.LayoutParams(-1,0,1));
    }
    private void ensureSignaling(){
        if(isIpDirectOnly()||!foreground||!preferences.getBoolean("networkConsent",false))return;
        if(signaling!=null&&!signaling.isClosed()&&signalingServer.equals(serverKey())
                && signaling.proxyRemoteSession == preferences.getBoolean(NativeSession.SESSION_PROXY_PREFERENCE, false)
                && signaling.signalingProxy.equals(preferences.getString(NativeSession.PROXY_PREFERENCE, ""))) return;
        if(!announcementServer.equals(serverKey())){announcementInbox.reset();announcementServer=serverKey();}
        stopSignaling();signalState=0;signalError="";signalingServer=serverKey();
        signaling=new NativeSession(this,host,port,"","",this);
        renderSignaling();signaling.start();
    }
    private void stopSignaling(){
        mainHandler.removeCallbacks(presenceTick);recentPresence.setConnected(false,android.os.SystemClock.elapsedRealtime());
        announcementInbox.setConnected(false);
        if(signaling!=null)signaling.close();
        signaling=null;signalingServer="";localIdentity="";signalState=-1;signalError="";renderSignaling();
    }
    private void renderSignaling(){
        boolean consent=preferences.getBoolean("networkConsent",false);
        boolean connected=consent&&signalError.isEmpty()&&signalState==1;
        String label;int tint=ui.warning,background=ui.warningSurface;
        if(!consent)label=L10n.tr("等待隐私授权");
        else if(!signalError.isEmpty()){label=signalError.contains("TLS")?L10n.tr("证书校验失败 · 点击重试"):L10n.tr("连接失败 · 点击重试");tint=ui.red;background=ui.errorSurface;}
        else if(connected){label=L10n.tr("已连接服务器");tint=ui.green;background=ui.successSurface;}
        else if(signalState==7)label=L10n.tr("服务器升级中");
        else label=signalState==0?L10n.tr("正在连接服务器…"):signalState==4?L10n.tr("正在重连服务器…"):L10n.tr("未连接服务器 · 点击重试");
        if(signalBadge!=null){
            android.graphics.drawable.Drawable icon=connected?getDrawable(R.drawable.ic_check_circle):null;
            if(icon!=null){int size=dp(14);icon.setBounds(0,0,size,size);icon.setTint(tint);}
            signalBadge.setCompoundDrawablesRelative(icon,null,null,null);signalBadge.setCompoundDrawablePadding(dp(6));
            signalBadge.setText(label);signalBadge.setTextColor(tint);signalBadge.setBackground(ui.background(background,20));signalBadge.setContentDescription(signalError.isEmpty()?label:signalError+L10n.tr("，点击重试"));
        }
        if(identitySummary!=null)identitySummary.setText(!consent?L10n.tr("完成隐私授权后登记本机身份"):!localIdentity.isEmpty()?L10n.format("本机 ID  {0}",localIdentity):!signalError.isEmpty()?signalError:L10n.tr("正在获取本机 ID…"));
    }
    @Override public void signaling(int state,String deviceId){
        signalState=state;localIdentity=deviceId;signalError="";renderSignaling();
        if(state==1&&session!=null&&!ready)session.connectAs(deviceId);
        long now=android.os.SystemClock.elapsedRealtime();recentPresence.watch(history.list(serverKey()),now);
        recentPresence.setConnected(foreground&&preferences.getBoolean("networkConsent",false)&&state==1&&!deviceId.isEmpty(),now);
        mainHandler.removeCallbacks(presenceTick);if(recentPresence.isConnected())mainHandler.postDelayed(presenceTick,1000);
        if(preferences.getBoolean("networkConsent",false)){announcementInbox.configure(host,port,deviceId);announcementInbox.setConnected(state==1);}
    }
    @Override public void presence(JSONObject message){recentPresence.receive(message,android.os.SystemClock.elapsedRealtime());}
    @Override public void status(String value){if(session!=null&&status!=null)status.setText(value);}
    @Override public void connected(){
        // Transport readiness can be reported again after ICE changes its selected path.
        // The first success consumes pendingPassword; a duplicate must not save it again.
        if(session==null||ready)return;ready=true;if(progressDialog!=null){progressDialog.dismiss();progressDialog=null;}
        try{history.save(serverKey(),connectedRemote,connectedRemote,hostPlatform,rememberPassword,pendingPassword,session.verifiedKey);}catch(Exception error){toast(L10n.tr("密码保存失败，本次连接仍可使用"));}pendingPassword="";sessionScreen();
        windowsUnlockChanged();
        if (session.isViewOnly()) controls.showViewOnlyNotice();
        if(!canUsePictureInPicture())prepareBackgroundSession(true);
        if(videoSettings.supported&&videoSettings.requestId==0)updateVideoSettings(videoSettings.selection, 0);
        // [custom] Remote host version popups disabled; updates are strictly manual per device.
        // if(foreground&&preferences.getBoolean("networkConsent",false))remoteVersionCheck.connected();
    }
    @Override public void ended(String reason){
        if(session!=null)end(reason);
    }
    void copyDiagnostics(boolean failure) {
        String directory = new java.io.File(getNoBackupFilesDir(), "diagnostics").getAbsolutePath();
        String report = NativeSession.diagnosticReport(directory, host, port, failure);
        if (report.isEmpty()) { toast(L10n.tr("复制失败，请重试")); return; }
        getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("CrossDesk",
                "CrossDesk " + applicationVersion() + " (Android)\n" + report));
        toast(L10n.tr("已复制到剪贴板"));
    }

    @Override public void signalingEnded(String reason){
        stopSignaling();signalError=reason;renderSignaling();
        if(session!=null&&!ready&&!connectedRemote.contains(":"))end(reason);
    }
    @Override public void hostKeyChanged(String oldKey,String newKey){
        if(session==null)return;
        boolean viewOnly=session.isViewOnly();
        String id=connectedRemote;
        end("");
        if(!foreground || !newKey.matches("[0-9a-f]{64}"))return;
        String keys=oldKey+"\n↓\n"+newKey;
        TextView keyView = text(keys, 12, false);
        keyView.setTypeface(Typeface.MONOSPACE);
        keyView.setTextIsSelectable(true);
        keyView.setPadding(dp(12), dp(10), dp(12), dp(10));
        keyView.setBackground(ui.background(ui.dark ? ui.inset : ui.block, 14));
        new FlDialog(ui)
                .title(L10n.tr("设备身份已变化"))
                .message(L10n.tr("核对以下公钥指纹后，重新输入密码。"))
                .view(keyView)
                .action(L10n.tr("复制指纹"), FlDialog.ButtonTone.NEUTRAL, () -> {
                    getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("CrossDesk", keys));
                    showToast(L10n.tr("已复制到剪贴板"), FlToastHost.Tone.SUCCESS);
                })
                .action(L10n.tr("取消"), FlDialog.ButtonTone.NEUTRAL, null)
                .action(L10n.tr("连接新设备"), FlDialog.ButtonTone.PRIMARY, () -> {
                    expectedHostKey = newKey;
                    passwordSheet(id, "", true, viewOnly);
                }).show();
    }
    @Override public void passwordRejected(){
        if(session==null)return;
        String id=connectedRemote;boolean remember=rememberPassword;
        boolean viewOnly=session.isViewOnly();
        end("");
        // Let the user replace an expired credential; never retry it automatically.
        if(foreground)passwordSheet(id,L10n.tr("访问密码错误，请重新输入"),remember,viewOnly);
    }
    private void cancelVideoSettingsTimeout(){if(videoSettingsTimeout!=null)mainHandler.removeCallbacks(videoSettingsTimeout);videoSettingsTimeout=null;}
    private void showRemoteUpdate(){
        // [custom] Remote host version popups disabled.
        return;
    }
    private void resetRemoteVersionCheck(){
        remoteVersionCheck.reset();
        if(remoteUpdateDialog!=null){remoteUpdateDialog.dismiss();remoteUpdateDialog=null;}
    }
    private void cancelDisplayResolutionTimeout(){if(displayResolutionTimeout!=null)mainHandler.removeCallbacks(displayResolutionTimeout);displayResolutionTimeout=null;}
    private void updateDisplayResolution(RemoteDisplayResolutions.Mode mode){
        if(!ready||session==null||!hasNetworkConsent())return;
        RemoteDisplayResolutions.Display display=displayResolutions.display(selectedDisplay);
        if(!displayResolutions.pending&&display!=null&&display.supports(mode)&&display.current.same(mode)){
            session.rememberDisplayResolution(display);return;
        }
        RemoteDisplayResolutions.Request request=displayResolutions.begin(selectedDisplay,mode);if(request==null)return;
        cancelDisplayResolutionTimeout();session.displayResolution(request);
        if(controls!=null)controls.displayResolutions(displayResolutions,selectedDisplay);
        displayResolutionTimeout=()->{displayResolutions.expire(request.id);if(controls!=null)controls.displayResolutions(displayResolutions,selectedDisplay);};
        mainHandler.postDelayed(displayResolutionTimeout,10000);
    }
    @Override public void displayResolutionFailed(long requestId){
        displayResolutions.expire(requestId);
        if(!displayResolutions.pending)cancelDisplayResolutionTimeout();
        if(controls!=null)controls.displayResolutions(displayResolutions,selectedDisplay);
    }
    private RemoteVideoSettings loadVideoDefaults(SharedPreferences defaults) {
        android.util.DisplayMetrics metrics = getResources().getDisplayMetrics();
        return new RemoteVideoSettings(defaults, Math.max(metrics.widthPixels, metrics.heightPixels));
    }
    private void resetVideoSettings(){
        cancelDisplayResolutionTimeout();displayResolutions=new RemoteDisplayResolutions();
        cancelVideoSettingsTimeout();
        videoSettings = loadVideoDefaults(sessionDefaults);
    }
    private void updateVideoSettings(RemoteVideoSettings.Values value, int saveFields){
        if(!ready||session==null||!hasNetworkConsent())return;
        long request=videoSettings.begin(value, saveFields);if(request<0)return;
        cancelVideoSettingsTimeout();if(controls!=null)controls.videoSettings(videoSettings);session.videoSettings(value,request);
        videoSettingsTimeout=()->{videoSettings.expire(request);if(controls!=null)controls.videoSettings(videoSettings);};mainHandler.postDelayed(videoSettingsTimeout,5000);
    }
    @Override public void cursorChanged(int shape, RemoteCursorBitmap bitmap, boolean positionUpdate) {
        if (video == null || session == null) return;
        video.setCursor(shape, bitmap);
        if (positionUpdate) video.setHostCursor(session.cursorDisplay, session.cursorX, session.cursorY);
    }
    @Override public void data(JSONObject message){
        if(session==null)return;
        if(message.optInt("type",-1)==3||message.optInt("type",-1)==16){
            RemoteDisplayResolutions.Display confirmed=displayResolutions.receive(message);
            if(confirmed!=null&&session!=null)session.rememberDisplayResolution(confirmed);
            if(!displayResolutions.pending)cancelDisplayResolutionTimeout();
            if(controls!=null)controls.displayResolutions(displayResolutions,selectedDisplay);
            if(message.optInt("type",-1)==16)return;
        }
        if(message.optInt("type",-1)==5){JSONObject service=message.optJSONObject("service_status");remoteServiceAvailable=service!=null&&service.optBoolean("available",false);return;}
        if(message.optInt("type",-1)==12){if(!ready)return;videoSettings.receive(message);if(!videoSettings.pending)cancelVideoSettingsTimeout();if(controls!=null)controls.videoSettings(videoSettings);return;}
        JSONObject info=message.optJSONObject("host_info");
        if(info!=null){
            hostPlatform=info.optString("platform","");JSONArray list=info.optJSONArray("displays");if(list!=null)displays=list;history.metadata(serverKey(),connectedRemote,info.optString("host_name"),hostPlatform);
            if(controls!=null)controls.setHostPlatform(hostPlatform);
            syncKeyboardCapture();
            if(video!=null)video.refreshCursorVisibility();
            if(controls!=null)controls.refreshTouchCapability();
            boolean wasSupported=videoSettings.supported;videoSettings.setSupported(info.optBoolean("supports_video_settings", false), info.optBoolean("supports_high_frame_rate", false));
            if(!videoSettings.supported)cancelVideoSettingsTimeout();
            if(controls!=null)controls.videoSettings(videoSettings);
            if(videoSettings.supported&&!wasSupported)updateVideoSettings(videoSettings.selection, 0);
            // [custom] Remote host version popups disabled; updates are strictly manual per device.
            // if(foreground&&preferences.getBoolean("networkConsent",false))remoteVersionCheck.hostInfo(info);
        }
    }
    private void cancelPendingFillUnlock() {
        if (pendingFillUnlockTask != null) {
            mainHandler.removeCallbacks(pendingFillUnlockTask);
            pendingFillUnlockTask = null;
        }
    }
    private void dismissWindowsUnlock() {
        cancelPendingFillUnlock();
        if (fillUnlockDialog != null) { fillUnlockDialog.dismiss(); fillUnlockDialog = null; }
        if (windowsUnlockDialog != null) windowsUnlockDialog.dismiss();
        windowsUnlockDialog = null;
    }
    // [custom] UU-Remote-style lock-screen fill unlock: first-time fill leaves Enter to the user; saved one-tap fill sends Enter.
    private void fillUnlock() {
        if (session == null || !ready || session.isViewOnly()) return;
        String saved = connectedRemote.isEmpty() ? "" : history.savedFillPassword(serverKey(), connectedRemote);
        if (!saved.isEmpty()) performFillUnlock(saved, true);
        else openFillUnlockDialog();
    }
    private void openFillUnlockDialog() {
        if (session == null || !ready || session.isViewOnly() || fillUnlockDialog != null || isFinishing()) return;
        releaseKeys();
        if (controls != null) { controls.closeKeyboard(); controls.cancelMouseInput(); }
        if (video != null) video.releaseMouse();
        boolean hasSaved = !connectedRemote.isEmpty() && !history.savedFillPassword(serverKey(), connectedRemote).isEmpty();
        MobileUi dialogUi = ui.elevated();
        LinearLayout content = column();
        LinearLayout passwordRow = row();
        SuperellipseDrawable pwdBg = dialogUi.background(dialogUi.block, 14);
        pwdBg.setStroke(Math.max(1, dp(0.75f)), ui.dark ? 0x24FFFFFF : 0x16000000);
        passwordRow.setBackground(pwdBg);
        EditText password = field(dialogUi, L10n.tr("Windows 锁屏密码或 PIN"),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        password.setBackgroundColor(Color.TRANSPARENT);
        password.setSaveEnabled(false);
        password.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        passwordRow.addView(password, new LinearLayout.LayoutParams(0, dp(48), 1));
        final FrameLayout[] eyeHolder = {null};
        eyeHolder[0] = ui.ghostIconButton("eye", L10n.tr("显示密码"), ui.secondary, 20, () -> {
            boolean hidden = password.getTransformationMethod() != null;
            password.setTransformationMethod(hidden ? null : PasswordTransformationMethod.getInstance());
            password.setSelection(password.length());
            ((MobileUi.Icon) eyeHolder[0].getChildAt(0)).setName(hidden ? "eye_off" : "eye");
        });
        LinearLayout.LayoutParams eyeLp = ui.size(40, 40);
        eyeLp.rightMargin = dp(4);
        passwordRow.addView(eyeHolder[0], eyeLp);
        content.addView(passwordRow, ui.size(-1, -2));
        ui.gap(content, 8);
        CheckBox remember = styledCheckBox(L10n.tr("保存密码，下次点击「一键解锁」自动填入并回车"));
        remember.setChecked(hasSaved);
        content.addView(remember);
        TextView hint = text(L10n.tr("本次填入后请自行按回车（Windows PIN 输满后会自动解锁）。密码加密保存在本机。"), 12, false);
        hint.setTextColor(ui.secondary);
        content.addView(hint);
        final Dialog[] holder = {null};
        if (hasSaved) {
            ui.gap(content, 8);
            TextView clearBtn = ui.action(L10n.tr("清除已保存密码"), ui.destructive, () -> {
                history.saveFillPassword(serverKey(), connectedRemote, "");
                if (controls != null) controls.refreshUnlockPill();
                if (holder[0] != null) holder[0].dismiss();
                toast(L10n.tr("已清除保存的锁屏密码"));
            });
            FlPressEffect.attachInk(clearBtn, Color.TRANSPARENT, dp(14), false, ui.dark);
            content.addView(clearBtn);
        }
        Runnable submitFillUnlock = () -> {
            String value = password.getText().toString();
            if (!RecentConnections.validUnlockPassword(value, false)) {
                showToast(L10n.tr("请输入有效锁屏密码或 PIN"), FlToastHost.Tone.ERROR);
                return;
            }
            if (remember.isChecked() && !connectedRemote.isEmpty()) {
                String saveError = history.saveFillPassword(serverKey(), connectedRemote, value);
                if (!saveError.isEmpty()) {
                    showToast(saveError, FlToastHost.Tone.ERROR);
                    return;
                }
                if (controls != null) controls.refreshUnlockPill();
            }
            if (holder[0] != null) holder[0].dismiss();
            performFillUnlock(value, false);
        };
        password.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        password.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE
                    || actionId == android.view.inputmethod.EditorInfo.IME_ACTION_GO) {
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
        fillUnlockDialog = holder[0];
        syncKeyboardCapture();
        holder[0].setOnDismissListener(d -> {
            password.setText("");
            if (fillUnlockDialog == holder[0]) fillUnlockDialog = null;
            syncKeyboardCapture();
        });
    }
    private void performFillUnlock(String secret, boolean pressEnter) {
        if (session == null || !ready || session.isViewOnly() || secret.isEmpty()) return;
        cancelPendingFillUnlock();
        final NativeSession targetSession = session;
        Runnable doFill = () -> {
            pendingFillUnlockTask = null;
            if (targetSession != session || targetSession.isClosed() || targetSession.isViewOnly()) return;
            if (!targetSession.textEdit(0, secret)) {
                showToast(L10n.tr("无法填入锁屏密码，请检查连接状态"), FlToastHost.Tone.ERROR);
                return;
            }
            if (pressEnter) {
                Runnable enterTask = () -> {
                    pendingFillUnlockTask = null;
                    if (targetSession != session || targetSession.isClosed() || targetSession.isViewOnly()
                            || targetSession.isRemoteDesktopUnlocked()) return;
                    targetSession.chord(0x0D, new int[0], true);
                };
                pendingFillUnlockTask = enterTask;
                mainHandler.postDelayed(enterTask, 250);
            }
        };
        if (targetSession.isRemoteLockWallpaper()) {
            targetSession.chord(0x20, new int[0], true);
            final long deadline = android.os.SystemClock.elapsedRealtime() + 700;
            Runnable waitPrompt = new Runnable() {
                @Override public void run() {
                    if (targetSession != session || targetSession.isClosed() || targetSession.isViewOnly()) {
                        pendingFillUnlockTask = null;
                        return;
                    }
                    if (!targetSession.isRemoteLockWallpaper() || android.os.SystemClock.elapsedRealtime() >= deadline) {
                        pendingFillUnlockTask = doFill;
                        mainHandler.postDelayed(doFill, 250);
                    } else {
                        pendingFillUnlockTask = this;
                        mainHandler.postDelayed(this, 100);
                    }
                }
            };
            pendingFillUnlockTask = waitPrompt;
            mainHandler.postDelayed(waitPrompt, 150);
        } else {
            doFill.run();
        }
        toast(pressEnter ? L10n.tr("正在自动填入并解锁…") : L10n.tr("已填入密码，请按回车或等待解锁"));
    }
    @Override public void windowsUnlockChanged() {
        /* [upstream default]
        NativeSession current = session;
        if (current == null || !current.hasWindowsUnlockOffer()) { dismissWindowsUnlock(); return; }
        if (windowsUnlockDialog != null || !ready || !foreground || !resumed || pictureInPictureUi ||
                isInPictureInPictureMode() || current.isViewOnly() || !hasNetworkConsent() || isFinishing()) return;
        if (current.trySavedWindowsUnlock()) return;
        releaseKeys();
        if (controls != null) { controls.closeKeyboard(); controls.cancelMouseInput(); }
        if (video != null) video.releaseMouse();
        MobileUi dialogUi = ui.elevated();
        LinearLayout content = column();
        LinearLayout passwordRow = row();
        SuperellipseDrawable pwdBg = dialogUi.background(dialogUi.block, 14);
        pwdBg.setStroke(Math.max(1, dp(0.75f)), ui.dark ? 0x24FFFFFF : 0x16000000);
        passwordRow.setBackground(pwdBg);
        // [custom] Disable IME suggestions & allow visibility toggle so space characters in Windows lock passwords are preserved and verifiable.
        EditText password = field(dialogUi, L10n.tr("Windows 账号密码"),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        password.setBackgroundColor(Color.TRANSPARENT);
        password.setSaveEnabled(false);
        password.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        passwordRow.addView(password, new LinearLayout.LayoutParams(0, dp(48), 1));
        final FrameLayout[] eyeHolder = {null};
        eyeHolder[0] = ui.ghostIconButton("eye", L10n.tr("显示密码"), ui.secondary, 20, () -> {
            boolean hidden = password.getTransformationMethod() != null;
            password.setTransformationMethod(hidden ? null : PasswordTransformationMethod.getInstance());
            password.setSelection(password.length());
            ((MobileUi.Icon) eyeHolder[0].getChildAt(0)).setName(hidden ? "eye_off" : "eye");
        });
        LinearLayout.LayoutParams eyeLp = ui.size(40, 40);
        eyeLp.rightMargin = dp(4);
        passwordRow.addView(eyeHolder[0], eyeLp);
        content.addView(passwordRow, ui.size(-1, -2));
        CheckBox blank = blankAccountOption(password);
        if (current.unlockAllowsBlank) content.addView(blank);
        blank.setChecked(current.hasBlankUnlockDraft());
        CheckBox useDraft = styledCheckBox(L10n.tr("确认使用已填写的密码解锁此 Windows 账号"));
        if (current.hasUnlockDraft() && !current.hasBlankUnlockDraft()) {
            useDraft.setOnCheckedChangeListener((button, checked) -> {
                if (checked) { blank.setChecked(false); password.setText(""); }
                passwordRow.setVisibility(checked ? View.GONE : View.VISIBLE);
                blank.setVisibility(checked ? View.GONE : View.VISIBLE);
            });
            useDraft.setChecked(true);
            content.addView(useDraft, 0);
        }
        CheckBox remember = styledCheckBox(L10n.tr("下次直接登录"));
        remember.setChecked(current.hasUnlockDraft());
        content.addView(remember);
        TextView savedHint = text(L10n.tr("保存在本机，供解锁此设备上的账号时使用。"), 12, false);
        savedHint.setTextColor(ui.secondary);
        content.addView(savedHint);
        TextView pinBtn = ui.action(L10n.tr("在 Windows 登录界面使用 PIN"), ui.blue, this::dismissWindowsUnlock);
        FlPressEffect.attachInk(pinBtn, Color.TRANSPARENT, dp(14), false, ui.dark);
        content.addView(pinBtn);
        final Dialog[] holder = {null};
        holder[0] = new FlDialog(ui)
                .title(L10n.tr("远端 Windows 已锁屏"))
                .view(content)
                .secure(true)
                .action(L10n.tr("取消"), FlDialog.ButtonTone.NEUTRAL, null)
                .action(L10n.tr("解锁"), FlDialog.ButtonTone.PRIMARY, false, () -> {
                    if (current == session && current.confirmWindowsUnlock(password.getText().toString(),
                            blank.isChecked(), remember.isChecked(), useDraft.isChecked())) {
                        if (holder[0] != null) holder[0].dismiss();
                    } else {
                        showToast(L10n.tr("无法提交 Windows 密码。"), FlToastHost.Tone.ERROR);
                    }
                }).show();
        windowsUnlockDialog = holder[0];
        holder[0].setOnDismissListener(d -> {
            password.setText("");
            if (current.hasWindowsUnlockOffer()) current.cancelWindowsUnlock();
            if (windowsUnlockDialog == holder[0]) windowsUnlockDialog = null;
            syncKeyboardCapture();
        });
        */
    }

    private void dismissPrivacyUnlockDialog() {
        if (privacyUnlockDialog != null) { privacyUnlockDialog.dismiss(); privacyUnlockDialog = null; }
        privacyUnlockMessage = null;
        privacyLockButton = null;
    }
    private static final int MICROPHONE_PERMISSION = 44;
    private NativeSession microphonePermissionSession;
    private long microphonePermissionRequest;
    private void toggleMicrophone() {
        if (session == null || !ready || !foreground || pictureInPictureUi) return;
        if (session.microphonePending()) { session.stopMicrophone(); return; }
        long request = session.beginMicrophone();
        if (request == 0) return;
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            session.microphonePermission(request, true);
        } else {
            microphonePermissionSession = session;
            microphonePermissionRequest = request;
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, MICROPHONE_PERMISSION);
        }
    }
    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code != MICROPHONE_PERMISSION) return;
        if (session != null && session == microphonePermissionSession && foreground && !pictureInPictureUi)
            session.microphonePermission(microphonePermissionRequest,
                    results.length > 0 && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED);
        microphonePermissionSession = null;
    }
    @Override public void microphoneChanged() {
        if (controls != null) controls.refreshSessionControls();
    }
    @Override public void privacyChanged() {
        if (controls != null && session != null) {
            controls.privacyScreen(session.privacyScreen);
            controls.refreshUnlockPill();
        }
        if (!ready || session == null || !session.privacyScreen.unlockNotice) {
            dismissPrivacyUnlockDialog(); return;
        }
        if (!foreground || pictureInPictureUi || isInPictureInPictureMode() || isFinishing()) return;
        if (privacyUnlockDialog == null) {
            releaseKeys();
            if (controls != null) { controls.closeKeyboard(); controls.cancelMouseInput(); }
            if (video != null) video.releaseMouse();
            MobileUi dialogUi = ui.elevated();
            LinearLayout body = column();
            privacyUnlockMessage = text("", 15, false);
            privacyUnlockMessage.setTextColor(ui.secondary);
            privacyUnlockMessage.setLineSpacing(dp(4), 1f);
            body.addView(privacyUnlockMessage);
            ui.gap(body, 16);
            privacyLockButton = ui.primary(L10n.tr("锁定"), () -> { if (session != null) session.lockPrivacy(); });
            body.addView(privacyLockButton, ui.size(-1, 48));
            TextView confirmBtn = dialogUi.tonalButton(L10n.tr("确认"), ui.ink, () -> {
                if (session != null) session.privacyScreen.unlockNotice = false;
                dismissPrivacyUnlockDialog();
            });
            LinearLayout.LayoutParams clp = ui.size(-1, 48);
            clp.topMargin = dp(8);
            body.addView(confirmBtn, clp);
            privacyUnlockDialog = new FlDialog(ui)
                    .title(L10n.tr("隐私屏已被解锁"))
                    .view(body)
                    .cancelable(false)
                    .show();
        }
        String feedback = session.privacyScreen.feedback(android.os.SystemClock.elapsedRealtime());
        if (privacyUnlockMessage != null) {
            privacyUnlockMessage.setText(L10n.tr("被控端已通过组合键解除隐私屏。点击“锁定”将重新开启隐私屏，并禁止本机使用组合键解锁。")
                + (feedback.isEmpty() ? "" : "\n\n" + feedback));
        }
        if (privacyLockButton != null) {
            boolean enabled = !session.isViewOnly() && session.privacyScreen.canLock(android.os.SystemClock.elapsedRealtime());
            privacyLockButton.setEnabled(enabled);
            privacyLockButton.setAlpha(enabled ? 1f : 0.45f);
        }
    }
    @Override public void videoSize(int width, int height) {
        videoWidth = width;
        videoHeight = height;
        if (video != null) video.videoSize(width, height,
                session != null && session.frameDisplay == selectedDisplay ? selectedDisplay : -1);
        if (controls != null) controls.videoSize(width, height);
        pictureInPicture.videoSize(width, height);
        updatePictureInPicture();
    }
    @Override public void clipboard(String value) {
        remoteClipboard = value;
        if (session != null) session.clipboardSync.receive(value);
    }
    @Override public void statistics(RemoteNetworkStatistics.Snapshot value){if(controls!=null)controls.statistics(value);if(value.fps>0)capturePreviewIfNeeded();}
    @Override public boolean onGenericMotionEvent(MotionEvent event) {
        // Position-class touchpad wheels follow keyboard focus. Give local controls first refusal.
        if (resumed && "session".equals(page) && video != null && controls != null && controls.acceptsTouchpadScroll()
                && video.forwardRawTouchpadScroll(event)) return true;
        return super.onGenericMotionEvent(event);
    }

    private boolean acceptsRemoteKeys() {
        return foreground && resumed && ready && session != null && !session.isClosed() &&
                !session.isViewOnly() && "session".equals(page) && !pictureInPictureUi &&
                !isInPictureInPictureMode() && privacyUnlockDialog == null && windowsUnlockDialog == null
                && fillUnlockDialog == null && clipboardDialog == null && hasWindowFocus();
    }

    private void syncKeyboardCapture() {
        if (Build.VERSION.SDK_INT < 36 || Build.VERSION.SDK_INT_FULL < Build.VERSION_CODES_FULL.BAKLAVA_1) return;
        View focus = getCurrentFocus();
        boolean capture = acceptsRemoteKeys() && "windows".equals(hostPlatform) &&
                controls != null && !controls.menuOpen() &&
                (!(focus instanceof EditText) || focus instanceof RemoteKeyboardInput);
        if (keyboardCaptureRequested == capture) return;
        keyboardCaptureRequested = capture;
        if (!capture) releaseKeys();
        Window window = getWindow();
        WindowManager.LayoutParams attrs = window.getAttributes();
        attrs.setKeyboardCaptureEnabled(capture);
        window.setAttributes(attrs);
    }

    private boolean useLayoutText() {
        return session != null && session.supportsTextInput() && controls != null && !controls.gameModeActive();
    }

    @SuppressWarnings("deprecation")
    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int keyCode = event.getKeyCode(), deviceId = event.getDeviceId(), action = event.getAction();
        if (action == KeyEvent.ACTION_UP) {
            // Release the original route even if the modifier state or focused view changed.
            if (keyCode == KeyEvent.KEYCODE_BACK && !RemotePhysicalKeyboard.isEscBack(event) &&
                    video != null && video.mouseInput.backButtonUp(deviceId)) return true;
            return physicalKeyboard.up(event) || super.dispatchKeyEvent(event);
        }
        if ((action != KeyEvent.ACTION_DOWN && action != KeyEvent.ACTION_MULTIPLE) || !acceptsRemoteKeys() ||
                (controls != null && controls.menuOpen())) {
            return super.dispatchKeyEvent(event);
        }
        boolean hardware = RemotePhysicalKeyboard.isHardwareKeyEvent(event);
        if (action == KeyEvent.ACTION_DOWN && hardware && (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)
                && event.hasModifiers(KeyEvent.META_CTRL_ON | KeyEvent.META_ALT_ON)
                && event.getRepeatCount() == 0 && controls != null && controls.toggleGameMouse()) {
            physicalKeyboard.consumeLocally(event);
            return true;
        }
        View focus = getCurrentFocus();
        boolean remoteEditor = focus instanceof RemoteKeyboardInput;
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (controls == null || controls.menuOpen() || (focus instanceof EditText && !remoteEditor))
                return super.dispatchKeyEvent(event);
            if (action == KeyEvent.ACTION_DOWN && video != null && controls.acceptsRemappedMouseButton() && RemoteMouseInput.isRightButtonBack(event)) {
                video.mouseInput.backButtonDown(deviceId, event.getRepeatCount());
                return true;
            }
            if (!RemotePhysicalKeyboard.isEscBack(event)) return super.dispatchKeyEvent(event);
        }
        boolean shortcut = event.isCtrlPressed() || event.isAltPressed() || event.isMetaPressed() ||
                (hardware && physicalKeyboard.hasShortcutModifier());
        boolean layoutText = hardware && useLayoutText();
        if (layoutText && physicalKeyboard.layoutChord(event)) shortcut = false;
        final boolean forwardShortcut = shortcut;
        java.util.function.IntPredicate forwardFilter = code -> {
            if (!(focus instanceof EditText)) return true;
            if (!remoteEditor) return false;
            // [custom] Physical keyboards must bypass the hidden RemoteKeyboardInput editor unless IME composition is active.
            if (hardware && !((RemoteKeyboardInput) focus).hasPendingComposition()) return true;
            return !((RemoteKeyboardInput) focus).isAcceptingInput() || forwardShortcut ||
                    code == 17 || code == 18 || code == 91 || code == 27 || code == 9 ||
                    (code >= 33 && code <= 40) || code == 45 || code == 46 || (code >= 112 && code <= 123);
        };
        boolean forwarded = action == KeyEvent.ACTION_MULTIPLE
                ? physicalKeyboard.multiple(event, hardware, layoutText, "windows".equals(hostPlatform), forwardFilter)
                : physicalKeyboard.down(event, hardware, layoutText, "windows".equals(hostPlatform), forwardFilter);
        if (!forwarded) return super.dispatchKeyEvent(event);
        if (remoteEditor && controls != null) controls.resetKeyboardContext();
        return true;
    }

    private void releaseKeys() { physicalKeyboard.releaseAll(); }
    private void navigateBack(){if(backAction==null)return;navigatingBack=true;try{backAction.run();}finally{navigatingBack=false;}}
    private void back() {
        if (session != null && ready) {
            if (controls != null) controls.dismissPanelOnBack();
            return;
        }
        pageHost.finish();
        if (session != null) end("");
        else if (backAction != null) navigateBack();
        else finish();
    }
    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        updateClipboardFocus();
        syncKeyboardCapture();
        if (focus) {
            applySystemBars();
        } else {
            releaseKeys();
            if (video != null) video.releaseMouse();
        }
    }
    @Override public void onMultiWindowModeChanged(boolean multiWindow, Configuration config) {
        super.onMultiWindowModeChanged(multiWindow, config);
        applySystemBars();
        updateWindowOrientation();
    }
    private void updateWindowOrientation() {
        if (!page.equals("session")) updateHomeOrientation();
        else if (!isInPictureInPictureMode()) applySessionOrientation();
    }
    // The manifest keeps key dispatch enabled so hardware Back events retain their source.
    @SuppressWarnings("deprecation")
    @android.annotation.SuppressLint("GestureBackNavigation") @Override public void onBackPressed(){back();}
    @Override public void onConfigurationChanged(Configuration config){
        super.onConfigurationChanged(config);
        // 会话结束后再应用新主题，避免系统切换外观时重建视频窗口。
        if(session==null&&themeChanged()){recreateForTheme();return;}
        releaseKeys();
        updateWindowOrientation();
        sizePasswordDialog();
        if(privacyDialog instanceof PrivacyConsentDialog)((PrivacyConsentDialog)privacyDialog).updateSize();
        if(controls!=null&&!pictureInPictureUi)controls.post(controls::constrainPanels);
        if(video!=null)video.post(this::updatePictureInPicture);
    }
    private boolean supportsPictureInPicture(){return getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE);}
    private boolean canUsePictureInPicture(){
        if(!preferences.getBoolean(AUTO_PICTURE_IN_PICTURE, true) || !supportsPictureInPicture())return false;
        android.app.AppOpsManager ops=getSystemService(android.app.AppOpsManager.class);
        int mode=ops.checkOpNoThrow(android.app.AppOpsManager.OPSTR_PICTURE_IN_PICTURE,android.os.Process.myUid(),getPackageName());
        return mode==android.app.AppOpsManager.MODE_ALLOWED||mode==android.app.AppOpsManager.MODE_DEFAULT;
    }
    private void captureBackgroundSession(){
        BackgroundSession retained=backgroundSession;if(retained==null)return;
        retained.identity=localIdentity;retained.signalState=signalState;retained.platform=hostPlatform;retained.displays=displays;
        retained.muted=muted;retained.selectedDisplay=selectedDisplay;retained.remoteServiceAvailable=remoteServiceAvailable;
        retained.clipboard=remoteClipboard;retained.videoSettings=videoSettings;retained.displayResolutions=displayResolutions;
        retained.width=videoWidth;retained.height=videoHeight;
    }
    private boolean prepareBackgroundSession(boolean inform){
        if(!ready||session==null||session.isClosed()||isFinishing()||!hasNetworkConsent())return false;
        if(backgroundSession!=null&&!backgroundSession.ended)return RemoteSessionService.current()==backgroundSession;
        BackgroundSession retained=new BackgroundSession(this,session,host,port,connectedRemote);
        backgroundSession=retained;captureBackgroundSession();retained.attach(this);session.setListener(retained);
        if(!RemoteSessionService.retain(this,retained)){
            session.setListener(this);retained.detach(this);backgroundSession=null;
            if(inform)toast(L10n.tr("后台保活未能启动，请保持应用在前台"));return false;
        }
        if(inform){
            toast(L10n.tr("已启用后台保活，可从连接通知返回或断开"));
            requestBackgroundNotifications();
        }
        return true;
    }
    private void requestBackgroundNotifications(){
        if(android.os.Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED&&!preferences.getBoolean("notificationPermissionAsked",false)){
            preferences.edit().putBoolean("notificationPermissionAsked",true).apply();
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},43);
        }
    }
    private boolean restoreBackgroundSession(){
        BackgroundSession retained=backgroundSession!=null?backgroundSession:RemoteSessionService.current();
        if(retained==null)return false;
        if(retained.ended||retained.session.isClosed()||!hasNetworkConsent()||!host.equals(retained.host)||port!=retained.port){
            retained.detach(this);retained.finish(L10n.tr("后台连接已结束，请重新连接"));backgroundSession=null;
            if(session==retained.session)end(retained.endReason);return false;
        }
        boolean rebuild=session!=retained.session||video==null||!page.equals("session");
        backgroundSession=retained;session=retained.session;
        if(retained.signaling!=null){
            signaling=retained.signaling;retained.signaling=null;signaling.setListener(this);
            signalingServer=serverKey();localIdentity=retained.identity;signalState=retained.signalState;
        }
        connectedRemote=retained.remote;
        sessionDefaults = defaultsForDevice(connectedRemote);
        hostPlatform=retained.platform;displays=retained.displays;muted=retained.muted;selectedDisplay=retained.selectedDisplay;
        remoteServiceAvailable=retained.remoteServiceAvailable;remoteClipboard=retained.clipboard;
        videoSettings=retained.videoSettings;displayResolutions=retained.displayResolutions;ready=true;retained.attach(this);
        if(rebuild)sessionScreen();
        if(videoSettings.supported && videoSettings.requestId == 0) updateVideoSettings(videoSettings.selection, 0);
        if(retained.width>0&&retained.height>0)videoSize(retained.width,retained.height);
        if(controls!=null){controls.setHostPlatform(hostPlatform);controls.setMuted(muted);controls.videoSettings(videoSettings);controls.displayResolutions(displayResolutions,selectedDisplay);}
        filesChanged("");
        retained.setBackground(false);signaling(signalState,localIdentity);
        return true;
    }
    private android.app.PictureInPictureParams pictureInPictureParams(){
        Rect source = video==null||pictureInPictureUi||isInPictureInPictureMode()?null:video.pictureInPictureBounds();
        return pictureInPicture.parameters(source, canUsePictureInPicture());
    }
    private void updatePictureInPicture(){
        if(!supportsPictureInPicture()||isDestroyed())return;
        try{setPictureInPictureParams(pictureInPictureParams());}
        catch(IllegalArgumentException|IllegalStateException error){android.util.Log.w("CrossDesk","Picture in Picture parameters unavailable",error);}
    }
    private void enterRemotePictureInPicture(){
        if(isInPictureInPictureMode())return;
        if(!canUsePictureInPicture()){
            prepareBackgroundSession(false);return;
        }
        if(!pictureInPicture.canEnter()||session==null||session.isClosed()||isFinishing())return;
        android.app.PictureInPictureParams params=pictureInPictureParams();
        setPictureInPictureUi(true);
        boolean entered=false;
        try{entered=enterPictureInPictureMode(params);}
        catch(IllegalArgumentException|IllegalStateException error){android.util.Log.w("CrossDesk","Picture in Picture could not start",error);}
        if(!entered){setPictureInPictureUi(false);prepareBackgroundSession(false);}
    }
    private void setPictureInPictureUi(boolean value){
        pictureInPictureUi=value;
        updateClipboardFocus();
        if (value) dismissWindowsUnlock();
        if (session != null) session.setUnlockForeground(!value && foreground && resumed);
        if (value && session != null) session.stopMicrophone();
        syncKeyboardCapture();
        if(value){releaseKeys();hideKeyboard();pageHost.finish();if(disconnectDialog!=null)disconnectDialog.dismiss();if(remoteUpdateDialog!=null)remoteUpdateDialog.dismiss();}
        if(controls!=null)controls.setPictureInPicture(value);
        if(video!=null)video.setPictureInPicture(value);
        if(safeArea!=null)safeArea.requestApplyInsets();
    }
    @Override protected void onUserLeaveHint(){
        super.onUserLeaveHint();
        if(documentSession!=null)return;
        if(!canUsePictureInPicture()||!pictureInPicture.canEnter())prepareBackgroundSession(false);
        else if(android.os.Build.VERSION.SDK_INT<31)enterRemotePictureInPicture();
    }
    @Override public void onPictureInPictureModeChanged(boolean active,Configuration config){
        super.onPictureInPictureModeChanged(active,config);
        if(active){enteredPictureInPicture=true;markSignalingBackgrounded();}
        else if(resumed)verifySignaling();
        setPictureInPictureUi(active);
        if(!active&&video!=null)video.post(this::updatePictureInPicture);
    }
    @android.annotation.TargetApi(31)
    @Override public void onPictureInPictureUiStateChanged(android.app.PictureInPictureUiState state){
        super.onPictureInPictureUiStateChanged(state);
        if(android.os.Build.VERSION.SDK_INT>=35&&state.isTransitioningToPip())setPictureInPictureUi(true);
    }
    @Override protected void onResume(){super.onResume();resumed=true;if("session".equals(page))remoteOrientation.resume(this);if(appUpdateInstaller!=null)appUpdateInstaller.onResume(this);verifySignaling();privacyChanged();if(!isInPictureInPictureMode())enteredPictureInPicture=false;setPictureInPictureUi(isInPictureInPictureMode());updatePictureInPicture();if(ready&&!canUsePictureInPicture())prepareBackgroundSession(true);if(backgroundSession!=null)requestBackgroundNotifications();}
    // onStart marks a new visit; focus/resume callbacks must not reopen a refused notice.
    @Override protected void onPause(){resumed=false;remoteOrientation.pause();updateClipboardFocus();dismissWindowsUnlock();if(session!=null)session.setUnlockForeground(false);syncKeyboardCapture();releaseKeys();if(controls!=null)controls.cancelMouseInput();if(video!=null)video.releaseMouse();super.onPause();}
    @Override protected void onStart(){super.onStart();foreground=true;restoreBackgroundSession();if(!isIpDirectOnly()&&!skipThemeConsent&&!hasNetworkConsent())consent(this::renderSignaling);skipThemeConsent=false;ensureSignaling();showConnectionMessage();}
    @Override protected void onStop(){if(session!=null)session.stopMicrophone();dismissPrivacyUnlockDialog();if(controls!=null)controls.closeKeyboard();foreground=false;appUpdates.cancelPending();if(privacyDialog!=null)privacyDialog.dismiss();pageHost.finish();
        markSignalingBackgrounded();
        if(connectionDialog!=null)connectionDialog.dismiss();
        // Closing native PiP is an explicit end, not a request for invisible
        // fallback. An unavailable/failed PiP can hand its live session off.
        if(!isFinishing()&&!enteredPictureInPicture&&ready&&(backgroundSession!=null||documentSession==null)&&prepareBackgroundSession(false)){
            if (controls != null) controls.closeFileBrowser();
            captureBackgroundSession();backgroundSession.detach(this);backgroundSession.setBackground(true);
            backgroundSession.signaling=signaling;
            if(signaling!=null){signaling.setListener(backgroundSession);signaling=null;}
            mainHandler.removeCallbacks(presenceTick);recentPresence.setConnected(false,android.os.SystemClock.elapsedRealtime());announcementInbox.setConnected(false);
            cancelDisplayResolutionTimeout();if(displayResolutions.pending)displayResolutions.expire(displayResolutions.requested.id);
            cancelVideoSettingsTimeout();if(videoSettings.pending)videoSettings.expire(videoSettings.requestId);
            resetRemoteVersionCheck();if(disconnectDialog!=null)disconnectDialog.dismiss();
        }else if(documentSession==null||documentSession!=session||isFinishing()){if(session!=null)end(isFinishing()?"":L10n.tr("远程窗口已关闭，或后台保活未能启动，会话已结束"));stopSignaling();}
        super.onStop();}
    @Override protected void onDestroy(){
        remoteOrientation.pause();
        if (clipboardDialog != null) clipboardDialog.dismiss();
        if (Build.VERSION.SDK_INT>=35) unregisterReceiver(systemAppearance);
        releaseKeys();
        getSystemService(InputManager.class).unregisterInputDeviceListener(inputDevices);
        getSystemService(android.net.ConnectivityManager.class).unregisterNetworkCallback(signalingNetwork);dismissPrivacyUnlockDialog();mainHandler.removeCallbacks(documentTimeout);documentSession=null;documentToSave=null;appUpdates.cancelPending();if(appUpdateInstaller!=null)appUpdateInstaller.cancel();pageHost.finish();resetRemoteVersionCheck();cancelVideoSettingsTimeout();cancelDisplayResolutionTimeout();previews.removeListener(previewChanged);if(privacyDialog!=null)privacyDialog.dismiss();if(previewDialog!=null)previewDialog.dismiss();announcementInbox.close();if(disconnectDialog!=null)disconnectDialog.dismiss();if(passwordDialog!=null)passwordDialog.dismiss();if(progressDialog!=null)progressDialog.dismiss();
        if(connectionDialog!=null)connectionDialog.dismiss();
        boolean retained=!isFinishing()&&backgroundSession!=null&&!backgroundSession.ended&&RemoteSessionService.current()==backgroundSession;
        if(backgroundSession!=null){
            backgroundSession.detach(this);
            if(!retained)backgroundSession.finish("");
        }
        if(!retained){if(session!=null)session.close();stopSignaling();}else{mainHandler.removeCallbacks(presenceTick);session=signaling=null;}
        super.onDestroy();}
}
