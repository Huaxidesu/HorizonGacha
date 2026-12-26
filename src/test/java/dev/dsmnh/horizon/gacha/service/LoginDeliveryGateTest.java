package dev.dsmnh.horizon.gacha.service;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.junit.Test;

/** 登录后的离线补发等待窗口：必须完整等待十秒，不同玩家与重新登录互不影响。 */
public final class LoginDeliveryGateTest {
    private static final long MS = TimeUnit.MILLISECONDS.toNanos(1L);
    private final UUID alice = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private final UUID bob = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Test
    public void defaultDelayIsTenSeconds() {
        assertEquals(10_000L, LoginDeliveryGate.DEFAULT_DELAY_MILLIS);
    }

    @Test
    public void newLoginWaitsFullTenSeconds() {
        LoginDeliveryGate gate = new LoginDeliveryGate();
        gate.beginLogin(alice, 5_000L * MS);
        assertFalse(gate.isReady(alice, 5_000L * MS));
        assertFalse(gate.isReady(alice, 14_999L * MS));
        assertFalse(gate.isReady(alice, 15_000L * MS - 1L));
        assertTrue(gate.isReady(alice, 15_000L * MS));
        assertTrue(gate.isReady(alice, 15_001L * MS));
    }

    @Test
    public void playersAreIndependentAndUnregisteredOnlinePlayersStayReady() {
        LoginDeliveryGate gate = new LoginDeliveryGate();
        gate.beginLogin(alice, 0L);
        assertTrue(gate.isReady(bob, 0L));
        gate.beginLogin(bob, 5_000L * MS);
        assertTrue(gate.isReady(alice, 10_000L * MS));
        assertFalse(gate.isReady(bob, 10_000L * MS));
    }

    @Test
    public void reloginStartsANewWindow() {
        LoginDeliveryGate gate = new LoginDeliveryGate();
        gate.beginLogin(alice, 0L);
        gate.endSession(alice);
        gate.beginLogin(alice, 8_000L * MS);
        assertFalse(gate.isReady(alice, 10_000L * MS));
        assertFalse(gate.isReady(alice, 17_999L * MS));
        assertTrue(gate.isReady(alice, 18_000L * MS));
    }

    @Test
    public void logoutClearsThePendingWindow() {
        LoginDeliveryGate gate = new LoginDeliveryGate();
        gate.beginLogin(alice, 0L);
        gate.endSession(alice);
        assertTrue(gate.isReady(alice, 1L));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsNegativeDelay() {
        new LoginDeliveryGate(-1L);
    }

    private static void assertEquals(long expected, long actual) {
        org.junit.Assert.assertEquals(expected, actual);
    }
}