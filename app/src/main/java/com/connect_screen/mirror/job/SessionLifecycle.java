package com.connect_screen.mirror.job;

import android.content.Context;

/**
 * Shared projection-session side effects. Every transport starts/stops through
 * this class so screen keepalive, session marker and aspect-ratio restore stay
 * in one place.
 */
public final class SessionLifecycle {
    private static final ProjectionSessionState SESSIONS = new ProjectionSessionState();

    private SessionLifecycle() {
    }

    public static synchronized void start(Context context, Object token) {
        SESSIONS.start(token);
        ScreenKeepalive.applyPreventAutoLock(context);
        ScreenKeepalive.scheduleAutoScreenOff(context, token);
        ScreenSession.setActive(true);
        ScreenKeepalive.setKeepScreenOn(true);
    }

    public static synchronized void stop(Context context, Object token) {
        ScreenKeepalive.cancelAutoScreenOff(token);
        if (SESSIONS.stop(token)) {
            return;
        }
        ScreenKeepalive.restorePreventAutoLock(context);
        ScreenSession.setActive(false);
        ScreenKeepalive.setKeepScreenOn(false);
        CreateVirtualDisplay.restoreAspectRatio();
    }

    public static boolean isActive() {
        return SESSIONS.isActive();
    }
}
