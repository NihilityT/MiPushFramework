package com.xiaomi.push.sdk;

import static com.xiaomi.push.sdk.NotificationClickHandoffPolicy.Action.FINISH;
import static com.xiaomi.push.sdk.NotificationClickHandoffPolicy.Action.START_FALLBACK;
import static com.xiaomi.push.sdk.NotificationClickHandoffPolicy.Action.WAIT_FOR_TARGET;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class NotificationClickHandoffPolicyTest {
    @Test
    public void coldStartPausesBeforeDeadlineAndStopsAfterItWithoutLaunchingAgain() {
        assertEquals(WAIT_FOR_TARGET, probe(false, 0L, true));
        // Device reproduction: QQ's SDK starts its bridge at ~1.6s, pausing
        // XMSF; the opaque target only stops XMSF after the old 2s deadline.
        // No cross-app task visibility is available on the replacement APK.
        assertEquals(WAIT_FOR_TARGET, probe(false, 1_592L, false));
        assertEquals(WAIT_FOR_TARGET, probe(false, 2_022L, false));
        assertEquals(FINISH, probe(true, 2_222L, false));
    }

    @Test
    public void acceptedDeliveryThatNeverNavigatesStillFallsBackAtTwoSeconds() {
        assertEquals(WAIT_FOR_TARGET, probe(false, 1_999L, true));
        assertEquals(START_FALLBACK, probe(false, 2_000L, true));
    }

    @Test
    public void transparentTargetWithoutStopHasBoundedWaitAndNoLauncher() {
        assertEquals(WAIT_FOR_TARGET, probe(false, 2_999L, false));
        assertEquals(FINISH, probe(false, 3_000L, false));
        assertEquals(FINISH, probe(false, 10_000L, false));
    }

    @Test
    public void temporaryFocusLossDoesNotCountAsSuccessfulNavigation() {
        assertEquals(WAIT_FOR_TARGET, probe(false, 2_010L, false));
        // A dismissed dialog or a failed transparent SDK bridge returns UI
        // ownership to XMSF, so the missing-navigation fallback remains usable.
        assertEquals(START_FALLBACK, probe(false, 2_400L, true));
    }

    @Test
    public void leavingHandoffOrConfirmingTargetNeverStartsAnotherActivity() {
        assertEquals(FINISH, probe(true, 500L, false));
        assertEquals(FINISH, probe(true, 2_500L, true));
    }

    @Test
    public void keyguardDuringTransitionFinishesWithoutLaunching() {
        assertEquals(FINISH, NotificationClickHandoffPolicy.afterNavigationProbe(
                false, 2_000L, false, false));
    }

    private static NotificationClickHandoffPolicy.Action probe(
            boolean complete, long elapsedMillis, boolean foreground) {
        return NotificationClickHandoffPolicy.afterNavigationProbe(
                complete, elapsedMillis, true, foreground);
    }
}
