package cn.crossdesk.mobile;

/**
 * Shared reading of the Windows host's interactive stage.
 *
 * The host reports one of four stages and every consumer has to agree on
 * them: the privacy screen decides whether the host desktop may be shown
 * while the unlock controls decide whether the host counts as locked. A
 * secure desktop hides the desktop just like the lock screen does, so it
 * counts as locked as well.
 */
final class WindowsInteractiveStage {
    static final String LOCK_SCREEN = "lock-screen";
    static final String CREDENTIAL_UI = "credential-ui";
    static final String SECURE_DESKTOP = "secure-desktop";
    static final String USER_DESKTOP = "user-desktop";

    private WindowsInteractiveStage() {
    }

    /** The host is locked: its desktop cannot be driven remotely. */
    static boolean isLocked(String stage) {
        return LOCK_SCREEN.equals(stage) || CREDENTIAL_UI.equals(stage) ||
                SECURE_DESKTOP.equals(stage);
    }

    /** The host shows an ordinary, unlocked desktop. */
    static boolean isUnlocked(String stage) {
        return USER_DESKTOP.equals(stage);
    }

    /** The credential prompt with a password box is on screen. */
    static boolean isCredentialPrompt(String stage) {
        return CREDENTIAL_UI.equals(stage);
    }

    /**
     * The host desktop may be shown. An unknown stage keeps the desktop
     * available: only a confirmed locked stage hides it.
     */
    static boolean isDesktopVisible(String stage) {
        return stage == null || stage.isEmpty() || !isLocked(stage);
    }
}
