package local.nova.dock;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

public final class GipProtocolTest {
    public static void main(String[] args) {
        ByteBuffer packet = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN);
        packet.put(0, (byte) 0x20);
        packet.put(3, (byte) 32);
        packet.putShort(4, (short) 0xd914);
        packet.putShort(6, (short) 512);
        packet.putShort(8, (short) 1023);
        packet.putShort(10, (short) -32768);
        packet.putShort(12, (short) 32767);
        packet.putShort(14, (short) 1234);
        packet.putShort(16, (short) -32768);
        int[] state = new int[7];
        state[0] = GipProtocol.GUIDE_BUTTON;
        check(GipProtocol.input(packet, 36, state), "GIP input with an extended payload");
        check(Arrays.equals(state, new int[] {0x1d914, -32768, -32768, 1234, 32767, 512, 1023}),
              "button mask, little-endian axes, Y direction and analog triggers");
        check(!GipProtocol.input(packet, 17, state), "reject a truncated input report");
        packet.put(1, (byte) 0x40);
        check(!GipProtocol.input(packet, 36, state), "ignore a chunked packet");

        GipProtocol.power(packet, 1);
        expect(packet, new byte[] {5, 0x20, 1, 1, 0});
        GipProtocol.guideAck(packet, 123);
        expect(packet, new byte[] {1, 0x20, 123, 9, 0, 7, 0x20, 2, 0, 0, 0, 0, 0});
        GipProtocol.rumble(packet, 124, 81 | (37 << 8));
        expect(packet, new byte[] {9, 0, 124, 9, 0, 15, 0, 0, 81, 37, 35, 0, 0});
        GipProtocol.rumble(packet, 125, 0);
        expect(packet, new byte[] {9, 0, 125, 9, 0, 15, 0, 0, 0, 0, 35, 0, 0});
        System.out.println("GIP input, guide ACK and bounded rumble packets: OK");
    }

    private static void expect(ByteBuffer packet, byte[] expected) {
        byte[] actual = new byte[packet.remaining()];
        packet.get(actual);
        check(Arrays.equals(expected, actual), "USB output packet differs from the protocol");
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
