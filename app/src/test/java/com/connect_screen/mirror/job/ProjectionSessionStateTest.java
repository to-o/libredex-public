package com.connect_screen.mirror.job;

import org.junit.Test;
import static org.junit.Assert.*;

public class ProjectionSessionStateTest {
    @Test public void stoppingOneOutputKeepsTheOtherSessionActive() {
        ProjectionSessionState sessions = new ProjectionSessionState();
        Object dp = new Object();
        sessions.start(dp);
        sessions.start(42L);
        assertTrue(sessions.stop(dp));
        assertTrue(sessions.isActive());
        assertFalse(sessions.stop(42L));
        assertFalse(sessions.isActive());
    }

    @Test public void duplicateStartAndUnknownStopCannotLoseAnOwner() {
        ProjectionSessionState sessions = new ProjectionSessionState();
        sessions.start(42L);
        sessions.start(42L);
        assertTrue(sessions.stop(41L));
        assertFalse(sessions.stop(42L));
        assertFalse(sessions.stop(42L));
    }
}
