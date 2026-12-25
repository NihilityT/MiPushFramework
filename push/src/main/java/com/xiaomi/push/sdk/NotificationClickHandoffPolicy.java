package com.xiaomi.push.sdk;

/**
 * Pure decision policy for notification click hand-off.
 *
 * <p>Private target Activities cannot be started by XMSF, but opening the
 * target launcher before handing the payload to its SDK creates a visible
 * launcher-to-deep-link task gap. The policy therefore gives the target SDK
 * the original user-initiated click first and uses an exported route or the
 * launcher only when delivery is rejected or produces no visible UI.</p>
 */
public final class NotificationClickHandoffPolicy {
    private static final long NAVIGATION_TIMEOUT_MS = 2_000L;
    private static final long TRANSITION_TIMEOUT_MS = 3_000L;

    public enum Action {
        DISPATCH_SDK_FIRST,
        START_DIRECT_TARGET,
        WAIT_FOR_TARGET,
        START_FALLBACK,
        FINISH
    }

    private NotificationClickHandoffPolicy() {
    }

    public static Action initialAction(
            boolean sdkFirst, boolean targetActivityPrivate) {
        return sdkFirst || targetActivityPrivate
                ? Action.DISPATCH_SDK_FIRST
                : Action.START_DIRECT_TARGET;
    }

    public static Action afterSdkDispatch(boolean accepted, boolean targetVisible) {
        if (!accepted) {
            return Action.START_FALLBACK;
        }
        return targetVisible ? Action.FINISH : Action.WAIT_FOR_TARGET;
    }

    public static Action afterNavigationProbe(
            boolean handoffComplete, long elapsedMillis,
            boolean userPresent, boolean handoffForeground) {
        if (handoffComplete) {
            return Action.FINISH;
        }
        if (elapsedMillis < NAVIGATION_TIMEOUT_MS) {
            return Action.WAIT_FOR_TARGET;
        }
        if (!userPresent) {
            return Action.FINISH;
        }
        // A cold target can pause the trampoline before its first opaque
        // window stops it. Launching the app root during that transition
        // competes with the SDK's deep link. Pause/focus loss is not proof of
        // success (a dialog or the notification shade can also cause it), so
        // allow a bounded transition and only launch while we own the UI.
        if (handoffForeground) {
            return Action.START_FALLBACK;
        }
        return elapsedMillis < TRANSITION_TIMEOUT_MS
                ? Action.WAIT_FOR_TARGET : Action.FINISH;
    }
}
