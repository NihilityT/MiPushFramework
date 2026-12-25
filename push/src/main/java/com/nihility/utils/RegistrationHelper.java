package com.nihility.utils;

import android.content.Context;
import android.content.Intent;
import android.util.Log;

import androidx.annotation.NonNull;

import com.nihility.XMPushUtils;
import com.topjohnwu.superuser.Shell;
import com.xiaomi.push.sdk.MyPushMessageHandler;
import com.xiaomi.push.service.PushConstants;
import com.xiaomi.xmpush.thrift.NotificationType;
import com.xiaomi.xmpush.thrift.PushMetaInfo;
import com.xiaomi.xmpush.thrift.Target;
import com.xiaomi.xmpush.thrift.XmPushActionContainer;
import com.xiaomi.xmpush.thrift.XmPushActionNotification;
import com.xiaomi.xmsf.BuildConfig;
import com.xiaomi.push.sdk.TargetSdkClickDispatcher;

import top.trumeet.common.utils.Utils;

public class RegistrationHelper {
    private static final String TAG = "RegistrationHelper";

    Context context;
    String packageName;

    public RegistrationHelper(Context context, String packageName) {
        Context applicationContext = context == null ? null : context.getApplicationContext();
        this.context = applicationContext == null ? context : applicationContext;
        this.packageName = packageName;
    }

    public static void tryForceRegister(String packageName) {
        if (BuildConfig.APPLICATION_ID.equals(packageName)) {
            return;
        }
        dispatchForceRegister(
                Utils.getApplication(),
                packageName,
                createForceRegisterMessage(packageName, registeredAppId(packageName)));
    }

    private static String registeredAppId(String packageName) {
        return Utils.getApplication()
                .getSharedPreferences("pref_registered_pkg_names", Context.MODE_PRIVATE)
                .getString(packageName, null);
    }

    private static void dispatchForceRegister(
            Context context,
            String packageName,
            XmPushActionContainer message) {
        byte[] msgBytes = XMPushUtils.packToBytes(message);
        // A PendingIntent preserves the user-initiated hand-off from the icon
        // click and lets the target SDK start its private handler service. This
        // is the same capability path used by notification-click delivery and
        // avoids Android rejecting a cross-package service start from a
        // background XMSF worker.
        TargetSdkClickDispatcher.DispatchResult pendingIntentResult =
                TargetSdkClickDispatcher.dispatchPayload(context, message, msgBytes);
        if (pendingIntentResult.isAccepted()) {
            Log.i(TAG, "force register pending-intent service dispatched for " + packageName);
            return;
        }
        // Match the platform delivery used by MiPushEventProcessor. The target
        // receiver starts its private MessageHandleService; marking this
        // package-scoped broadcast foreground keeps that second start within
        // Android's short-lived foreground-receiver allowance. A plain
        // application-context sendBroadcast is rejected on recent Android
        // builds as a background service start.
        Intent broadcastIntent = new Intent(PushConstants.MIPUSH_ACTION_NEW_MESSAGE)
                .setPackage(packageName)
                .putExtra(PushConstants.MIPUSH_EXTRA_PAYLOAD, msgBytes)
                .putExtra(PushConstants.MESSAGE_RECEIVE_TIME,
                        Long.toString(System.currentTimeMillis()))
                .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES
                        | Intent.FLAG_RECEIVER_FOREGROUND);
        context.sendBroadcast(broadcastIntent, null);
        Log.i(TAG, "force register foreground broadcast dispatched for " + packageName);
    }

    @NonNull
    public static XmPushActionContainer createForceRegisterMessage(String packageName) {
        return createForceRegisterMessage(packageName, null);
    }

    @NonNull
    private static XmPushActionContainer createForceRegisterMessage(
            String packageName,
            String appId) {
        String id = "fake_expired_" + packageName + "_" + System.currentTimeMillis();
        XmPushActionNotification regIdExpiredNotification = new XmPushActionNotification();
        regIdExpiredNotification.setType(NotificationType.RegIdExpired.value);
        regIdExpiredNotification.setId(id);
        // Match the server notification shape consumed by the target SDK. Newer
        // app SDKs reject a notification that does not identify its package and
        // target, even when the outer container already has those fields.
        regIdExpiredNotification.setPackageName(packageName);
        regIdExpiredNotification.setRequireAck(false);
        Target target = new Target();
        target.setChannelId(5L);
        target.setServer("xiaomi.com");
        String accountUuid = Utils.getApplication()
                .getSharedPreferences("mipush_account", Context.MODE_PRIVATE)
                .getString("uuid", "");
        int resourceSeparator = accountUuid.indexOf('/');
        if (resourceSeparator > 0 && resourceSeparator < accountUuid.length() - 1) {
            target.setUserId(accountUuid.substring(0, resourceSeparator));
            target.setResource(accountUuid.substring(resourceSeparator + 1));
        } else {
            target.setUserId("fakeid");
        }
        regIdExpiredNotification.setTarget(target);
        if (appId != null && !appId.isEmpty()) {
            regIdExpiredNotification.setAppId(appId);
        }
        PushMetaInfo metaInfo = new PushMetaInfo();
        metaInfo.setId(id);
        XmPushActionContainer regIdExpiredContainer = XMPushUtils.packToContainer(regIdExpiredNotification, packageName);
        regIdExpiredContainer.setMetaInfo(metaInfo);
        return regIdExpiredContainer;
    }

    public boolean removeMiPushXml() {
        Shell.Result result = Shell.cmd(String.format(
                // Older SDKs keep registration state in shared preferences. Keep
                // newer SDK Keva data intact: it also contains appId/appToken,
                // which the SDK needs in order to register again. The synthetic
                // RegIdExpired message below invalidates the active token.
                "rm -f" +
                        " /data/user/0/%s/shared_prefs/mipush*.xml" +
                        " /data_mirror/data_ce/null/0/%s/shared_prefs/mipush*.xml",
                packageName, packageName)
        ).exec();
        return result.isSuccess();
    }

    public void deleteRegistrationInfoAndRetryForceRegister() {
        // XMSF owns the global MiPush account. Its mipush_account.xml is not
        // per-application registration data and must never be deleted here.
        if (BuildConfig.APPLICATION_ID.equals(packageName)) {
            return;
        }
        // Root file deletion and the launch helper's foreground polling can block
        // for several seconds. Keep both off the Compose/UI thread so tapping the
        // application icon remains responsive.
        new Thread(() -> {
            boolean removed = removeMiPushXml();
            try {
                // A disabled package cannot receive the forced expiration broadcast.
                Shell.cmd("pm enable " + packageName).exec();
                XmPushActionContainer message = createForceRegisterMessage(
                        packageName, registeredAppId(packageName));
                try {
                    MyPushMessageHandler.launchApp(context, message);
                } catch (Throwable error) {
                    Log.w(TAG, "MiPush launch helper failed for " + packageName, error);
                }
                // The access-mode based launcher may be unavailable on a device. The
                // package launcher is a deterministic fallback for manual re-register.
                launchTargetApplication(context, packageName);
                dispatchForceRegister(context, packageName, message);
                Log.i(TAG, "force re-register dispatched for " + packageName
                        + ", registration data removed=" + removed);
            } catch (Throwable error) {
                Log.e(TAG, "force re-register failed for " + packageName, error);
            }
        }, "mipush-reregister-" + packageName).start();
    }

    private static void launchTargetApplication(Context context, String packageName) {
        try {
            Intent launchIntent = context.getPackageManager().getLaunchIntentForPackage(packageName);
            if (launchIntent == null) {
                Log.w(TAG, "no launcher activity for " + packageName);
                return;
            }
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            context.startActivity(launchIntent);
        } catch (Throwable error) {
            Log.w(TAG, "direct launch failed for " + packageName, error);
        }
    }
}
