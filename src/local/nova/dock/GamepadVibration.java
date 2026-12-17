package local.nova.dock;

import android.app.Activity;
import android.os.Build;
import android.os.CombinedVibration;
import android.os.Handler;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.widget.Toast;
import java.util.function.BooleanSupplier;

/** The two upper/left face buttons can swap X/Y, so only their unordered pair matters. */
final class GamepadVibration {
    private static final long HOLD_MS=800;
    private static final long[] SIGNAL={70,120,110,320,110,120};
    private final Activity owner;
    private final Handler main;
    private final BooleanSupplier tileFocused;
    private final VibrationChord chord=new VibrationChord();
    private final Runnable held=this::onHeld;

    GamepadVibration(Activity owner,Handler main,BooleanSupplier tileFocused) {
        this.owner=owner;
        this.main=main;
        this.tileFocused=tileFocused;
    }

    boolean key(KeyEvent event) {
        int index;
        if (event.getKeyCode()==KeyEvent.KEYCODE_BUTTON_X) index=0;
        else if (event.getKeyCode()==KeyEvent.KEYCODE_BUTTON_Y) index=1;
        else return false;
        InputDevice device=event.getDevice();
        if (!event.isFromSource(InputDevice.SOURCE_GAMEPAD)
            && (device==null || !device.supportsSource(InputDevice.SOURCE_GAMEPAD))) return false;
        if (!available()) { reset(); return true; }
        int source=event.getDeviceId();
        if (!chord.accepts(source)) {
            if (InputDevice.getDevice(chord.deviceId())!=null) return true;
            reset();
        }
        if (event.isCanceled()) { reset(); return true; }
        if (event.getAction()==KeyEvent.ACTION_DOWN && event.getRepeatCount()==0) {
            if (chord.press(index,source,event.getEventTime())) main.postDelayed(held,HOLD_MS);
        } else if (event.getAction()==KeyEvent.ACTION_UP && chord.release(index,source,event.getEventTime())) {
            main.removeCallbacks(held);
        }
        return true;
    }

    void reset() {
        main.removeCallbacks(held);
        chord.reset();
    }

    private void onHeld() {
        if (!available() || !chord.fire()) return;
        int deviceId=chord.deviceId();
        InputDevice device=InputDevice.getDevice(deviceId);
        if (deviceId>=0 && (device==null || !device.isEnabled())) { reset(); return; }
        pulse(device);
    }

    boolean available() {
        ViewSnapshot snapshot=DockService.snapshot();
        return owner.hasWindowFocus() && tileFocused.getAsBoolean() && UiPolicy.editable(owner)
            && snapshot!=null && snapshot.supported;
    }

    void testDevice() {
        if (available()) pulse(GipPad.active());
    }

    private void pulse(InputDevice controller) {
        VibrationEffect effect=VibrationEffect.createWaveform(SIGNAL,-1);
        // A normal media vibration goes through the same user settings as app/game feedback.
        if (Build.VERSION.SDK_INT>=33) {
            VibratorManager system=owner.getSystemService(VibratorManager.class);
            if (system!=null && system.getVibratorIds().length>0) {
                system.vibrate(CombinedVibration.createParallel(effect),VibrationAttributes.createForUsage(VibrationAttributes.USAGE_MEDIA));
            }
        } else {
            Vibrator system=owner.getSystemService(Vibrator.class);
            if (system!=null && system.hasVibrator()) system.vibrate(effect);
        }
        // Nova marks its emulated Xbox/Retro controller as external with this vendor/product pair.
        if (controller==null || (!controller.isExternal() && !GipPad.matches(controller)) || internalNovaPad(controller)) return;
        if (Build.VERSION.SDK_INT>=31) {
            VibratorManager pad=controller.getVibratorManager();
            if (pad.getVibratorIds().length>0) {
                pad.vibrate(CombinedVibration.createParallel(effect));
                return;
            }
        } else {
            Vibrator pad=controller.getVibrator();
            if (pad.hasVibrator()) {
                pad.vibrate(effect);
                return;
            }
        }
        Toast.makeText(owner,R.string.vibration_pad_unavailable,Toast.LENGTH_SHORT).show();
    }

    private static boolean internalNovaPad(InputDevice device) {
        return device.getVendorId()==0x2022 && device.getProductId()==0x3002;
    }
}
