package local.nova.dock;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Xbox Game Input Protocol packets used by the wired Ultimate for Xbox. */
final class GipProtocol {
    static final int INPUT = 0x20;
    static final int GUIDE = 0x07;
    static final int GUIDE_BUTTON = 1 << 16;
    static final int MAX_PACKET = 64;
    static final int RUMBLE_PACKET = 13;
    private static final byte[] POWER_ON = {5, 0x20, 0, 1, 0};
    private static final byte[] GUIDE_ACK = {1, 0x20, 0, 9, 0, 7, 0x20, 2, 0, 0, 0, 0, 0};
    private static final byte[] RUMBLE = {9, 0, 0, 9, 0, 0x0f, 0, 0, 0, 0, 35, 0, 0};

    private GipProtocol() { }

    static boolean input(ByteBuffer packet, int length, int[] state) {
        if (length < 18 || packet.get(0) != INPUT || (packet.get(1) & 0xcf) != 0
                || (packet.get(3) & 0xff) < 14) return false;
        packet.order(ByteOrder.LITTLE_ENDIAN);
        state[0] = (state[0] & GUIDE_BUTTON) | (packet.getShort(4) & 0xffff);
        state[1] = packet.getShort(10);
        state[2] = ~packet.getShort(12);
        state[3] = packet.getShort(14);
        state[4] = ~packet.getShort(16);
        state[5] = Math.min(1023, packet.getShort(6) & 0xffff);
        state[6] = Math.min(1023, packet.getShort(8) & 0xffff);
        return true;
    }

    static void power(ByteBuffer output, int sequence) { packet(output, POWER_ON, sequence); }
    static void guideAck(ByteBuffer output, int sequence) { packet(output, GUIDE_ACK, sequence); }

    static void rumble(ByteBuffer output, int sequence, int motors) {
        packet(output, RUMBLE, sequence);
        output.put(8, (byte) (motors & 0xff));
        output.put(9, (byte) (motors >> 8));
    }

    private static void packet(ByteBuffer output, byte[] bytes, int sequence) {
        output.clear();
        output.put(bytes);
        output.put(2, (byte) sequence);
        output.flip();
    }
}
