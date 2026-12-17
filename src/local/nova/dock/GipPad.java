package local.nova.dock;

import android.view.InputDevice;

/** Native uinput controller used by the wired USB rumble bridge. */
final class GipPad {
    private static final String NAME = "Nova Dock 8BitDo";
    private static final int PRODUCT = 0x64fc;
    static final boolean AVAILABLE = load();

    private GipPad() { }

    private static boolean load() {
        try {
            System.loadLibrary("nova_gip");
            return true;
        } catch (UnsatisfiedLinkError unavailable) {
            return false;
        }
    }

    static boolean matches(InputDevice device) {
        return AVAILABLE && device != null && device.getVendorId() == 0
                && device.getProductId() == PRODUCT && NAME.equals(device.getName());
    }

    static InputDevice active() {
        if (!AVAILABLE) return null;
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice device = InputDevice.getDevice(id);
            if (matches(device) && device.isEnabled()) return device;
        }
        return null;
    }

    static native long open();
    static native int update(long pad, int buttons, int lx, int ly, int rx, int ry, int lt, int rt);
    static native int motors(long pad);
    static native void close(long pad);
}
