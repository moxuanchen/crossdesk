package cn.crossdesk.mobile.session;

/**
 * Shared reading of the Windows host's interactive stage.
 *
 * The host reports one of four stages and every consumer has to agree on
 * them: the privacy screen decides whether the host desktop may be shown
 * while the unlock controls decide whether the host counts as locked. A
 * secure desktop hides the desktop just like the lock screen does, so it
 * counts as locked as well.
 */
public final class WindowsInteractiveStage {
    public static final String LOCK_SCREEN = "lock-screen";
    public static final String CREDENTIAL_UI = "credential-ui";
    public static final String SECURE_DESKTOP = "secure-desktop";
    public static final String USER_DESKTOP = "user-desktop";

    private WindowsInteractiveStage() {
    }

    /** The host is locked: its desktop cannot be driven remotely. */
    public static boolean isLocked(String stage) {
        return LOCK_SCREEN.equals(stage) || CREDENTIAL_UI.equals(stage) ||
                SECURE_DESKTOP.equals(stage);
    }

    /** The host shows an ordinary, unlocked desktop. */
    public static boolean isUnlocked(String stage) {
        return USER_DESKTOP.equals(stage);
    }

    /** The credential prompt with a password box is on screen. */
    public static boolean isCredentialPrompt(String stage) {
        return CREDENTIAL_UI.equals(stage);
    }

    /** The host desktop is confirmed available only at the ordinary user desktop. */
    public static boolean isDesktopVisible(String stage) {
        return USER_DESKTOP.equals(stage);
    }
}
