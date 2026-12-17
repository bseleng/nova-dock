package local.nova.dock;

import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.hardware.usb.UsbRequest;
import android.os.SystemClock;
import android.util.Log;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

/** Owns one wired 8BitDo while its input and rumble are routed through uinput. */
final class GipUsbSession implements Runnable {
    static final String TAG = "NovaDockGip";
    private static final Object USB_OWNERSHIP = new Object();
    private static final long USB_WAIT_MS = 12;
    private static final long OUTPUT_TIMEOUT_MS = 300;
    private static final long RUMBLE_REFRESH_MS = 160;

    static final class Target {
        final UsbDevice device;
        final UsbInterface controls;
        final UsbEndpoint input, output;

        private Target(UsbDevice device, UsbInterface controls, UsbEndpoint input, UsbEndpoint output) {
            this.device = device;
            this.controls = controls;
            this.input = input;
            this.output = output;
        }

        static Target find(UsbDevice device) {
            if (device.getVendorId() != 0x2dc8 || device.getProductId() != 0x2002) return null;
            for (int i = 0; i < device.getInterfaceCount(); i++) {
                UsbInterface controls = device.getInterface(i);
                if (controls.getId() != 0 || controls.getAlternateSetting() != 0
                        || controls.getInterfaceClass() != UsbConstants.USB_CLASS_VENDOR_SPEC
                        || controls.getInterfaceSubclass() != 0x47 || controls.getInterfaceProtocol() != 0xd0) continue;
                UsbEndpoint input = null, output = null;
                for (int j = 0; j < controls.getEndpointCount(); j++) {
                    UsbEndpoint endpoint = controls.getEndpoint(j);
                    if (endpoint.getType() != UsbConstants.USB_ENDPOINT_XFER_INT) continue;
                    if (endpoint.getDirection() == UsbConstants.USB_DIR_IN && endpoint.getMaxPacketSize() >= 18) input = endpoint;
                    if (endpoint.getDirection() == UsbConstants.USB_DIR_OUT && endpoint.getMaxPacketSize() >= GipProtocol.RUMBLE_PACKET) output = endpoint;
                }
                if (input != null && output != null) return new Target(device, controls, input, output);
            }
            return null;
        }
    }

    final Target target;
    private final UsbManager manager;
    private final Consumer<GipUsbSession> ended;
    private volatile boolean stopping;
    private final int[] state = new int[7], lastInput = new int[7];
    private final ByteBuffer input = ByteBuffer.allocateDirect(GipProtocol.MAX_PACKET);
    private final ByteBuffer output = ByteBuffer.allocateDirect(GipProtocol.MAX_PACKET);
    private int sequence, guideAck = -1, outputLength, lastMotors = -1;
    private int inputReports, rumbleChanges;
    private long outputQueuedAt, refreshAt;
    private boolean sentRumble;

    GipUsbSession(UsbManager manager, Target target, Consumer<GipUsbSession> ended) {
        this.manager = manager;
        this.target = target;
        this.ended = ended;
    }

    void start() { new Thread(this, "NovaDockGip").start(); }
    void stop() { stopping = true; }
    boolean wasStopped() { return stopping; }

    @Override public void run() {
        try {
            synchronized (USB_OWNERSHIP) { runSession(); }
        } finally { ended.accept(this); }
    }

    private void runSession() {
        UsbDeviceConnection connection = null;
        UsbRequest receive = new UsbRequest(), send = new UsbRequest();
        long pad = 0;
        boolean claimed = false;
        try {
            if (stopping) return;
            connection = manager.openDevice(target.device);
            if (connection == null) throw new IOException("USB open failed");
            // Only the data interface is taken over. The dock's USB/audio interfaces are untouched.
            claimed = connection.claimInterface(target.controls, true);
            if (!claimed) throw new IOException("GIP interface claim failed");
            if (stopping) return;
            pad = GipPad.open();
            if (pad == 0) throw new IOException("Virtual controller creation failed");
            if (!receive.initialize(connection, target.input) || !send.initialize(connection, target.output)) {
                throw new IOException("USB request initialization failed");
            }

            queue(receive, input);
            GipProtocol.power(output, 0);
            queueOutput(send);
            Log.i(TAG, "8BitDo 2dc8:2002 bridge started");
            transfer(connection, receive, send, pad);
        } catch (IOException | RuntimeException error) {
            if (!stopping) Log.w(TAG, error.getMessage(), error);
        } finally {
            try {
                if (sentRumble && connection != null) stopMotors(connection, send);
                closeRequest(receive);
                closeRequest(send);
            } finally {
                if (pad != 0) GipPad.close(pad);
                if (connection != null) {
                    try {
                        if (claimed) Log.i(TAG, "USB interface released=" + connection.releaseInterface(target.controls));
                    } catch (RuntimeException error) { Log.w(TAG, "USB release failed", error); }
                    finally { connection.close(); }
                }
                Log.i(TAG, "Bridge ended. Input reports=" + inputReports + ", rumble changes=" + rumbleChanges);
            }
        }
    }

    private void transfer(UsbDeviceConnection connection, UsbRequest receive, UsbRequest send, long pad) throws IOException {
        while (!stopping) {
            long now = SystemClock.elapsedRealtime();
            int motors = GipPad.motors(pad);
            if (motors < 0) throw new IOException("Virtual controller force feedback errno=" + -motors);
            if (outputLength == 0) {
                if (guideAck >= 0) {
                    GipProtocol.guideAck(output, guideAck);
                    guideAck = -1;
                    queueOutput(send);
                } else if (motors != lastMotors || motors != 0 && now >= refreshAt) {
                    GipProtocol.rumble(output, nextSequence(), motors);
                    queueOutput(send);
                    if (motors != 0 && !sentRumble) Log.i(TAG, "First controller rumble received");
                    sentRumble |= motors != 0;
                    if (motors != lastMotors && (lastMotors > 0 || motors != 0)) rumbleChanges++;
                    lastMotors = motors;
                    refreshAt = now + RUMBLE_REFRESH_MS;
                }
            } else if (now - outputQueuedAt > OUTPUT_TIMEOUT_MS) {
                throw new IOException("GIP output timed out");
            }

            UsbRequest completed;
            try { completed = connection.requestWait(USB_WAIT_MS); }
            catch (TimeoutException idle) { continue; }
            if (completed == null) throw new IOException("USB endpoint stopped");
            if (completed == send) {
                if (output.position() != outputLength) throw new IOException("Short GIP output");
                outputLength = 0;
            } else if (completed == receive) {
                readInput(pad, input.position());
                input.clear();
                queue(receive, input);
            }
        }
    }

    private void readInput(long pad, int length) throws IOException {
        if (length == 0) throw new IOException("Empty GIP input transfer");
        if (GipProtocol.input(input, length, state)) {
            if (++inputReports == 1) Log.i(TAG, "First GIP input report received");
        } else if (length >= 5 && input.get(0) == GipProtocol.GUIDE && (input.get(1) & 0x0f) == 0) {
            if (input.get(1) == 0x30) guideAck = input.get(2) & 0xff;
            state[0] &= ~GipProtocol.GUIDE_BUTTON;
            if ((input.get(4) & 1) != 0) state[0] |= GipProtocol.GUIDE_BUTTON;
        } else return;

        if (Arrays.equals(state, lastInput)) return;
        int result = GipPad.update(pad, state[0], state[1], state[2], state[3], state[4], state[5], state[6]);
        if (result < 0) throw new IOException("Virtual controller input errno=" + -result);
        System.arraycopy(state, 0, lastInput, 0, state.length);
    }

    private void stopMotors(UsbDeviceConnection connection, UsbRequest send) {
        // A queued packet can only be reused after requestWait() returns it. Each effect
        // sent by this bridge also has a finite hardware duration if the cable is removed.
        try {
            if (!drainOutput(connection, send)) return;
            GipProtocol.rumble(output, nextSequence(), 0);
            queueOutput(send);
            drainOutput(connection, send);
        } catch (IOException | RuntimeException ignored) { }
    }

    private boolean drainOutput(UsbDeviceConnection connection, UsbRequest send) {
        long deadline = SystemClock.elapsedRealtime() + 60;
        while (outputLength != 0) {
            long remaining = deadline - SystemClock.elapsedRealtime();
            if (remaining <= 0) return false;
            UsbRequest completed;
            try { completed = connection.requestWait(remaining); }
            catch (TimeoutException timeout) { return false; }
            if (completed == null) return false;
            if (completed == send) outputLength = 0;
        }
        return true;
    }

    private int nextSequence() {
        sequence = sequence == 255 ? 1 : sequence + 1;
        return sequence;
    }

    private void queueOutput(UsbRequest send) throws IOException {
        int length = output.remaining();
        queue(send, output);
        outputLength = length;
        outputQueuedAt = SystemClock.elapsedRealtime();
    }

    private static void queue(UsbRequest request, ByteBuffer buffer) throws IOException {
        if (!request.queue(buffer)) throw new IOException("GIP USB request queue failed");
    }

    private static void closeRequest(UsbRequest request) {
        try {
            try { if (request.getEndpoint() != null) request.cancel(); }
            finally { request.close(); }
        } catch (RuntimeException error) { Log.w(TAG, "USB request cleanup failed", error); }
    }
}
