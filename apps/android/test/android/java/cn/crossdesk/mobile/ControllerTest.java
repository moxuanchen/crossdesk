package cn.crossdesk.mobile;

import android.content.Context;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.lang.reflect.Field;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import static org.junit.Assert.*;
import cn.crossdesk.mobile.input.KeyMap;
import cn.crossdesk.mobile.input.RemotePhysicalKeyboard;
import cn.crossdesk.mobile.session.NativeSession;
import cn.crossdesk.mobile.session.RemoteNetworkStatistics;
import cn.crossdesk.mobile.session.RemotePrivacyScreen;
import cn.crossdesk.mobile.session.WindowsInteractiveStage;
import cn.crossdesk.mobile.settings.RecentConnections;
import cn.crossdesk.mobile.settings.SecretStore;

@RunWith(AndroidJUnit4.class)
public class ControllerTest {

    @Test public void presenceCallbacksRejectDisconnectedAndPreviousSignalingGeneration()throws Exception{
        var instrumentation=InstrumentationRegistry.getInstrumentation();
        var delivered=new java.util.concurrent.atomic.AtomicInteger();
        NativeSession.Listener listener=new NativeSession.Listener(){
            public void status(String value){}public void connected(){}public void ended(String reason){}
            public void data(JSONObject value){}public void videoSize(int width,int height){}public void clipboard(String value){}public void statistics(RemoteNetworkStatistics.Snapshot value){}
            public void presence(JSONObject value){delivered.incrementAndGet();}
        };
        NativeSession session=new NativeSession(instrumentation.getTargetContext(),"127.0.0.1",1,"","",listener);
        Field workerField=NativeSession.class.getDeclaredField("RTC"),requestedField=NativeSession.class.getDeclaredField("presenceRequested");workerField.setAccessible(true);requestedField.setAccessible(true);
        ExecutorService worker=(ExecutorService)workerField.get(null);
        var event=NativeSession.class.getDeclaredMethod("onNativeEvent",int.class,byte[].class);event.setAccessible(true);
        java.util.function.BiConsumer<Integer,String> send=(type,json)->{
            try{event.invoke(session,type,json.getBytes(java.nio.charset.StandardCharsets.UTF_8));}catch(Exception error){throw new RuntimeException(error);}
        };
        try{
            send.accept(1,"{\"controller\":false,\"status\":1,\"generation\":1}");
            worker.submit(()->{requestedField.setBoolean(session,true);return null;}).get(5,TimeUnit.SECONDS);
            send.accept(9,"{\"type\":\"presence\",\"devices\":[],\"generation\":1}");
            worker.submit(()->{}).get(5,TimeUnit.SECONDS);instrumentation.waitForIdleSync();assertEquals(1,delivered.get());
            send.accept(1,"{\"controller\":false,\"status\":4,\"generation\":2}");
            send.accept(9,"{\"type\":\"presence\",\"devices\":[],\"generation\":1}");
            send.accept(1,"{\"controller\":false,\"status\":1,\"generation\":3}");
            worker.submit(()->{requestedField.setBoolean(session,true);return null;}).get(5,TimeUnit.SECONDS);
            send.accept(9,"{\"type\":\"presence\",\"devices\":[],\"generation\":1}");
            worker.submit(()->{}).get(5,TimeUnit.SECONDS);instrumentation.waitForIdleSync();assertEquals(1,delivered.get());
            send.accept(1,"{\"controller\":false,\"status\":1,\"generation\":3}");
            send.accept(9,"{\"type\":\"presence_update\",\"id\":\"123456789\",\"online\":true,\"generation\":3}");
            worker.submit(()->{}).get(5,TimeUnit.SECONDS);instrumentation.waitForIdleSync();assertEquals("Repeated login readiness keeps the current subscription",2,delivered.get());
        }finally{session.close();worker.submit(()->{}).get(5,TimeUnit.SECONDS);}
    }

    @Test public void repeatedNativeConnectedEventsNotifyAndInitializeOnlyOnce()throws Exception{
        var instrumentation=InstrumentationRegistry.getInstrumentation();
        var notifications=new java.util.concurrent.atomic.AtomicInteger();
        NativeSession.Listener listener=new NativeSession.Listener(){
            public void status(String value){}public void connected(){notifications.incrementAndGet();}public void ended(String reason){}
            public void data(JSONObject value){}public void videoSize(int width,int height){}public void clipboard(String value){}public void statistics(RemoteNetworkStatistics.Snapshot value){}
        };
        NativeSession session=new NativeSession(instrumentation.getTargetContext(),"127.0.0.1",1,"123456789","test",listener);
        Field workerField=NativeSession.class.getDeclaredField("RTC"),audioField=NativeSession.class.getDeclaredField("audio");workerField.setAccessible(true);audioField.setAccessible(true);
        ExecutorService worker=(ExecutorService)workerField.get(null);
        var event=NativeSession.class.getDeclaredMethod("onNativeEvent",int.class,byte[].class);event.setAccessible(true);
        byte[] connected="{\"status\":1}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        try{
            // Exercise the Java native-callback path without starting a network peer.
            event.invoke(session,2,connected);Object audio=worker.submit(()->audioField.get(session)).get(5,TimeUnit.SECONDS);
            instrumentation.waitForIdleSync();assertEquals(1,notifications.get());assertNotNull(audio);
            event.invoke(session,2,connected);event.invoke(session,2,connected);
            assertSame("Duplicate readiness must not replace the audio player",audio,worker.submit(()->audioField.get(session)).get(5,TimeUnit.SECONDS));
            instrumentation.waitForIdleSync();assertEquals("One desktop connection must notify the UI only once",1,notifications.get());
        }finally{session.close();worker.submit(()->{}).get(5,TimeUnit.SECONDS);}
    }
    @Test public void keyboardSupportsDesktopVirtualKeys() {
        assertEquals(0x41, KeyMap.windowsCode(KeyEvent.KEYCODE_A));
        assertEquals(0x2E, KeyMap.windowsCode(KeyEvent.KEYCODE_FORWARD_DEL));
        assertEquals(0x11, KeyMap.windowsCode(KeyEvent.KEYCODE_CTRL_LEFT));
        assertEquals(0x5B, KeyMap.windowsCode(KeyEvent.KEYCODE_META_LEFT));
        assertEquals(0xDB | 0x100, KeyMap.ascii('{'));
        assertEquals(0x31 | 0x100, KeyMap.ascii('!'));
        assertEquals(0, KeyMap.ascii('中'));
        assertEquals(0x08, KeyMap.windowsCodeFromScanCode(14));
        assertEquals(0x0D, KeyMap.windowsCodeFromScanCode(28));
        assertEquals(0x1B, KeyMap.windowsCodeFromScanCode(1));
        assertEquals(0x2E, KeyMap.windowsCodeFromScanCode(111));
        assertEquals(0x20, KeyMap.windowsCodeFromScanCode(57));
        assertEquals(0x41, KeyMap.windowsCodeFromScanCode(30));
    }

    @Test public void physicalKeyboardHandlesScanCodeFallbackRepeatsAndMultiple() {
        java.util.List<String> events = new java.util.ArrayList<>();
        java.util.List<String> commits = new java.util.ArrayList<>();
        RemotePhysicalKeyboard keyboard = new RemotePhysicalKeyboard(
                (code, down) -> events.add(code + ":" + (down ? "down" : "up")),
                commits::add);

        KeyEvent unknownBackspaceDown = new KeyEvent(0, 0, KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_UNKNOWN, 0, 0, 1, 14, 0, InputDevice.SOURCE_KEYBOARD);
        KeyEvent unknownBackspaceUp = new KeyEvent(0, 0, KeyEvent.ACTION_UP,
                KeyEvent.KEYCODE_UNKNOWN, 0, 0, 1, 14, 0, InputDevice.SOURCE_KEYBOARD);
        assertEquals(0x08, KeyMap.windowsCode(unknownBackspaceDown));
        assertTrue(keyboard.down(unknownBackspaceDown, true, true, true, code -> true));
        assertTrue(keyboard.up(unknownBackspaceUp));
        assertEquals(java.util.Arrays.asList("8:down", "8:up"), events);

        events.clear();
        KeyEvent repeatWithoutPriorDown = new KeyEvent(0, 0, KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_DEL, 1, 0, 2, 14, 0, InputDevice.SOURCE_KEYBOARD);
        assertTrue(keyboard.down(repeatWithoutPriorDown, true, true, true, code -> true));
        assertEquals(java.util.Collections.singletonList("8:down"), events);
        keyboard.releaseAll();

        events.clear();
        @SuppressWarnings("deprecation")
        KeyEvent multiChars = new KeyEvent(0, "abc", 1, 0);
        assertTrue(keyboard.multiple(multiChars, true, true, true, code -> true));
        assertEquals(java.util.Collections.singletonList("abc"), commits);

        @SuppressWarnings("deprecation")
        KeyEvent multiBackspace = new KeyEvent(0, 0, KeyEvent.ACTION_MULTIPLE,
                KeyEvent.KEYCODE_DEL, 2, 0, 1, 14, 0, InputDevice.SOURCE_KEYBOARD);
        assertTrue(keyboard.multiple(multiBackspace, true, true, true, code -> true));
        assertEquals(java.util.Arrays.asList("8:down", "8:up", "8:down", "8:up"), events);

        KeyEvent escBack = new KeyEvent(0, 0, KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_BACK, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 1, 0, InputDevice.SOURCE_KEYBOARD);
        assertTrue(RemotePhysicalKeyboard.isEscBack(escBack));
    }

    @Test public void lockScreenPasswordsAllowSpacesAndPreserveWhitespace() {
        assertTrue(RecentConnections.validUnlockPassword("pass word", false));
        assertTrue(RecentConnections.validUnlockPassword(" leading", false));
        assertTrue(RecentConnections.validUnlockPassword("trailing ", false));
        assertTrue(RecentConnections.validUnlockPassword("   ", false));
        assertFalse(RecentConnections.validUnlockPassword("", false));
        assertTrue(RecentConnections.validUnlockPassword("", true));
        assertFalse(RecentConnections.validUnlockPassword(" ", true));
        assertTrue(RecentConnections.validFillPassword(" password with spaces "));
        assertFalse(RecentConnections.validFillPassword("password\n"));
        assertFalse(RecentConnections.validFillPassword("password\t"));
    }

    @Test public void credentialsRemainEncryptedAndServerScoped() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        SecretStore store = new SecretStore(context);
        String scope = "instrumentation.invalid:9099";
        try {
            store.put(scope, "test-id@temporary-test-password");
            assertEquals("test-id@temporary-test-password", store.get(scope));
            assertEquals("", store.get("instrumentation.invalid:9100"));
            String persisted = context.getSharedPreferences("identities", Context.MODE_PRIVATE).getString(scope, "");
            assertFalse(persisted.contains("temporary-test-password"));
        } finally {
            context.getSharedPreferences("identities", Context.MODE_PRIVATE).edit().remove(scope).commit();
        }
    }

    @Test public void nativePeerCanStartAndCancelRepeatedly() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Field workerField = NativeSession.class.getDeclaredField("RTC"); workerField.setAccessible(true);
        ExecutorService worker = (ExecutorService) workerField.get(null);
        Field handleField = NativeSession.class.getDeclaredField("handle"); handleField.setAccessible(true);
        NativeSession.Listener listener = new NativeSession.Listener() {
            public void status(String value) { }
            public void connected() { fail("Loopback port 1 must not establish a session"); }
            public void ended(String reason) { }
            public void data(JSONObject data) { }
            public void videoSize(int width, int height) { }
            public void clipboard(String value) { }
            public void statistics(RemoteNetworkStatistics.Snapshot value) { }
        };
        for (int i = 0; i < 3; i++) {
            NativeSession session = new NativeSession(context, "127.0.0.1", 1, "invalid", "test", listener);
            session.start();
            assertTrue(worker.submit(() -> handleField.getLong(session)).get(15, TimeUnit.SECONDS) != 0);
            session.surface(null);
            session.close(); session.close();
            assertEquals(0L, (long) worker.submit(() -> handleField.getLong(session)).get(15, TimeUnit.SECONDS));
        }
    }

    @Test public void windowsInteractiveStageTreatsSecureDesktopAsLocked(){
        // The secure desktop hides the host desktop like the lock screen does,
        // so the unlock controls have to stay available there.
        assertTrue(WindowsInteractiveStage.isLocked(WindowsInteractiveStage.LOCK_SCREEN));
        assertTrue(WindowsInteractiveStage.isLocked(WindowsInteractiveStage.CREDENTIAL_UI));
        assertTrue(WindowsInteractiveStage.isLocked(WindowsInteractiveStage.SECURE_DESKTOP));
        assertFalse(WindowsInteractiveStage.isLocked(WindowsInteractiveStage.USER_DESKTOP));
        assertFalse(WindowsInteractiveStage.isLocked(""));
        assertTrue(WindowsInteractiveStage.isUnlocked(WindowsInteractiveStage.USER_DESKTOP));
        assertFalse(WindowsInteractiveStage.isUnlocked(WindowsInteractiveStage.SECURE_DESKTOP));
        assertTrue(WindowsInteractiveStage.isCredentialPrompt(WindowsInteractiveStage.CREDENTIAL_UI));
        assertFalse(WindowsInteractiveStage.isCredentialPrompt(WindowsInteractiveStage.SECURE_DESKTOP));
        assertFalse(WindowsInteractiveStage.isDesktopVisible(WindowsInteractiveStage.LOCK_SCREEN));
        assertFalse(WindowsInteractiveStage.isDesktopVisible(WindowsInteractiveStage.CREDENTIAL_UI));
        assertFalse(WindowsInteractiveStage.isDesktopVisible(WindowsInteractiveStage.SECURE_DESKTOP));
        assertTrue(WindowsInteractiveStage.isDesktopVisible(WindowsInteractiveStage.USER_DESKTOP));
        assertFalse(WindowsInteractiveStage.isDesktopVisible(null));
        assertFalse(WindowsInteractiveStage.isDesktopVisible(""));
        assertFalse(WindowsInteractiveStage.isDesktopVisible("unknown-stage"));
    }

    @Test public void remotePrivacyScreenTreatsUnknownStageAsUnavailable(){
        RemotePrivacyScreen privacy = new RemotePrivacyScreen();
        assertFalse(privacy.desktopAvailable);
        privacy.setInteractiveStage(WindowsInteractiveStage.LOCK_SCREEN);
        assertFalse(privacy.desktopAvailable);
        privacy.setInteractiveStage(WindowsInteractiveStage.USER_DESKTOP);
        assertTrue(privacy.desktopAvailable);
        privacy.setInteractiveStage("unknown-stage");
        assertFalse(privacy.desktopAvailable);
    }

}
