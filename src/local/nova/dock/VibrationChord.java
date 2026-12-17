package local.nova.dock;

/** A hold can fire once, then rearms when both face buttons have been released. */
final class VibrationChord {
    private final long[] pressedAt=new long[2];
    private int buttons,deviceId;
    private boolean fired;

    boolean accepts(int device) { return buttons==0 || device==deviceId; }
    int deviceId() { return deviceId; }

    boolean press(int index,int device,long eventTime) {
        int mask=1<<index;
        if (!accepts(device) || (buttons&mask)!=0) return false;
        deviceId=device;
        pressedAt[index]=eventTime;
        buttons|=mask;
        return buttons==3 && !fired;
    }

    boolean release(int index,int device,long eventTime) {
        int mask=1<<index;
        // Android may use the last key's shared downTime for both releases.
        if (!accepts(device) || (buttons&mask)==0 || eventTime<pressedAt[index]) return false;
        buttons&=~mask;
        if (buttons==0) reset();
        return true;
    }

    boolean fire() {
        if (buttons!=3 || fired) return false;
        fired=true;
        return true;
    }

    void reset() {
        buttons=0;
        fired=false;
    }
}
