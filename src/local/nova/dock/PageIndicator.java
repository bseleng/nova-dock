package local.nova.dock;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** The leading edge moves first. The trailing edge catches up as the page settles. */
final class PageIndicator extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float spacing,radius, inactiveRadius;
    private float position;

    PageIndicator(Context context) {
        super(context);
        setId(R.id.tiles_page_indicator);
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
        float first=(getWidth()-spacing)/2,center=getHeight()/2f;
        paint.setColor(0xff617673);
        canvas.drawCircle(first,center,inactiveRadius,paint);
        canvas.drawCircle(first+spacing,center,inactiveRadius,paint);
        float lead=Math.min(1,2*position),trail=Math.max(0,2*position-1);
        paint.setColor(NativeDialog.ACCENT);
        canvas.drawRoundRect(first+spacing*ease(trail)-radius,center-radius,
            first+spacing*ease(lead)+radius,center+radius,radius,radius,paint);
    }

    private static float ease(float fraction) { return fraction*fraction*(3-2*fraction); }
}
