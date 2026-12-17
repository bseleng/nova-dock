package local.nova.dock;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import java.util.function.DoubleConsumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/** Horizontal page gestures and animations, with vertical scrolling left to the content. */
final class TilePager extends FrameLayout {
    private final int slop,minFling,lastPage;
    private final IntSupplier pageSpan;
    private final DoubleConsumer drawPosition;
    private final IntConsumer turn;
    private float downX,downY,dragStart,position;
    private boolean watching,dragging;
    private int page;
    private VelocityTracker velocity;
    private ValueAnimator slide;

    TilePager(Context context,int pageCount,IntSupplier pageSpan,DoubleConsumer drawPosition,IntConsumer turn) {
        super(context);
        lastPage=pageCount-1;
        this.pageSpan=pageSpan;
        this.drawPosition=drawPosition;
        this.turn=turn;
        ViewConfiguration config=ViewConfiguration.get(context);
        slop=config.getScaledTouchSlop();
        minFling=Math.max(config.getScaledMinimumFlingVelocity(),NativeDialog.dp(context,240));
        setMotionEventSplittingEnabled(false);
    }

    void show(int page,boolean animate) {
        this.page=page;
        endTouch();
        settle(animate);
    }

    void finishMovement() {
        endTouch();
        settle(false);
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: begin(event); return slide!=null;
            case MotionEvent.ACTION_MOVE: return drag(event);
            case MotionEvent.ACTION_POINTER_DOWN: cancelTouch(); return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: cancelTouch(); break;
            default: break;
        }
        return false;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: begin(event); break;
            case MotionEvent.ACTION_MOVE: drag(event); break;
            case MotionEvent.ACTION_UP: release(event); break;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_CANCEL: cancelTouch(); break;
            default: break;
        }
        return true;
    }

    private void begin(MotionEvent event) {
        downX=event.getX();
        downY=event.getY();
        watching=true;
        // Let the first movement choose the axis before the enclosing ScrollView intervenes.
        if (getParent()!=null) getParent().requestDisallowInterceptTouchEvent(true);
    }

    private boolean drag(MotionEvent event) {
        if (!watching || event.getPointerCount()!=1) return false;
        float travel=event.getX()-downX;
        if (!dragging) {
            float dy=Math.abs(event.getY()-downY);
            if (dy>=slop && Math.abs(travel)<1.3f*dy) { endTouch(); return false; }
            if (Math.abs(travel)<slop) return false;
            stopSlide();
            dragging=true;
            dragStart=position;
            velocity=VelocityTracker.obtain();
        }
        velocity.addMovement(event);
        int left=Math.max(0,page-1),right=Math.min(lastPage,page+1);
        publish(Math.max(left,Math.min(right,dragStart-travel/Math.max(1,pageSpan.getAsInt()))));
        return true;
    }

    private void release(MotionEvent event) {
        if (!dragging) { endTouch(); return; }
        velocity.addMovement(event);
        velocity.computeCurrentVelocity(1000);
        float distance=position-page,travel=event.getX()-downX,speed=velocity.getXVelocity();
        int step=travel<0?1:-1;
        boolean towardsOtherPage=travel!=0 && page+step>=0 && page+step<=lastPage;
        boolean fling=Math.abs(travel)>=2*slop && Math.abs(speed)>=minFling
            && step*speed<0;
        endTouch();
        if (towardsOtherPage && (Math.abs(distance)>=.28f || fling)) turn.accept(step);
        else settle(true);
    }

    private void cancelTouch() {
        boolean displaced=dragging;
        endTouch();
        if (displaced) settle(true);
    }

    private void endTouch() {
        if (watching && getParent()!=null) getParent().requestDisallowInterceptTouchEvent(false);
        watching=false;
        dragging=false;
        if (velocity!=null) {
            velocity.recycle();
            velocity=null;
        }
    }

    private void settle(boolean animate) {
        stopSlide();
        if (!animate || getWidth()==0 || position==page || !ValueAnimator.areAnimatorsEnabled()) {
            publish(page);
            return;
        }
        ValueAnimator next=ValueAnimator.ofFloat(position,page);
        next.setDuration(145+Math.round(95*Math.abs(page-position)));
        next.setInterpolator(new DecelerateInterpolator(1.7f));
        next.addUpdateListener(value->publish((Float)value.getAnimatedValue()));
        next.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                if (slide==animation) {
                    slide=null;
                    publish(page);
                }
            }
        });
        slide=next;
        next.start();
    }

    private void stopSlide() {
        ValueAnimator running=slide;
        slide=null;
        if (running!=null) running.cancel();
    }

    private void publish(float value) {
        position=value;
        drawPosition.accept(value);
    }

    @Override protected void onDetachedFromWindow() {
        finishMovement();
        super.onDetachedFromWindow();
    }
}
