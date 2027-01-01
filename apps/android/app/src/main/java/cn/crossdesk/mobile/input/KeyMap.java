package cn.crossdesk.mobile.input;

import android.view.KeyEvent;

public final class KeyMap {
    public static int windowsCode(int code) {
        if (code >= KeyEvent.KEYCODE_A && code <= KeyEvent.KEYCODE_Z) return 0x41 + code - KeyEvent.KEYCODE_A;
        if (code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9) return 0x30 + code - KeyEvent.KEYCODE_0;
        if (code >= KeyEvent.KEYCODE_F1 && code <= KeyEvent.KEYCODE_F12) return 0x70 + code - KeyEvent.KEYCODE_F1;
        if (code >= KeyEvent.KEYCODE_NUMPAD_0 && code <= KeyEvent.KEYCODE_NUMPAD_9) return 0x60 + code - KeyEvent.KEYCODE_NUMPAD_0;
        return switch (code) {
            case KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> 0x0D;
            case KeyEvent.KEYCODE_DEL -> 0x08;
            case KeyEvent.KEYCODE_FORWARD_DEL -> 0x2E;
            case KeyEvent.KEYCODE_TAB -> 0x09;
            case KeyEvent.KEYCODE_ESCAPE -> 0x1B;
            case KeyEvent.KEYCODE_SPACE -> 0x20;
            case KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> 0x10;
            case KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT -> 0x11;
            case KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT -> 0x12;
            case KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_RIGHT -> 0x5B;
            case KeyEvent.KEYCODE_DPAD_LEFT -> 0x25;
            case KeyEvent.KEYCODE_DPAD_UP -> 0x26;
            case KeyEvent.KEYCODE_DPAD_RIGHT -> 0x27;
            case KeyEvent.KEYCODE_DPAD_DOWN -> 0x28;
            case KeyEvent.KEYCODE_MOVE_HOME -> 0x24;
            case KeyEvent.KEYCODE_MOVE_END -> 0x23;
            case KeyEvent.KEYCODE_PAGE_UP -> 0x21;
            case KeyEvent.KEYCODE_PAGE_DOWN -> 0x22;
            case KeyEvent.KEYCODE_INSERT -> 0x2D;
            case KeyEvent.KEYCODE_CAPS_LOCK -> 0x14;
            case KeyEvent.KEYCODE_NUM_LOCK -> 0x90;
            case KeyEvent.KEYCODE_SCROLL_LOCK -> 0x91;
            case KeyEvent.KEYCODE_SYSRQ -> 0x2C;
            case KeyEvent.KEYCODE_BREAK -> 0x13;
            case KeyEvent.KEYCODE_NUMPAD_DIVIDE -> 0x6F;
            case KeyEvent.KEYCODE_NUMPAD_MULTIPLY -> 0x6A;
            case KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> 0x6D;
            case KeyEvent.KEYCODE_NUMPAD_ADD -> 0x6B;
            case KeyEvent.KEYCODE_NUMPAD_DOT -> 0x6E;
            case KeyEvent.KEYCODE_NUMPAD_COMMA -> 0x6C;
            case KeyEvent.KEYCODE_NUMPAD_EQUALS -> 0xBB;
            case KeyEvent.KEYCODE_MINUS -> 0xBD;
            case KeyEvent.KEYCODE_EQUALS -> 0xBB;
            case KeyEvent.KEYCODE_LEFT_BRACKET -> 0xDB;
            case KeyEvent.KEYCODE_RIGHT_BRACKET -> 0xDD;
            case KeyEvent.KEYCODE_BACKSLASH -> 0xDC;
            case KeyEvent.KEYCODE_SEMICOLON -> 0xBA;
            case KeyEvent.KEYCODE_APOSTROPHE -> 0xDE;
            case KeyEvent.KEYCODE_COMMA -> 0xBC;
            case KeyEvent.KEYCODE_PERIOD -> 0xBE;
            case KeyEvent.KEYCODE_SLASH -> 0xBF;
            case KeyEvent.KEYCODE_GRAVE -> 0xC0;
            // [custom] Additional hardware keyboard keys (menu/apps and Japanese/OEM keys).
            case KeyEvent.KEYCODE_MENU -> 0x5D;
            case KeyEvent.KEYCODE_ZENKAKU_HANKAKU -> 0xF3;
            case KeyEvent.KEYCODE_KANA -> 0x15;
            case KeyEvent.KEYCODE_HENKAN -> 0x1C;
            case KeyEvent.KEYCODE_MUHENKAN -> 0x1D;
            case KeyEvent.KEYCODE_RO -> 0xC1;
            default -> 0;
        };
    }

    // [custom] Resolve standard Linux evdev scan codes when an external keyboard reports KEYCODE_UNKNOWN.
    public static int windowsCodeFromScanCode(int scanCode) {
        return switch (scanCode) {
            case 1 -> 0x1B; // Esc
            case 2 -> 0x31; case 3 -> 0x32; case 4 -> 0x33; case 5 -> 0x34; case 6 -> 0x35;
            case 7 -> 0x36; case 8 -> 0x37; case 9 -> 0x38; case 10 -> 0x39; case 11 -> 0x30;
            case 12 -> 0xBD; // -
            case 13 -> 0xBB; // =
            case 14 -> 0x08; // Backspace
            case 15 -> 0x09; // Tab
            case 16 -> 0x51; case 17 -> 0x57; case 18 -> 0x45; case 19 -> 0x52; case 20 -> 0x54;
            case 21 -> 0x59; case 22 -> 0x55; case 23 -> 0x49; case 24 -> 0x4F; case 25 -> 0x50;
            case 26 -> 0xDB; // [
            case 27 -> 0xDD; // ]
            case 28 -> 0x0D; // Enter
            case 29 -> 0x11; // Left Ctrl
            case 30 -> 0x41; case 31 -> 0x53; case 32 -> 0x44; case 33 -> 0x46; case 34 -> 0x47;
            case 35 -> 0x48; case 36 -> 0x4A; case 37 -> 0x4B; case 38 -> 0x4C;
            case 39 -> 0xBA; // ;
            case 40 -> 0xDE; // '
            case 41 -> 0xC0; // `
            case 42 -> 0x10; // Left Shift
            case 43 -> 0xDC; // \
            case 44 -> 0x5A; case 45 -> 0x58; case 46 -> 0x43; case 47 -> 0x56; case 48 -> 0x42;
            case 49 -> 0x4E; case 50 -> 0x4D;
            case 51 -> 0xBC; // ,
            case 52 -> 0xBE; // .
            case 53 -> 0xBF; // /
            case 54 -> 0x10; // Right Shift
            case 55 -> 0x6A; // Numpad *
            case 56 -> 0x12; // Left Alt
            case 57 -> 0x20; // Space
            case 58 -> 0x14; // Caps Lock
            case 59 -> 0x70; case 60 -> 0x71; case 61 -> 0x72; case 62 -> 0x73; case 63 -> 0x74;
            case 64 -> 0x75; case 65 -> 0x76; case 66 -> 0x77; case 67 -> 0x78; case 68 -> 0x79;
            case 69 -> 0x90; // Num Lock
            case 70 -> 0x91; // Scroll Lock
            case 71 -> 0x67; case 72 -> 0x68; case 73 -> 0x69; case 74 -> 0x6D;
            case 75 -> 0x64; case 76 -> 0x65; case 77 -> 0x66; case 78 -> 0x6B;
            case 79 -> 0x61; case 80 -> 0x62; case 81 -> 0x63; case 82 -> 0x60; case 83 -> 0x6E;
            case 87 -> 0x7A; case 88 -> 0x7B; // F11, F12
            case 96 -> 0x0D; // Numpad Enter
            case 97 -> 0x11; // Right Ctrl
            case 98 -> 0x6F; // Numpad /
            case 99 -> 0x2C; // SysRq / PrintScreen
            case 100 -> 0x12; // Right Alt
            case 102 -> 0x24; case 103 -> 0x26; case 104 -> 0x21; case 105 -> 0x25;
            case 106 -> 0x27; case 107 -> 0x23; case 108 -> 0x28; case 109 -> 0x22;
            case 110 -> 0x2D; case 111 -> 0x2E;
            case 119 -> 0x13; // Pause
            case 125, 126 -> 0x5B; // Left/Right Win
            case 127 -> 0x5D; // Apps / Menu
            default -> 0;
        };
    }

    public static int windowsCode(KeyEvent event) {
        if (event == null) return 0;
        int code = windowsCode(event.getKeyCode());
        if (code == 0 && event.getScanCode() > 0) {
            code = windowsCodeFromScanCode(event.getScanCode());
        }
        return code;
    }
    // High bit is the Shift modifier; zero means use the clipboard for this text.
    public static int ascii(char ch) {
        if (ch >= 'a' && ch <= 'z') return ch - 'a' + 0x41;
        if (ch >= 'A' && ch <= 'Z') return ch | 0x100;
        if (ch >= '0' && ch <= '9') return ch;
        if (ch == '\n') return 0x0D;
        if (ch == '\t') return 0x09;
        if (ch == ' ') return 0x20;
        String plain = "-=[]\\;',./`";
        String shifted = "_+{}|:\"<>?~";
        int[] codes = {0xBD,0xBB,0xDB,0xDD,0xDC,0xBA,0xDE,0xBC,0xBE,0xBF,0xC0};
        int i = plain.indexOf(ch);
        if (i >= 0) return codes[i];
        i = shifted.indexOf(ch);
        if (i >= 0) return codes[i] | 0x100;
        i = ")!@#$%^&*(".indexOf(ch);
        return i < 0 ? 0 : (0x30 + i) | 0x100;
    }
}
