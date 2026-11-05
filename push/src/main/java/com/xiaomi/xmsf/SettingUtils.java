package com.xiaomi.xmsf;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.nihility.Global;
import com.nihility.utils.RegistrationHelper;
import com.catchingnow.icebox.sdk_client.IceBox;
import com.nihility.InternalMessenger;
import com.xiaomi.push.service.PushConstants;
import com.xiaomi.push.service.PushServiceConstants;
import com.xiaomi.push.service.XMPushServiceMessenger;
import com.xiaomi.smack.ConnectionConfiguration;
import com.xiaomi.xmsf.push.notification.NotificationController;
import com.xiaomi.xmsf.utils.LogUtils;

import java.util.Date;
import java.util.concurrent.atomic.AtomicBoolean;

import top.trumeet.common.Constants;
import top.trumeet.common.utils.Utils;
import top.trumeet.mipush.provider.db.EventDb;
import top.trumeet.mipush.provider.entities.RegisteredApplication;
import top.trumeet.mipushframework.main.subpage.ApplicationPageOperation;

public class SettingUtils {
    public static final int requestIceBoxCode = 0x233;
    public static AtomicBoolean mClearingHistory = new AtomicBoolean(false);

    public static void requestIceBoxPermission(Activity activity) {
        ActivityCompat.requestPermissions(activity, new String[]{IceBox.SDK_PERMISSION}, requestIceBoxCode);
    }

    public static boolean iceBoxPermissionGranted(Context context) {
        return ContextCompat.checkSelfPermission(context, IceBox.SDK_PERMISSION) == PackageManager.PERMISSION_GRANTED;
    }

    public static void clearLog(Context context) {
        Toast.makeText(context, context.getString(R.string.settings_clear_log) + " " + context.getString(R.string.start), Toast.LENGTH_SHORT).show();
        LogUtils.clearLog(context);
        Toast.makeText(context, context.getString(R.string.settings_clear_log) + " " + context.getString(R.string.end), Toast.LENGTH_SHORT).show();
    }

    public static void clearHistory(Context context) {
        if (mClearingHistory.compareAndSet(false, true)) {
            new Thread(() -> {
                Utils.makeText(context, context.getString(R.string.settings_clear_history) + " " + context.getString(R.string.start), Toast.LENGTH_SHORT);
                EventDb.deleteHistory();
                Utils.makeText(context, context.getString(R.string.settings_clear_history) + " " + context.getString(R.string.end), Toast.LENGTH_SHORT);
                mClearingHistory.set(false);
            }).start();
        }
    }

    public static void startMiPushServiceAsForegroundService(Context context) {
        try (InternalMessenger messenger = new InternalMessenger(context)) {
            messenger.send(new Intent(XMPushServiceMessenger.IntentStartForeground));
        }
    }

    public static void notifyMockNotification(Context context) {
        String packageName = BuildConfig.APPLICATION_ID;
        if (!NotificationController.areNotificationsEnabled(context, packageName)) {
            Utils.makeText(context,
                    context.getString(R.string.settings_notification_permission_blocked),
                    Toast.LENGTH_LONG);
            return;
        }
        Date date = new Date();
        String title = context.getString(R.string.debug_test_title);
        String description = context.getString(R.string.debug_test_content) + date.toString();
        NotificationController.test(context, packageName, title, description);
    }

    public static void notifyMockFocusNotification(Context context) {
        String packageName = BuildConfig.APPLICATION_ID;
        if (!NotificationController.areNotificationsEnabled(context, packageName)) {
            Utils.makeText(context,
                    context.getString(R.string.settings_notification_permission_blocked),
                    Toast.LENGTH_LONG);
            return;
        }
        Date date = new Date();
        String title = context.getString(R.string.debug_test_focus_title);
        String description = context.getString(R.string.debug_test_focus_content) + date;
        NotificationController.testFocus(context, packageName, title, description);
    }

    public static boolean isIceBoxInstalled() {
        return Utils.isAppInstalled(IceBox.PACKAGE_NAME);
    }

    public static void tryForceRegisterAllApplications() {
        Context context = Utils.getApplication();
        Utils.makeText(context,
                context.getString(R.string.try_force_register_started),
                Toast.LENGTH_SHORT);
        new Thread(() -> {
            int sent = 0;
            try {
                ApplicationPageOperation.MiPushApplications miPushApplications =
                        ApplicationPageOperation.getMiPushApplications();
                for (RegisteredApplication registeredApplication : miPushApplications.res) {
                    String packageName = registeredApplication.getPackageName();
                    // XMSF owns the global MiPush account. Treating it as a client app
                    // would send a fake expiration event and can delete mipush_account.xml.
                    if (BuildConfig.APPLICATION_ID.equals(packageName)) {
                        continue;
                    }
                    RegistrationHelper.tryForceRegister(packageName);
                    sent++;
                }
            } catch (Throwable ignored) {
                // Keep the debug action usable when one vendor package or a manifest probe
                // fails. The toast still tells the user how many requests were dispatched.
            }
            final int requestCount = sent;
            Utils.makeText(context,
                    context.getString(R.string.try_force_register_sent, requestCount),
                    android.widget.Toast.LENGTH_SHORT);
        }, "mipush-force-register").start();
    }

    public static void sendXMPPReconnectRequest(Context context) {
        try (InternalMessenger messenger = new InternalMessenger(context)) {
            messenger.send(new Intent(PushConstants.ACTION_RESET_CONNECTION));
        }
    }

    public static void setXMPPServer(Context context, String newHost) {
        Global.ConfigCenter().setXMPPServer(context, newHost);
    }

    public static @NonNull String getXMPPServerHint() {
        return ConnectionConfiguration.getXmppServerHost() + ":" + PushServiceConstants.XMPP_SERVER_PORT;
    }

    public static String getXMPPServer(Context context) {
        return Global.ConfigCenter().getXMPPServer(context);
    }

    public static Uri getConfigurationDirectory(Context context) {
        return Global.ConfigCenter().getConfigurationDirectory(context);
    }

    public static void shareLogs(Context context) {
        context.startActivity(new Intent()
                .setComponent(new ComponentName(context, ShareLogActivity.class)));
    }

    public static @NonNull Uri saveConfigurationUri(Context context, Intent data) {
        Uri uri = data.getData();
        setConfigurationDirectory(context, uri);
        return uri;
    }

    public static void setConfigurationDirectory(Context context, Uri uri) {
        context.getContentResolver().takePersistableUriPermission(uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        Global.ConfigCenter().setConfigurationDirectory(context, uri);
        Global.ConfigCenter().loadConfigurations(context);
    }

}
