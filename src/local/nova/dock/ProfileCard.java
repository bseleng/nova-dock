package local.nova.dock;

import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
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
    static final int TILE_MIN_HEIGHT=86,TILE_ICON=20,TILE_INSET=12,TILE_PADDING=8,VALUE_GAP=5;
    static final int CARD_INSET=14,TILE_GAP=8;
    static final int TRIGGER_LABEL_SIZE=12;
    private static final int[] ICONS={R.drawable.ic_rate,R.drawable.ic_performance,R.drawable.ic_fan,
        R.drawable.ic_bypass,R.drawable.ic_controller,R.drawable.ic_device_vibration,
        R.drawable.ic_bluetooth,R.drawable.ic_notifications,R.drawable.ic_triggers};
    private static final int[] DOCK_IDS={R.id.dock_rate,R.id.dock_performance,R.id.dock_fan,R.id.dock_bypass,
        R.id.dock_controller,R.id.dock_vibration,R.id.dock_bluetooth,R.id.dock_notifications,R.id.dock_triggers};
    private static final int[] HANDHELD_IDS={R.id.handheld_rate,R.id.handheld_performance,R.id.handheld_fan,R.id.handheld_bypass,
        R.id.handheld_controller,R.id.handheld_vibration,R.id.handheld_bluetooth,R.id.handheld_notifications,R.id.handheld_triggers};
    private static final int[][] PAGES={
        {Profile.RATE,SettingChanges.OUTPUT,Profile.FAN,Profile.PERFORMANCE,Profile.CONTROLLER,Profile.BYPASS},
        {Profile.VIBRATION,Profile.BLUETOOTH,Profile.NOTIFICATIONS,Profile.TRIGGERS}
    };
    private final int accent;
    private final TextView state;
    private final Tile[] tiles=new Tile[Profile.COUNT];
    private final LinearLayout[] pages=new LinearLayout[PAGES.length];
    private final FrameLayout gridViewport;
    private final View outputControl;
    private boolean readOnly;
    private int selectedPage=-1;
    private float pagePosition;

    ProfileCard(Context context,boolean docked,IntConsumer change,View outputControl) {
        super(context);
        this.outputControl=outputControl;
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

        LinearLayout content=column();
        content.setPadding(dp(CARD_INSET),dp(12),dp(CARD_INSET),dp(14));
        LinearLayout titleRow=new LinearLayout(context); titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=text(context.getString(docked?R.string.mode_docked:R.string.mode_handheld),24,0xffedf6f3); title.setTypeface(null,Typeface.BOLD);
        titleRow.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        state=text(context.getString(R.string.active_badge),12,0xfff7fffd); state.setTypeface(null,Typeface.BOLD); state.setPadding(dp(10),dp(5),dp(10),dp(5));
        state.setBackground(shape(docked?0xff2d7c69:0xff705aa8,10)); titleRow.addView(state);
        LinearLayout header=column();
        header.setMinimumHeight(dp(42));
        header.addView(titleRow);
        content.addView(header,new LinearLayout.LayoutParams(-1,-2));

        for (int id=0;id<tiles.length;id++) {
            final int setting=id;
            tiles[id]=new Tile(context,id,ICONS[id],()->change.accept(setting));
            tiles[id].setId(tileId(docked,id));
        }
        gridViewport=new FrameLayout(context);
        for (int page=0;page<PAGES.length;page++) {
            LinearLayout grid=column();
            pages[page]=grid;
            int[] settings=PAGES[page];
            for (int i=0;i<settings.length;i+=2) {
                LinearLayout pair=new LinearLayout(context);
                pair.setBaselineAligned(false);
                pair.addView(control(settings[i]),new LinearLayout.LayoutParams(0,-1,1));
                LinearLayout.LayoutParams right=new LinearLayout.LayoutParams(0,-1,1);
                right.leftMargin=dp(TILE_GAP);
                pair.addView(control(settings[i+1]),right);
                LinearLayout.LayoutParams line=new LinearLayout.LayoutParams(-1,dp(TILE_MIN_HEIGHT));
                if (i+2<settings.length) line.bottomMargin=dp(TILE_GAP);
                grid.addView(pair,line);
            }
            gridViewport.addView(grid,new FrameLayout.LayoutParams(-1,-2));
        }
        content.addView(gridViewport,new LinearLayout.LayoutParams(-1,-2));
        gridViewport.addOnLayoutChangeListener((v,l,t,r,b,oldL,oldT,oldR,oldB)->positionPages(pagePosition));
        selectPage(0);
        positionPages(0);
        addView(content,new FrameLayout.LayoutParams(-1,-2));
    }

    static int tileId(boolean docked,int setting) {
        if (setting==SettingChanges.OUTPUT) return docked?R.id.dock_output:R.id.handheld_output;
        return (docked?DOCK_IDS:HANDHELD_IDS)[setting];
    }

    static int pageFor(int setting) {
        return setting>=Profile.VIBRATION && setting<Profile.COUNT?1:0;
    }

    private View control(int setting) { return setting==SettingChanges.OUTPUT?outputControl:tiles[setting]; }

    void selectPage(int page) {
        if (selectedPage==page) return;
        selectedPage=page;
        for (int i=0;i<pages.length;i++) {
            LinearLayout grid=pages[i];
            boolean selected=i==page;
            grid.setDescendantFocusability(selected?FOCUS_AFTER_DESCENDANTS:FOCUS_BLOCK_DESCENDANTS);
            grid.setImportantForAccessibility(selected?IMPORTANT_FOR_ACCESSIBILITY_AUTO:IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            if (selected) grid.setVisibility(VISIBLE);
            else if (grid.hasFocus()) grid.clearFocus();
        }
    }

    int pageSpan() { return gridViewport.getWidth()+dp(TILE_GAP); }

    void positionPages(float position) {
        pagePosition=position;
        int span=pageSpan();
        for (int i=0;i<pages.length;i++) {
            LinearLayout grid=pages[i];
            float offset=i-position;
            grid.setTranslationX(offset*span);
            // Both grids contribute to layout even when only one is visible.
            grid.setVisibility(i==selectedPage || Math.abs(offset)<1f?VISIBLE:INVISIBLE);
        }
    }

    int focusedColumn(int page) {
        for (int i=0;i<PAGES[page].length;i++) if (control(PAGES[page][i]).hasFocus()) return i%2;
        return 0;
    }

    void focusFirstRow(int page,int column) {
        View target=control(PAGES[page][column]);
        target.setFocusableInTouchMode(true);
        target.requestFocus();
    }

    void tileHeight(int height) {
        for (LinearLayout grid:pages) {
            for (int i=0;i<grid.getChildCount();i++) {
                View row=grid.getChildAt(i);
                LinearLayout.LayoutParams params=(LinearLayout.LayoutParams)row.getLayoutParams();
                if (params.height!=height) {
                    params.height=height;
                    row.setLayoutParams(params);
                }
            }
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
            boolean on=lit(id,value);
            tiles[id].value(active?RuntimeText.value(getContext(),live,profile,id):ProfileText.value(getContext(),profile,id),on,active?RuntimeText.hint(getContext(),live,profile,id):"",!active);
        }
    }

    private static boolean lit(int setting,int value) {
        switch (setting) {
            case Profile.CONTROLLER: return value!=2;
            case Profile.RATE: case Profile.FAN: case Profile.BYPASS:
            case Profile.VIBRATION: case Profile.BLUETOOTH: case Profile.NOTIFICATIONS: return value!=0;
            default: return true;
        }
    }

    private static Drawable triggerIcon(Context context) {
        String systemUi="com.android.systemui";
        try {
            Resources resources=context.getPackageManager().getResourcesForApplication(systemUi);
            int icon=resources.getIdentifier("ic_sliders","drawable",systemUi);
            if (icon!=0) return resources.getDrawable(icon,null);
        } catch (PackageManager.NameNotFoundException | Resources.NotFoundException ignored) { }
        return context.getDrawable(R.drawable.ic_triggers);
    }

    private final class Tile extends LinearLayout {
        private final TextView value;
        private final TextView hint;
        private final ImageView icon;
        private final TextView triggerLabel;
        private final String label;
        Tile(Context c,int setting,int resource,Runnable action) {
            super(c); label=ProfileText.setting(c,setting);
            setMinimumHeight(dp(TILE_MIN_HEIGHT));
            setOrientation(VERTICAL); setGravity(Gravity.CENTER); setPadding(dp(TILE_INSET),dp(TILE_PADDING),dp(TILE_INSET),dp(TILE_PADDING));
            GamepadControls.style(this,0xf228383b,accent,15);
            int iconSize=dp(TILE_ICON);
            if (setting==Profile.TRIGGERS) {
                icon=null;
                triggerLabel=text(c.getString(R.string.trigger_label),TRIGGER_LABEL_SIZE,accent);
                triggerLabel.setTypeface(null,Typeface.BOLD);
                triggerLabel.setGravity(Gravity.CENTER);
                triggerLabel.setMaxLines(1);
                triggerLabel.setEllipsize(TextUtils.TruncateAt.END);
                Drawable trigger=triggerIcon(c).mutate();
                trigger.setBounds(0,0,iconSize,iconSize);
                triggerLabel.setCompoundDrawablesRelative(trigger,null,null,null);
                triggerLabel.setCompoundDrawablePadding(dp(6));
                addView(triggerLabel,new LinearLayout.LayoutParams(-2,-2));
            } else {
                triggerLabel=null;
                icon=new ImageView(c);
                icon.setImageResource(resource);
                addView(icon,new LinearLayout.LayoutParams(iconSize,iconSize));
            }
            value=text("",14,0xffedf6f3); value.setGravity(Gravity.CENTER); value.setTypeface(null,Typeface.BOLD);
            LinearLayout.LayoutParams valueLayout=new LinearLayout.LayoutParams(-1,-2); valueLayout.topMargin=dp(VALUE_GAP); addView(value,valueLayout);
            hint=text("",9,0xffa5bab5); hint.setGravity(Gravity.CENTER); hint.setPadding(0,dp(3),0,0); hint.setVisibility(GONE);
            addView(hint,new LinearLayout.LayoutParams(-1,-2));
            for (int i=0;i<getChildCount();i++) getChildAt(i).setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            setOnClickListener(v->{ if (!readOnly && UiPolicy.editable(getContext())) action.run(); }); setFocusable(true);
            GamepadControls.focusOnTouch(this);
            if (setting==Profile.VIBRATION) {
                setFocusableInTouchMode(true);
                setHapticFeedbackEnabled(false);
                setOnLongClickListener(v->!readOnly && UiPolicy.editable(c) && v.requestFocus());
            }
            setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View host,AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host,info);
                    info.setClassName(readOnly?TextView.class.getName():Button.class.getName());
                    if (readOnly) {
                        info.setEnabled(false); info.setClickable(false); info.setLongClickable(false);
                        info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
                        info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_LONG_CLICK);
                    }
                }
            });
        }
        void value(String text,boolean on,String detail,boolean saved) {
            value.setText(text);
            value.setTextColor(readOnly?NativeDialog.DISABLED_TEXT:NativeDialog.TEXT);
            hint.setText(detail); hint.setVisibility(detail.isEmpty()?GONE:VISIBLE);
            int iconColor=readOnly?NativeDialog.DISABLED_ICON:on?accent:0xff91a7a2;
            if (triggerLabel==null) icon.setImageTintList(ColorStateList.valueOf(iconColor));
            else {
                triggerLabel.setTextColor(iconColor);
                triggerLabel.setCompoundDrawableTintList(ColorStateList.valueOf(iconColor));
            }
            setContentDescription(readOnly?label+": "+(saved?getContext().getString(R.string.saved_value,text):text)+(detail.isEmpty()?"":". "+detail):detail.isEmpty()?getContext().getString(R.string.a11y_cycle_value,label,text):getContext().getString(R.string.a11y_cycle_value_detail,label,text,detail));
        }
    }
    private int dp(int n) { return Math.round(n*getResources().getDisplayMetrics().density); }
    private LinearLayout column() { LinearLayout l=new LinearLayout(getContext()); l.setOrientation(LinearLayout.VERTICAL); return l; }
    private TextView text(String s,int size,int color) { TextView t=new TextView(getContext()); t.setText(s); t.setTextSize(size); t.setTextColor(color); return t; }
    private GradientDrawable shape(int color,int radius) { GradientDrawable s=new GradientDrawable(); s.setColor(color); s.setCornerRadius(dp(radius)); return s; }
}
