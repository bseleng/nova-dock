package local.nova.dock;

public final class VibrationChordTest {
    private static void check(boolean condition,String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        VibrationChord chord=new VibrationChord();
        check(!chord.press(0,7,100),"One button does not start the hold");
        check(!chord.press(1,8,105),"Two different controllers cannot start the hold");
        check(chord.press(1,7,120),"Two buttons on one controller start the hold");
        check(!chord.release(0,8,130),"A different controller cannot release a button");
        check(!chord.release(0,7,90),"An older release cannot clear a newer press");
        check(chord.fire() && !chord.fire(),"Each hold triggers once");
        check(chord.release(0,7,990),"The first button releases after the second button was pressed");
        check(!chord.press(0,7,1000) && !chord.fire(),"A partial release cannot rearm a fired hold");
        check(chord.release(1,7,1010) && chord.release(0,7,1020),"Both button releases clear the hold in either order");

        check(!chord.press(1,7,1200) && chord.press(0,7,1220),"A second full hold starts without moving focus");
        check(chord.fire(),"The second hold triggers again");
        chord.reset();
        check(!chord.press(0,8,2100) && chord.press(1,8,2110),"After reset another controller can start the hold");
        check(chord.release(1,8,2140) && !chord.fire(),"Early release cancels the hold");
        check(chord.press(1,8,2200) && chord.fire(),"A fresh hold after an early release can trigger");
        System.out.println("VibrationChord tests passed");
    }
}
