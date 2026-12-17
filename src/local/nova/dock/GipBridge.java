package local.nova.dock;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.util.Map;
import java.util.UUID;

/** Main-thread owner of the optional USB bridge, limited to a single dock session. */
final class GipBridge implements AutoCloseable {
    private static final String USB_PERMISSION = "local.nova.dock.GIP_USB_PERMISSION";
    private static final String REQUEST_TOKEN = "request_token";
    private static final String PREFERENCE = "usb_rumble_test";
    private static final String REMEMBER_ACCESS = "usb_rumble_remember_access";

    enum Access {
        INACTIVE(R.string.usb_access_docked_only),
        DISCONNECTED(R.string.usb_access_disconnected),
        NEEDS_PERMISSION(R.string.usb_access_needed),
        REQUESTING(R.string.usb_access_requesting),
        DENIED(R.string.usb_access_denied),
        REQUEST_FAILED(R.string.usb_access_request_failed),
        GRANTED(R.string.usb_access_granted),
        CONNECTION_FAILED(R.string.usb_rumble_connection_failed);

        final int label;
        Access(int label) { this.label = label; }
        boolean canRequest() { return this == NEEDS_PERMISSION || this == DENIED || this == REQUEST_FAILED; }
    }

    private final Context context;
    private final UsbManager usb;
    private final Runnable changed;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean active, closed;
    private String promptedDevice, failedDevice, requestToken;
    private PendingIntent pendingPermission;
    private Access access = Access.INACTIVE, permissionResult = Access.DENIED;
    private GipUsbSession session;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (USB_PERMISSION.equals(action)) {
                if (requestToken == null || !requestToken.equals(intent.getStringExtra(REQUEST_TOKEN))) return;
                UsbDevice device = usb.getDeviceList().get(promptedDevice);
                clearPendingPermission();
                permissionResult = Access.DENIED;
                boolean granted = device != null && usb.hasPermission(device);
                Log.i(GipUsbSession.TAG, granted ? "USB access granted" : "USB access declined or device disconnected");
            } else if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)) {
                UsbDevice unplugged = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                if (unplugged != null) {
                    String name = unplugged.getDeviceName();
                    if (name.equals(promptedDevice)) forgetPrompt();
                    if (name.equals(failedDevice)) failedDevice = null;
                    if (session != null && name.equals(session.target.device.getDeviceName())) session.stop();
                }
            }
            reconcile(false);
        }
    };

    GipBridge(Context owner, Runnable changed) {
        context = owner.getApplicationContext();
        this.changed = changed;
        usb = context.getSystemService(UsbManager.class);
        if (enabled(context) && rememberAccess(context)) setAttachmentHandler(context, true);
        IntentFilter filter = new IntentFilter(USB_PERMISSION);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        else context.registerReceiver(receiver, filter);
    }

    static boolean enabled(Context context) {
        return GipPad.AVAILABLE && Store.prefs(context).getBoolean(PREFERENCE, true);
    }

    static void enable(Context context, boolean enabled) {
        setAttachmentHandler(context,enabled && rememberAccess(context));
        Store.prefs(context).edit().putBoolean(PREFERENCE, enabled).apply();
    }

    static boolean rememberAccess(Context context) {
        return GipPad.AVAILABLE && Store.prefs(context).getBoolean(REMEMBER_ACCESS, false);
    }

    static void rememberAccess(Context context, boolean remember) {
        setAttachmentHandler(context,remember && enabled(context));
        Store.prefs(context).edit().putBoolean(REMEMBER_ACCESS, remember).apply();
    }

    private static void setAttachmentHandler(Context context, boolean enabled) {
        if (!GipPad.AVAILABLE) return;
        ComponentName component = new ComponentName(context,GipAttachActivity.class);
        PackageManager manager = context.getPackageManager();
        int state = enabled ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DEFAULT;
        if (manager.getComponentEnabledSetting(component) != state) {
            manager.setComponentEnabledSetting(component,state,PackageManager.DONT_KILL_APP);
        }
    }

    void setActive(boolean enabled) {
        if (closed || active == enabled) return;
        active = enabled;
        if (!active) {
            failedDevice = null;
            if (session != null) session.stop();
            setAccess(Access.INACTIVE);
        } else reconcile(false);
    }

    Access access() { return access; }

    void requestAccess() {
        if (access.canRequest()) reconcile(true);
    }

    void recheck() { reconcile(false); }

    private void setAccess(Access next) {
        if (access == next) return;
        access = next;
        changed.run();
    }

    private void reconcile(boolean retryPermission) {
        if (!active || closed || usb == null) return;
        Map<String, UsbDevice> devices = usb.getDeviceList();
        if (promptedDevice != null && !devices.containsKey(promptedDevice)) forgetPrompt();
        if (session != null) {
            if (!devices.containsKey(session.target.device.getDeviceName())) session.stop();
            return;
        }

        GipUsbSession.Target target = promptedDevice == null ? null : GipUsbSession.Target.find(devices.get(promptedDevice));
        if (target == null) {
            for (UsbDevice device : devices.values()) {
                target = GipUsbSession.Target.find(device);
                if (target != null) break;
            }
        }
        if (target == null) {
            failedDevice = null;
            setAccess(Access.DISCONNECTED);
            return;
        }

        String name = target.device.getDeviceName();
        if (name.equals(failedDevice)) {
            setAccess(Access.CONNECTION_FAILED);
            return;
        }
        if (!usb.hasPermission(target.device)) {
            if (pendingPermission != null) setAccess(Access.REQUESTING);
            else if (retryPermission || (!name.equals(promptedDevice) && !rememberAccess(context))) requestPermission(target.device);
            else setAccess(name.equals(promptedDevice) ? permissionResult : Access.NEEDS_PERMISSION);
            return;
        }

        session = new GipUsbSession(usb, target, finished -> main.post(() -> ended(finished)));
        setAccess(Access.GRANTED);
        session.start();
    }

    private void requestPermission(UsbDevice device) {
        promptedDevice = device.getDeviceName();
        requestToken = UUID.randomUUID().toString();
        Intent result = new Intent(USB_PERMISSION).setPackage(context.getPackageName()).putExtra(REQUEST_TOKEN, requestToken);
        try {
            pendingPermission = PendingIntent.getBroadcast(context, 0, result,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_ONE_SHOT | PendingIntent.FLAG_CANCEL_CURRENT);
            setAccess(Access.REQUESTING);
            Log.i(GipUsbSession.TAG, "Requesting USB access for Ultimate Wired for Xbox");
            usb.requestPermission(device, pendingPermission);
        } catch (RuntimeException error) {
            clearPendingPermission();
            permissionResult = Access.REQUEST_FAILED;
            setAccess(permissionResult);
            Log.w(GipUsbSession.TAG, "USB permission request failed", error);
        }
    }

    private void clearPendingPermission() {
        if (pendingPermission != null) pendingPermission.cancel();
        pendingPermission = null;
        requestToken = null;
    }

    private void forgetPrompt() {
        clearPendingPermission();
        promptedDevice = null;
    }

    private void ended(GipUsbSession finished) {
        if (session != finished) return;
        session = null;
        if (!finished.wasStopped()) failedDevice = finished.target.device.getDeviceName();
        reconcile(false);
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        clearPendingPermission();
        context.unregisterReceiver(receiver);
        if (session != null) session.stop();
    }
}
