package com.connect_screen.mirror.job;

import java.util.HashSet;
import java.util.Set;

/** Resource owners, not user preferences, determine whether session hooks may run. */
final class ProjectionSessionState {
    private final Set<Object> owners = new HashSet<>();

    synchronized void start(Object token) {
        owners.add(token);
    }

    synchronized boolean stop(Object token) {
        owners.remove(token);
        return !owners.isEmpty();
    }

    synchronized boolean isActive() {
        return !owners.isEmpty();
    }
}
