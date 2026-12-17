package local.nova.dock;

import android.app.Activity;
import android.hardware.usb.UsbManager;
import android.os.Bundle;

/** Android starts this after granting a saved USB attachment preference. */
public final class GipAttachActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(getIntent().getAction()) && GipBridge.rememberAccess(this)) {
            DockService.recheckUsbRumble();
        }
        finish();
    }
}
