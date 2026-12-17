package local.nova.dock;

import android.content.Context;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import java.util.function.IntConsumer;

/** Touch and controller controls shared by the tile and settings pagers. */
final class PageControls extends LinearLayout {
    private final Button previous,next;
    private final PageIndicator indicator;
    private final int pageCount;

    PageControls(Context context,int pageCount,int previousId,int indicatorId,int nextId,IntConsumer turn) {
        super(context);
        this.pageCount=pageCount;
        setGravity(Gravity.CENTER);
        previous=key("L1",previousId,R.string.tiles_page_previous,()->turn.accept(-1));
        next=key("R1",nextId,R.string.tiles_page_next,()->turn.accept(1));
        indicator=new PageIndicator(context,pageCount);
        indicator.setId(indicatorId);
        addView(previous,new LayoutParams(-2,-2));
        addView(indicator,new LayoutParams(dp(Math.max(54,(pageCount-1)*17+16)),dp(24)));
        addView(next,new LayoutParams(-2,-2));
    }

    void select(int page,int description) {
        previous.setEnabled(page>0);
        next.setEnabled(page<pageCount-1);
        indicator.setContentDescription(getContext().getString(description,page+1,pageCount));
    }

    void position(double value) { indicator.position((float)value); }

    private Button key(String key,int id,int description,Runnable click) {
        Button button=NativeDialog.button(getContext(),description,id,click);
        NativeDialog.compactButton(button);
        button.setMinimumWidth(dp(44));
        button.setMinWidth(dp(44));
        button.setMinimumHeight(dp(36));
        button.setMinHeight(dp(36));
        button.setText(key);
        button.setContentDescription(getContext().getString(description)+" · "+key);
        return button;
    }

    private int dp(int value) { return NativeDialog.dp(getContext(),value); }
}
