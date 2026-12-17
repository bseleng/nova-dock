package local.nova.dock;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Collections;
import java.util.Locale;

/** Explicit instrumentation helper: native text/layout only; no settings, service, or preference writes. */
final class TileSizingCheck {

    /** Run through Instrumentation.runOnMainSync. Tests both locales with isolated resource configurations. */
    static String run(Context base) {
        if (Looper.myLooper()!=Looper.getMainLooper()) throw new IllegalStateException("TileSizingCheck needs the main thread");
        StringBuilder report=new StringBuilder(); int states=0;
        for (float scale:new float[]{1f,1.15f}) {
            int commonHeight=0;
            for (String language:new String[]{"en","ru"}) {
                Configuration configuration=new Configuration(base.getResources().getConfiguration());
                configuration.fontScale=scale; configuration.setLocale(Locale.forLanguageTag(language));
                Context context=base.createConfigurationContext(configuration);
                TileSizing.Catalog catalog=new TileSizing.Catalog(context);
                TileSizing.Cards cards=new TileSizing.Cards(context);
                cards.addView(new ProfileCard(context,true,setting->{},output(context,R.id.dock_output)),new LinearLayout.LayoutParams(0,-2,1));
                LinearLayout.LayoutParams second=new LinearLayout.LayoutParams(0,-2,1); second.leftMargin=NativeDialog.dp(context,12);
                cards.addView(new ProfileCard(context,false,setting->{},output(context,R.id.handheld_output)),second);
                int width=context.getResources().getDisplayMetrics().widthPixels-NativeDialog.dp(context,36);
                baseline(cards,context);
                int height=verify(cards,width,0,0);
                int cardHeight=cards.getHeight();
                verify(cards,width,height,1);
                if (cards.getHeight()!=cardHeight) throw new AssertionError("Page changed the card height");
                verifyAlignment(cards);
                verifyTriggerLabel(cards,context);
                states+=2;
                if (commonHeight!=0 && commonHeight!=height) throw new AssertionError("Language changed the shared tile height");
                commonHeight=height;
                for (TileSizing.Presentation presentation:catalog.presentations) {
                    fill(cards,presentation);
                    int page=ProfileCard.pageFor(presentation.setting);
                    verify(cards,width,height,page);
                    states++;
                }
                baseline(cards,context);
                verify(cards,width,height,0);
                verify(cards,width,height,1);
                states+=2;
                report.append(language).append(" font=").append(scale).append(" tileHeightPx=")
                    .append(height).append(" cardsHeightPx=").append(cardHeight).append('\n');
            }
        }
        return report.append("TileSizing=PASS; states=").append(states).append("; alignedPages=true; completeText=true; shortLongStable=true").toString();
    }

    private static View output(Context context,int id) {
        LinearLayout tile=new LinearLayout(context); tile.setId(id); tile.setOrientation(LinearLayout.VERTICAL); tile.setGravity(Gravity.CENTER);
        int inset=NativeDialog.dp(context,ProfileCard.TILE_INSET),padding=NativeDialog.dp(context,ProfileCard.TILE_PADDING);
        tile.setPadding(inset,padding,inset,padding);
        int iconSize=NativeDialog.dp(context,ProfileCard.TILE_ICON);
        ImageView icon=new ImageView(context); tile.addView(icon,new LinearLayout.LayoutParams(iconSize,iconSize));
        TextView primary=NativeDialog.text(context,"",14,NativeDialog.TEXT); primary.setGravity(Gravity.CENTER); primary.setTypeface(null,Typeface.BOLD);
        LinearLayout.LayoutParams value=new LinearLayout.LayoutParams(-1,-2); value.topMargin=NativeDialog.dp(context,ProfileCard.VALUE_GAP); tile.addView(primary,value);
        for (int i=0;i<2;i++) {
            TextView detail=NativeDialog.text(context,"",9,NativeDialog.MUTED); detail.setGravity(Gravity.CENTER); detail.setPadding(0,NativeDialog.dp(context,3),0,0); tile.addView(detail,new LinearLayout.LayoutParams(-1,-2));
        }
        return tile;
    }

    private static void baseline(ViewGroup cards,Context context) {
        ((ProfileCard)cards.getChildAt(0)).update(Profile.defaults(true),false,new RuntimeSettings(Collections.emptyMap()));
        ((ProfileCard)cards.getChildAt(1)).update(Profile.defaults(false),false,new RuntimeSettings(Collections.emptyMap()));
        OutputSpec spec=OutputSpec.defaults(false);
        fill(cards,new TileSizing.Presentation(SettingChanges.OUTPUT,-1,GlobalText.savedPrimary(context,spec),GlobalText.savedSecondary(spec),""));
    }

    private static void fill(ViewGroup cards,TileSizing.Presentation presentation) {
        for (boolean docked:new boolean[]{true,false}) {
            if (presentation.owner!=-1 && presentation.owner!=(docked?1:0)) continue;
            ViewGroup tile=cards.findViewById(ProfileCard.tileId(docked,presentation.setting));
            ((TextView)tile.getChildAt(1)).setText(presentation.primary);
            int detailIndex=2;
            if (presentation.setting==SettingChanges.OUTPUT) { text((TextView)tile.getChildAt(2),presentation.secondary); detailIndex=3; }
            text((TextView)tile.getChildAt(detailIndex),presentation.hint);
        }
    }

    private static void text(TextView view,String text) { view.setText(text); view.setVisibility(text.isEmpty()?View.GONE:View.VISIBLE); }

    private static void verifyTriggerLabel(ViewGroup cards,Context context) {
        for (boolean docked:new boolean[]{true,false}) {
            ViewGroup tile=cards.findViewById(ProfileCard.tileId(docked,Profile.TRIGGERS));
            View header=tile.getChildAt(0);
            if (!(header instanceof TextView)) throw new AssertionError("Missing L2/R2 tile label");
            TextView label=(TextView)header;
            if (label.getVisibility()!=View.VISIBLE || !context.getString(R.string.trigger_label).contentEquals(label.getText())
                || label.getCompoundDrawablesRelative()[0]==null) {
                throw new AssertionError("L2/R2 tile must show its label and icon");
            }
        }
    }

    private static void verifyAlignment(ViewGroup cards) {
        int[][] corresponding={
            {Profile.RATE,Profile.VIBRATION},{SettingChanges.OUTPUT,Profile.BLUETOOTH},
            {Profile.FAN,Profile.NOTIFICATIONS},{Profile.PERFORMANCE,Profile.TRIGGERS}
        };
        for (boolean docked:new boolean[]{true,false}) for (int[] pair:corresponding) {
            View first=cards.findViewById(ProfileCard.tileId(docked,pair[0]));
            View second=cards.findViewById(ProfileCard.tileId(docked,pair[1]));
            if (!gridBounds(first).equals(gridBounds(second))) throw new AssertionError("Tile moved between pages: "+first.getId());
        }
    }

    private static Rect gridBounds(View tile) {
        View row=(View)tile.getParent();
        return new Rect(row.getLeft()+tile.getLeft(),row.getTop()+tile.getTop(),
            row.getLeft()+tile.getRight(),row.getTop()+tile.getBottom());
    }

    private static int verify(ViewGroup cards,int width,int expected,int page) {
        for (int i=0;i<cards.getChildCount();i++) {
            ProfileCard card=(ProfileCard)cards.getChildAt(i);
            card.selectPage(page);
            card.positionPages(page);
        }
        cards.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        cards.layout(0,0,width,cards.getMeasuredHeight()); int height=expected;
        for (boolean docked:new boolean[]{true,false}) for (int setting=0;setting<SettingChanges.COUNT;setting++) {
            if (ProfileCard.pageFor(setting)!=page) continue;
            int id=ProfileCard.tileId(docked,setting);
            ViewGroup tile=cards.findViewById(id);
            if (height==0) height=tile.getHeight();
            if (tile.getHeight()!=height) throw new AssertionError("Unequal/jumping tile height: "+id);
            for (int i=0;i<tile.getChildCount();i++) {
                View child=tile.getChildAt(i); if (child.getVisibility()!=View.VISIBLE) continue;
                if (child.getTop()<tile.getPaddingTop() || child.getBottom()>height-tile.getPaddingBottom()) throw new AssertionError("Tile content exceeds padding: "+id);
                if (child instanceof TextView) {
                    TextView text=(TextView)child; android.text.Layout layout=text.getLayout();
                    if (layout==null || layout.getHeight()>text.getHeight()-text.getCompoundPaddingTop()-text.getCompoundPaddingBottom()) throw new AssertionError("Clipped text: "+text.getText());
                    if (layout.getLineCount()>0 && (layout.getLineEnd(layout.getLineCount()-1)<text.length() || layout.getEllipsisCount(layout.getLineCount()-1)!=0)) throw new AssertionError("Incomplete text: "+text.getText());
                }
            }
        }
        return height;
    }
}
