package com.dex.lspmirror;

import android.os.SystemProperties;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Set;
import de.robv.android.xposed.XC_MethodHook;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.*;

/** Exercise the actual hook gates, including properties left by previous sessions. */
public class InactiveSessionHookTest {
    @Before public void reset() throws Exception {
        SystemProperties.clear();
        ownedDisplays().clear();
        cleanup().observe(-1);
    }

    @After public void cleanUp() throws Exception { reset(); }

    @Test public void preferencesAndDockPresenceDoNotAuthorizeSystemHooks() throws Exception {
        SystemProperties.set("persist.dex.lspmirror.prevent_sleep", "1");
        SystemProperties.set("persist.dex.lspmirror.fake_screen", "1");
        SystemProperties.set("persist.dex.lspmirror.dp_display_id", "6");
        SystemProperties.set("sys.boot_completed", "1");
        assertFalse((Boolean) invoke("managedSessionEnabled"));
        assertFalse((Boolean) invoke("preventSleepEnabled"));
        assertEquals(-1, invoke("configuredDpDisplayId"));
    }

    @Test public void dpStartupIsAllowedBeforeTheSharedSessionMarkerIsCommitted() throws Exception {
        SystemProperties.set("dex.lspmirror.dp_session_active", "1");
        SystemProperties.set("persist.dex.lspmirror.dp_display_id", "6");
        assertTrue((Boolean) invoke("managedSessionEnabled"));
        assertEquals(6, invoke("configuredDpDisplayId"));
    }

    @Test public void endedSessionCannotActivateHooksThroughStaleDisplayIds() throws Exception {
        ownedDisplays().add(6);
        SystemProperties.set("dex.lspmirror.session_active", "1");
        assertTrue((Boolean) invoke("isActiveDexDisplay", 6));
        SystemProperties.set("dex.lspmirror.session_active", "0");
        assertFalse((Boolean) invoke("managedSessionEnabled"));
        assertFalse((Boolean) invoke("isActiveDexDisplay", 6));
    }

    @Test public void layerRedirectionEndsWithTheRetirementRequest() throws Exception {
        setField("dpMirrorGuardArmed", true);
        setField("dpExternalStackId", 6);
        XC_MethodHook.MethodHookParam param = new XC_MethodHook.MethodHookParam();
        param.args = new Object[]{null, 6};
        redirect(param);
        assertEquals(6, param.args[1]);
        cleanup().observe(6);
        DpDisplayCleanupState.Request request = cleanup().observe(-1);
        redirect(param);
        assertEquals(0, param.args[1]);
        cleanup().finish(request);
        param.args[1] = 6;
        redirect(param);
        assertEquals(6, param.args[1]);
    }

    @Test public void newSessionResetsThePowerToggleAfterDirectWakeRecovery() throws Exception {
        assertEquals(0, invoke("nextFakeScreenPowerMode", "session-one"));
        // Model a successful off press: the next press in this session wakes.
        setField("fakeScreenPowerMode", 2);
        assertEquals(2, invoke("nextFakeScreenPowerMode", "session-one"));
        // Teardown wakes directly instead of pressing the power key. A new
        // session must still start with off, rather than reusing the old toggle.
        assertEquals(0, invoke("nextFakeScreenPowerMode", "session-two"));
    }

    private static Object invoke(String name, Object... args) throws Exception {
        Class<?>[] types = args.length == 0 ? new Class<?>[0]
                : new Class<?>[]{args[0] instanceof Integer ? int.class : String.class};
        Method method = DexLayerStackHook.class.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(null, args);
    }

    private static void redirect(XC_MethodHook.MethodHookParam param) throws Exception {
        Method method = DexLayerStackHook.class.getDeclaredMethod("forcePhoneMirrorLayerStack",
                android.os.IBinder.class, XC_MethodHook.MethodHookParam.class);
        method.setAccessible(true);
        method.invoke(null, null, param);
    }

    @SuppressWarnings("unchecked")
    private static Set<Integer> ownedDisplays() throws Exception {
        Field field = DexLayerStackHook.class.getDeclaredField("DEX_FLAG_DISPLAY_IDS");
        field.setAccessible(true);
        return (Set<Integer>) field.get(null);
    }

    private static DpDisplayCleanupState cleanup() throws Exception {
        Field field = DexLayerStackHook.class.getDeclaredField("DP_CLEANUP_STATE");
        field.setAccessible(true);
        return (DpDisplayCleanupState) field.get(null);
    }

    private static void setField(String name, Object value) throws Exception {
        Field field = DexLayerStackHook.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(null, value);
    }
}
