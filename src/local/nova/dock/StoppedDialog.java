package local.nova.dock;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** A separate modal window owns all input while the app waits for an explicit stopped-session choice. */
final class StoppedDialog {
    final Dialog dialog;
    final long generation;
    private final TextView title,reason;
    private final Button viewOnly,start;
    private final Activity owner;

    StoppedDialog(Activity owner,long generation,Runnable viewOnlyAction,Runnable startAction) {
        this.owner=owner; this.generation=generation;
        dialog=new Dialog(owner); dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCanceledOnTouchOutside(false);
        FrameLayout scrim=new FrameLayout(owner); scrim.setId(R.id.stopped_overlay); scrim.setBackgroundColor(0xb8101719); scrim.setClickable(true); scrim.setFocusable(false); scrim.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout card=NativeDialog.column(owner); card.setId(R.id.stopped_card); card.setPadding(dp(20),dp(20),dp(20),dp(20)); card.setBackground(NativeDialog.shape(owner,NativeDialog.CARD,22));
        title=NativeDialog.text(owner,"",22,NativeDialog.TEXT); title.setId(R.id.stopped_title); title.setTypeface(null,Typeface.BOLD); title.setGravity(Gravity.CENTER); card.addView(title,new LinearLayout.LayoutParams(-1,-2));
        reason=NativeDialog.text(owner,"",12,NativeDialog.MUTED); reason.setId(R.id.stopped_reason); reason.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams explanation=new LinearLayout.LayoutParams(-1,-2); explanation.topMargin=dp(10); card.addView(reason,explanation);
        LinearLayout actions=new LinearLayout(owner); actions.setGravity(Gravity.CENTER_VERTICAL); actions.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        viewOnly=NativeDialog.button(owner,R.string.action_view_only,R.id.stopped_view_only,viewOnlyAction);
        start=NativeDialog.button(owner,R.string.action_start_management,R.id.stopped_start,startAction); start.setSelected(true);
        viewOnly.setMinHeight(dp(48)); start.setMinHeight(dp(48));
        actions.addView(viewOnly,new LinearLayout.LayoutParams(0,-2,1)); LinearLayout.LayoutParams primary=new LinearLayout.LayoutParams(0,-2,1); primary.leftMargin=dp(8); actions.addView(start,primary);
        LinearLayout.LayoutParams commands=new LinearLayout.LayoutParams(-1,-2); commands.topMargin=dp(18); card.addView(actions,commands);
        int width=Math.min(owner.getResources().getDisplayMetrics().widthPixels-dp(40),dp(420));
        scrim.addView(card,new FrameLayout.LayoutParams(width,-2,Gravity.CENTER)); dialog.setContentView(scrim);
        dialog.setOnCancelListener(cancelled->viewOnlyAction.run());
        dialog.setOnDismissListener(closed->GamepadControls.clear(dialog));
    }
    void update(int titleResource,String detail,boolean ready) {
        title.setText(titleResource); reason.setText(detail); reason.setVisibility(detail.isEmpty()?View.GONE:View.VISIBLE); start.setEnabled(ready); start.setSelected(ready); start.setAlpha(ready?1f:.55f);
    }
    void show() {
        if (owner.isFinishing() || owner.isDestroyed()) return;
        dialog.show(); Window window=dialog.getWindow(); window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT)); window.setDimAmount(0);
        window.setLayout(-1,-1); GamepadControls.attach(dialog,null,viewOnly,start.isEnabled()?start:viewOnly);
    }
    boolean isShowing() { return dialog.isShowing(); }
    void dismiss() { dialog.dismiss(); }
    private int dp(int value) { return NativeDialog.dp(owner,value); }
}
