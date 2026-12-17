package local.nova.dock;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** The leading edge moves first. The trailing edge catches up as the page settles. */
final class PageIndicator extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float spacing,radius, inactiveRadius;
    private final int pageCount;
    private float position;

    PageIndicator(Context context,int pageCount) {
        super(context);
        this.pageCount=pageCount;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        spacing=NativeDialog.dp(context,17);
        radius=NativeDialog.dp(context,4);
        inactiveRadius=radius*.7f;
    }

    void position(float value) {
        position=value;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float first=(getWidth()-spacing*(pageCount-1))/2,center=getHeight()/2f;
        paint.setColor(0xff617673);
        for (int page=0;page<pageCount;page++) canvas.drawCircle(first+page*spacing,center,inactiveRadius,paint);
        int base=(int)position;
        float fraction=position-base,start=first+base*spacing;
        float lead=Math.min(1,2*fraction),trail=Math.max(0,2*fraction-1);
        paint.setColor(NativeDialog.ACCENT);
        canvas.drawRoundRect(start+spacing*ease(trail)-radius,center-radius,
            start+spacing*ease(lead)+radius,center+radius,radius,radius,paint);
    }

    private static float ease(float fraction) { return fraction*fraction*(3-2*fraction); }
}
