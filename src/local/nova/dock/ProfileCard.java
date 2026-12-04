package local.nova.dock;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.IntConsumer;

/** Saved profile controls. Decorative artwork stays behind the touch targets. */
final class ProfileCard extends FrameLayout {
    private final int accent;
    private final TextView state;
    private final Tile[] tiles=new Tile[5];
    private final LinearLayout[] rows=new LinearLayout[3];
    private boolean readOnly;

    ProfileCard(Context context,boolean docked,IntConsumer change,View outputControl) {
        super(context);
        accent=docked?0xff74e3cc:0xffbeb1f7;
        setBackground(shape(0xff1a2427,22));
        setClipToOutline(true); setClipChildren(true);
        ImageView art=new ImageView(context);
        art.setImageResource(docked?R.drawable.profile_dock:R.drawable.profile_handheld);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP); art.setAlpha(.105f);
        art.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout.LayoutParams illustration=new FrameLayout.LayoutParams(dp(242),dp(220),Gravity.TOP|Gravity.END);
        illustration.topMargin=dp(-30); illustration.rightMargin=dp(-54);
        addView(art,illustration);

        LinearLayout content=column(); content.setPadding(dp(14),dp(16),dp(14),dp(14));
        LinearLayout header=column();
        LinearLayout titleRow=new LinearLayout(context); titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=text(context.getString(docked?R.string.mode_docked:R.string.mode_handheld),24,0xffedf6f3); title.setTypeface(null,Typeface.BOLD);
        titleRow.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        state=text(context.getString(R.string.active_badge),12,0xfff7fffd); state.setTypeface(null,Typeface.BOLD); state.setPadding(dp(10),dp(5),dp(10),dp(5));
        state.setBackground(shape(docked?0xff2d7c69:0xff705aa8,10)); titleRow.addView(state);
        header.addView(titleRow);
        content.addView(header,new LinearLayout.LayoutParams(-1,dp(54)));

        int[] icons={R.drawable.ic_rate,R.drawable.ic_performance,R.drawable.ic_fan,R.drawable.ic_bypass,R.drawable.ic_controller};
        for (int id=0;id<tiles.length;id++) {
            final int setting=id;
            tiles[id]=new Tile(context,id,icons[id],()->change.accept(setting));
            int[] ids=docked?new int[]{R.id.dock_rate,R.id.dock_performance,R.id.dock_fan,R.id.dock_bypass,R.id.dock_controller}:new int[]{R.id.handheld_rate,R.id.handheld_performance,R.id.handheld_fan,R.id.handheld_bypass,R.id.handheld_controller};
            tiles[id].setId(ids[id]);
        }
        View[] grid={tiles[Profile.RATE],outputControl,tiles[Profile.FAN],tiles[Profile.PERFORMANCE],tiles[Profile.CONTROLLER],tiles[Profile.BYPASS]};
        for (int row=0;row<3;row++) {
            LinearLayout pair=new LinearLayout(context); pair.setOrientation(LinearLayout.HORIZONTAL); pair.setBaselineAligned(false);
            rows[row]=pair;
            LinearLayout.LayoutParams left=new LinearLayout.LayoutParams(0,-1,1); pair.addView(grid[row*2],left);
            LinearLayout.LayoutParams right=new LinearLayout.LayoutParams(0,-1,1); right.leftMargin=dp(8); pair.addView(grid[row*2+1],right);
            LinearLayout.LayoutParams line=new LinearLayout.LayoutParams(-1,dp(94)); if (row<2) line.bottomMargin=dp(8); content.addView(pair,line);
        }
        addView(content,new FrameLayout.LayoutParams(-1,-2));
    }

    void tileHeight(int height) {
        for (LinearLayout row:rows) {
            LinearLayout.LayoutParams params=(LinearLayout.LayoutParams)row.getLayoutParams();
            if (params.height!=height) { params.height=height; row.setLayoutParams(params); }
        }
    }

    void setReadOnly(boolean readOnly) {
        this.readOnly=readOnly;
        for (Tile tile:tiles) { tile.setActivated(readOnly); tile.setClickable(!readOnly); tile.setFocusable(true); }
    }

    void update(Profile profile,boolean active,RuntimeSettings live) {
        state.setVisibility(active?VISIBLE:GONE);
        for (int id=0;id<tiles.length;id++) {
            int value=active?live.value(profile,id):profile.intValue(id);
            boolean on=id==Profile.CONTROLLER?value!=2:id==Profile.RATE || id==Profile.FAN?value!=0:id!=Profile.BYPASS || value==1;
            tiles[id].value(active?RuntimeText.value(getContext(),live,profile,id):ProfileText.value(getContext(),profile,id),on,active?RuntimeText.hint(getContext(),live,profile,id):"",!active);
        }
    }

    private final class Tile extends LinearLayout {
        private final TextView value;
        private final TextView hint;
        private final ImageView icon;
        private final String label;
        Tile(Context c,int setting,int resource,Runnable action) {
            super(c); label=ProfileText.setting(c,setting);
            setMinimumHeight(dp(94));
            setOrientation(VERTICAL); setGravity(Gravity.CENTER); setPadding(dp(12),dp(10),dp(12),dp(10));
            GamepadControls.style(this,0xf228383b,accent,15);
            icon=new ImageView(c); icon.setImageResource(resource); addView(icon,new LinearLayout.LayoutParams(dp(23),dp(23)));
            value=text("",14,0xffedf6f3); value.setGravity(Gravity.CENTER); value.setTypeface(null,Typeface.BOLD);
            LinearLayout.LayoutParams valueLayout=new LinearLayout.LayoutParams(-1,-2); valueLayout.topMargin=dp(8); addView(value,valueLayout);
            hint=text("",9,0xffa5bab5); hint.setGravity(Gravity.CENTER); hint.setPadding(0,dp(3),0,0); hint.setVisibility(GONE);
            addView(hint,new LinearLayout.LayoutParams(-1,-2));
            for (int i=0;i<getChildCount();i++) getChildAt(i).setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            setOnClickListener(v->{ if (!readOnly && UiPolicy.editable(getContext())) action.run(); }); setFocusable(true);
            GamepadControls.focusOnTouch(this);
            setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View host,AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host,info);
                    info.setClassName(readOnly?TextView.class.getName():Button.class.getName());
                    if (readOnly) { info.setEnabled(false); info.setClickable(false); info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK); }
                }
            });
        }
        void value(String text,boolean on,String detail,boolean saved) {
            value.setText(text);
            value.setTextColor(readOnly?NativeDialog.DISABLED_TEXT:NativeDialog.TEXT);
            hint.setText(detail); hint.setVisibility(detail.isEmpty()?GONE:VISIBLE);
            icon.setImageTintList(ColorStateList.valueOf(readOnly?NativeDialog.DISABLED_ICON:on?accent:0xff91a7a2));
            setContentDescription(readOnly?label+": "+(saved?getContext().getString(R.string.saved_value,text):text)+(detail.isEmpty()?"":". "+detail):detail.isEmpty()?getContext().getString(R.string.a11y_cycle_value,label,text):getContext().getString(R.string.a11y_cycle_value_detail,label,text,detail));
        }
    }
    private int dp(int n) { return Math.round(n*getResources().getDisplayMetrics().density); }
    private LinearLayout column() { LinearLayout l=new LinearLayout(getContext()); l.setOrientation(LinearLayout.VERTICAL); return l; }
    private TextView text(String s,int size,int color) { TextView t=new TextView(getContext()); t.setText(s); t.setTextSize(size); t.setTextColor(color); return t; }
    private GradientDrawable shape(int color,int radius) { GradientDrawable s=new GradientDrawable(); s.setColor(color); s.setCornerRadius(dp(radius)); return s; }
}
