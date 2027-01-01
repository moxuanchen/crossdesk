package cn.crossdesk.mobile.input;

import android.view.KeyEvent;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Shared button ownership and cursor position for the video surface and mouse bar. */
public final class RemoteMouseInput {
    public interface Sender { void send(float x, float y, int flag, int wheel); }
    public interface PreciseWheelSender { void send(float x, float y, int flag, int wheelDelta); }
    public interface RelativeMotion { void move(float dx, float dy); }
    public RelativeMotion relativeMotion;
    public PreciseWheelSender preciseWheelSender;
    private final Sender sender;
    private float x = .5f, y = .5f;
    private boolean gestureLeft;
    private int virtualButtons;
    private int hardwareButtons;
    private final Set<Integer> backButtonDevices = new HashSet<>();
    // Remember where each hover press began, including presses that started in a black margin.
    private final Map<Integer, Boolean> hoverMiddleDevices = new HashMap<>();
    private long revision;
    public Runnable didCancel, aimVirtualPointer;
    public float viewportWidth, viewportHeight;

    public RemoteMouseInput(Sender sender) { this.sender = sender; }
    public boolean hasVirtualButton() { return virtualButtons != 0; }
    public boolean hasPressedButton() { return buttons() != 0; }
    public long revision() { return revision; }
    private int buttons() {
        return hardwareButtons | virtualButtons | (gestureLeft ? 1 : 0)
                | (!backButtonDevices.isEmpty() ? 2 : 0)
                | (hoverMiddleDevices.containsValue(true) ? 4 : 0);
    }
    public static boolean isRightButtonBack(KeyEvent event) {
        // Linux BTN_RIGHT distinguishes the physical right button from a mouse's Back button.
        return event.getKeyCode() == KeyEvent.KEYCODE_BACK && event.getScanCode() == 0x111;
    }
    public void backButtonDown(int device, int repeat) {
        if (repeat != 0) return;
        int previous = buttons();
        backButtonDevices.add(device);
        sendChanges(previous);
    }
    public boolean backButtonUp(int device) {
        int previous = buttons();
        if (!backButtonDevices.remove(device)) return false;
        sendChanges(previous);
        return true;
    }
    public void hoverMiddleDown(int device, boolean inside) {
        int previous = buttons();
        if (hoverMiddleDevices.putIfAbsent(device, inside) == null) sendChanges(previous);
    }
    public void hoverMiddleUp(int device) {
        if (hoverMiddleDevices.isEmpty()) return;
        int previous = buttons();
        if (hoverMiddleDevices.remove(device) != null) sendChanges(previous);
    }
    public void releaseHoverMiddleButtons() {
        int previous = buttons();
        hoverMiddleDevices.clear();
        sendChanges(previous);
    }
    private void sendChanges(int previous) {
        int current = buttons();
        for (int i = 0; i < 3; i++) {
            int bit = 1 << i;
            if (((previous ^ current) & bit) != 0) send(2 * i + ((current & bit) != 0 ? 1 : 2), 0);
        }
    }
    public void hardwareButtons(int mask) {
        int previous = buttons();
        hardwareButtons = mask & 7;
        sendChanges(previous);
    }
    public void setPosition(float x, float y) {
        this.x = Math.max(0, Math.min(1, x)); this.y = Math.max(0, Math.min(1, y));
    }
    public void move(float x, float y) {
        setPosition(x, y);
        send(0, 0);
    }
    public void drag(float dx, float dy) {
        if (!hasVirtualButton() || viewportWidth <= 0 || viewportHeight <= 0) return;
        if (relativeMotion != null) relativeMotion.move(dx, dy);
        else move(x + dx / viewportWidth, y + dy / viewportHeight);
    }
    public void gestureLeft(boolean down) {
        if (down && hasVirtualButton()) return;
        if (gestureLeft == down) return;
        int previous = buttons();
        gestureLeft = down;
        sendChanges(previous);
    }
    public void click(int down, int up) {
        if (hasVirtualButton() || (buttons() & (1 << ((down - 1) / 2))) != 0) return;
        send(down, 0); send(up, 0);
    }
    public void virtualButton(int bit, boolean down) {
        setVirtualButtons(down ? virtualButtons | bit : virtualButtons & ~bit);
    }
    private void setVirtualButtons(int mask) {
        if (mask == virtualButtons) return;
        if ((mask & ~virtualButtons) != 0) {
            gestureLeft(false);
            revision++;
        }
        if (aimVirtualPointer != null) aimVirtualPointer.run();
        int previous = buttons();
        virtualButtons = mask;
        sendChanges(previous);
    }
    public void scroll(int direction) {
        if (direction == 0) return;
        if (aimVirtualPointer != null) aimVirtualPointer.run();
        send(7, direction);
    }
    public void wheel(int dx, int dy) {
        if (dx != 0) send(8, dx);
        if (dy != 0) send(7, dy);
    }
    public void wheelPreciseAt(float x, float y, int dxDelta, int dyDelta, WheelBackend backend) {
        if (dxDelta == 0 && dyDelta == 0) return;
        if (backend == WheelBackend.DEFAULT) {
            this.x = x;
            this.y = y;
        } else {
            move(x, y);
        }
        int hx = backend == WheelBackend.X11 ? -dxDelta : dxDelta;
        int vy = backend == WheelBackend.WAYLAND ? -dyDelta : dyDelta;
        if (preciseWheelSender != null) {
            if (hx != 0) preciseWheelSender.send(this.x, this.y, 8, hx);
            if (vy != 0) preciseWheelSender.send(this.x, this.y, 7, vy);
        }
    }
    public enum WheelBackend {
        DEFAULT, X11, WAYLAND;

        // The Wayland portal's positive vertical axis scrolls down.
        public int verticalSteps(int dy) { return this == WAYLAND ? -dy : dy; }
    }

    public void wheelAt(float x, float y, int dx, int dy, WheelBackend backend) {
        if (dx == 0 && dy == 0) return;
        if (backend == WheelBackend.DEFAULT) {
            this.x = x;
            this.y = y;
        } else {
            // Linux injects the wheel at the system cursor. Both packets use the ordered mouse stream.
            move(x, y);
        }
        wheel(dx, dy, backend);
    }
    public void wheel(int dx, int dy, WheelBackend backend) {
        // X11 button 6 scrolls left.
        wheel(backend == WheelBackend.X11 ? -dx : dx, backend.verticalSteps(dy));
    }
    public void releaseAll() {
        int previous = buttons();
        backButtonDevices.clear();
        hoverMiddleDevices.clear();
        sendChanges(previous);
        hardwareButtons(0);
        gestureLeft(false);
        setVirtualButtons(0);
        revision++;
        if (didCancel != null) didCancel.run();
    }
    private void send(int flag, int wheel) { sender.send(x, y, flag, wheel); }
}
