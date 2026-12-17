package local.nova.dock;

import android.app.AlertDialog;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

final class SettingsDialog {
    private static final int[] PAGE_TITLES={R.string.settings_general,R.string.settings_devices};
    private enum LeftAction { NONE, RESTORE, BACK }

    private final MainActivity owner;
    final NativeDialog panel;
    private final Switch automatic,boot,screen,refresh;
    private final Button language,checkUpdates,retry;
    private final ScrollView[] pages;
    private final TilePager pager;
    private final PageControls pageControls;
    private final View deviceRow;
    private final ControllerSettings controller;
    private final TextView error;
    private final PressGate shoulders=new PressGate();
    private final long[] pending=new long[GlobalChanges.Key.values().length];
    private boolean refreshing;
    private LeftAction leftAction=LeftAction.NONE;
    private int page;
    private double position;
    private boolean showingDetails;
    private AlertDialog child;
    private UpdatesDialog updates;
    SettingsDialog(MainActivity owner,View returnFocus) {
        this.owner=owner; panel=new NativeDialog(owner,R.string.dialog_settings_title,returnFocus,true);
        panel.dismissed=this::closeChildren;
        ScrollView general=new ScrollView(owner); LinearLayout body=NativeDialog.column(owner); general.addView(body);
        automatic=NativeDialog.settingsSwitch(owner,R.string.label_auto_switch,R.id.toggle_automatic); body.addView(automatic,row(0));
        boot=NativeDialog.settingsSwitch(owner,R.string.label_start_on_boot,R.id.toggle_start_on_boot); body.addView(boot,row(6));
        screen=NativeDialog.settingsSwitch(owner,R.string.label_screen_off,R.id.toggle_screen_off); screen.setContentDescription(owner.getString(R.string.a11y_screen_off)); body.addView(screen,row(6));
        refresh=NativeDialog.settingsSwitch(owner,R.string.label_show_refresh_rate,R.id.toggle_show_refresh); body.addView(refresh,row(6));
        automatic.setOnCheckedChangeListener((button,checked)->{ if (!refreshing) owner.setAutomatic(checked); });
        boot.setOnCheckedChangeListener((button,checked)->{ if (!refreshing) { if (UiPolicy.editable(owner)) { Store.startOnBoot(owner,checked); Store.event(owner,"boot_changed",checked?"1":"0"); } else refresh(); } });
        screen.setOnCheckedChangeListener((button,checked)->{ if (!refreshing) change(GlobalChanges.Key.SCREEN_OFF,checked); });
        refresh.setOnCheckedChangeListener((button,checked)->{ if (!refreshing) change(GlobalChanges.Key.SHOW_REFRESH,checked); });
        language=NativeDialog.button(owner,R.string.label_language,R.id.language,this::language); NativeDialog.compactButton(language); body.addView(language,row(8));
        checkUpdates=NativeDialog.button(owner,R.string.action_check_updates,R.id.action_check_updates,this::updates);
        checkUpdates.setFocusableInTouchMode(true); NativeDialog.compactButton(checkUpdates); body.addView(checkUpdates,row(8));
        error=NativeDialog.text(owner,"",12,0xfff4aaa9); error.setPadding(dp(12),0,dp(12),0); body.addView(error,row(8));
        retry=NativeDialog.button(owner,R.string.action_refresh,R.id.action_refresh_settings,this::refreshDevice); NativeDialog.compactButton(retry); body.addView(retry,row(6));
        if (GipPad.AVAILABLE) {
            ScrollView devices=new ScrollView(owner);
            LinearLayout rows=NativeDialog.column(owner);
            deviceRow=ControllerSettings.deviceRow(owner,this::showDeviceDetails);
            rows.addView(deviceRow,row(0));
            devices.addView(rows);
            pages=new ScrollView[]{general,devices};
            pager=new TilePager(owner,pages.length,this::pageWidth,this::positionPages,this::turnPage);
            for (ScrollView scroll:pages) {
                scroll.setFocusable(false);
                pager.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
            }
            pager.addOnLayoutChangeListener((view,l,t,r,b,oldL,oldT,oldR,oldB)->positionPages(position));
            panel.root.addView(pager,paneParams());

            controller=new ControllerSettings(owner,this::refresh);
            controller.setVisibility(View.GONE);
            panel.root.addView(controller,paneParams());

            pageControls=new PageControls(owner,pages.length,R.id.settings_page_previous,R.id.settings_page_indicator,
                R.id.settings_page_next,this::turnPage);
            LinearLayout.LayoutParams navigation=new LinearLayout.LayoutParams(-2,-2);
            navigation.gravity=Gravity.CENTER_HORIZONTAL; navigation.topMargin=dp(8);
            panel.root.addView(pageControls,navigation);
            panel.backAction=this::back;
            renderPage(false);
        } else {
            pages=null;
            pager=null;
            pageControls=null;
            deviceRow=null;
            controller=null;
            panel.root.addView(general,paneParams());
        }
        refresh(); panel.show(true,UiPolicy.editable(owner)?automatic:language); refreshDevice();
        if (pager!=null) {
            panel.dialog.setOnKeyListener((dialog,key,event)->shoulderKey(key,event));
            panel.root.getViewTreeObserver().addOnWindowFocusChangeListener(focused->{
                if (!focused) { shoulders.reset(); pager.finishMovement(); }
            });
        }
    }
    private int pageWidth() { return pager.getWidth(); }
    private void positionPages(double value) {
        position=value;
        int width=pageWidth();
        for (int i=0;i<pages.length;i++) pages[i].setTranslationX((float)((i-value)*width));
        pageControls.position(value);
    }
    private void renderPage(boolean animate) {
        for (int i=0;i<pages.length;i++) {
            boolean current=i==page;
            pages[i].setDescendantFocusability(current?ViewGroup.FOCUS_AFTER_DESCENDANTS:ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            pages[i].setImportantForAccessibility(current?View.IMPORTANT_FOR_ACCESSIBILITY_AUTO:View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        }
        panel.setTitle(PAGE_TITLES[page]);
        pageControls.select(page,R.string.settings_page);
        pager.show(page,animate);
    }
    private boolean shoulderKey(int key,KeyEvent event) {
        if (key!=KeyEvent.KEYCODE_BUTTON_L1 && key!=KeyEvent.KEYCODE_BUTTON_R1) return false;
        InputDevice device=event.getDevice();
        boolean gamepad=event.isFromSource(InputDevice.SOURCE_GAMEPAD) || device!=null && device.supportsSource(InputDevice.SOURCE_GAMEPAD);
        if (shoulders.key(key,event.getAction(),event.getDeviceId(),event.getDownTime(),event.getRepeatCount(),
            event.isCanceled(),gamepad && !showingDetails && panel.root.hasWindowFocus())) turnPage(key==KeyEvent.KEYCODE_BUTTON_R1?1:-1);
        return true;
    }
    private void turnPage(int step) {
        int next=page+step;
        if (showingDetails || next<0 || next>=pages.length) return;
        GamepadControls.stop(panel.dialog);
        shoulders.reset();
        page=next;
        renderPage(true);
        focus(page==1?deviceRow:automatic.isEnabled()?automatic:language);
    }
    boolean deviceDetailsVisible() { return showingDetails && panel.dialog.isShowing(); }
    void showDeviceDetails() {
        if (controller==null || showingDetails) return;
        GamepadControls.stop(panel.dialog);
        shoulders.reset();
        showingDetails=true;
        page=1;
        pager.finishMovement();
        pager.setVisibility(View.GONE);
        pageControls.setVisibility(View.GONE);
        controller.setVisibility(View.VISIBLE);
        panel.setTitle(R.string.device_8bitdo_title);
        refresh();
        focus(controller.firstControl(panel.close));
    }
    private void back() {
        if (!showingDetails) { panel.dialog.cancel(); return; }
        GamepadControls.stop(panel.dialog);
        shoulders.reset();
        showingDetails=false;
        controller.setVisibility(View.GONE);
        pager.setVisibility(View.VISIBLE);
        pageControls.setVisibility(View.VISIBLE);
        renderPage(false);
        refresh();
        focus(deviceRow);
    }
    private void focus(View focus) {
        focus.setFocusableInTouchMode(true);
        focus.requestFocus();
    }
    private void refreshDevice() { if (Store.managed(owner)) DockService.refresh(owner); else DockService.refreshReadOnly(owner,true); }
    private void change(GlobalChanges.Key key,boolean value) {
        if (!UiPolicy.editable(owner)) { refresh(); return; }
        try { pending[key.ordinal()]=DockService.global(owner,key,value,null).revision; refresh(); }
        catch (Exception e) { Toast.makeText(owner,AppText.error(owner,e),Toast.LENGTH_LONG).show(); refresh(); }
    }
    void refresh() {
        if (automatic==null) return;
        boolean editable=UiPolicy.editable(owner);
        LeftAction next=showingDetails?LeftAction.BACK:editable?LeftAction.RESTORE:LeftAction.NONE;
        if (leftAction!=next) {
            leftAction=next;
            if (next==LeftAction.BACK) panel.setLeftAction(R.string.action_settings_back,R.id.device_details_back,this::back);
            else if (next==LeftAction.RESTORE) panel.setLeftHoldAction(R.string.action_restore,R.id.action_restore_settings,this::restore);
            else panel.clearLeftAction();
        }
        for (GlobalChanges.Key key:GlobalChanges.Key.values()) {
            long revision=pending[key.ordinal()];
            if (revision!=0 && DockService.globalAcknowledged(key,revision)) {
                pending[key.ordinal()]=0;
            }
        }
        ViewSnapshot state=DockService.snapshot();
        boolean ready=state!=null && state.supported && state.permitted && state.globals!=null && state.globalError==null;
        refreshing=true;
        automatic.setChecked(Store.enabled(owner)); boot.setChecked(Store.startOnBoot(owner));
        automatic.setEnabled(editable && state!=null && state.supported && state.permitted); boot.setEnabled(editable);
        GlobalChanges.Request screenTarget=editable?DockService.globalTarget(GlobalChanges.Key.SCREEN_OFF):null,refreshTarget=editable?DockService.globalTarget(GlobalChanges.Key.SHOW_REFRESH):null;
        screen.setChecked(screenTarget!=null?screenTarget.value:state==null || state.globals==null || state.globals.screenOff);
        refresh.setChecked(refreshTarget!=null?refreshTarget.value:state!=null && state.globals!=null && state.globals.showRefresh);
        screen.setEnabled(editable && ready); refresh.setEnabled(editable && ready);
        refreshing=false;
        if (showingDetails) controller.refresh(editable,ready);
        String selected=AppText.language(owner);
        language.setText(owner.getString(R.string.label_language)+" · "+owner.getString("ru".equals(selected)?R.string.language_russian:"en".equals(selected)?R.string.language_english:R.string.language_system));
        error.setText(state!=null && state.globalError!=null?AppText.error(owner,state.globalError,""):"");
        error.setVisibility(state!=null && state.globalError!=null?View.VISIBLE:View.GONE); retry.setVisibility(error.getVisibility());
        if (updates!=null) updates.refreshPolicy();
    }
    private void language() {
        if (child!=null && child.isShowing()) return;
        String[] codes={"system","ru","en"}; String selected=AppText.language(owner); int current=0;
        for (int i=0;i<codes.length;i++) if (codes[i].equals(selected)) current=i;
        String[] labels={owner.getString(R.string.language_system),owner.getString(R.string.language_russian),owner.getString(R.string.language_english)};
        HeaderAlertDialog chooser=new HeaderAlertDialog(owner,R.string.dialog_language_title,language);
        chooser.builder.setSingleChoiceItems(labels,current,(dialog,index)->{
            try { AppText.setLanguage(owner,codes[index]); }
            catch (Exception error) { Toast.makeText(owner,AppText.error(owner,error),Toast.LENGTH_LONG).show(); }
            dialog.dismiss(); refresh();
        });
        chooser.dismissed=()->{ if (child==chooser.dialog) child=null; }; child=chooser.show(true,current);
    }
    private void restore() {
        if (!UiPolicy.editable(owner)) { refresh(); return; }
        DockService.restore(owner); panel.dialog.dismiss();
    }
    private void updates() {
        if (updates==null) updates=new UpdatesDialog(owner,checkUpdates,()->updates=null);
    }
    private void closeChildren() {
        if (child!=null) child.dismiss();
        if (updates!=null) updates.dismiss();
    }
    void dismiss() { closeChildren(); panel.dialog.dismiss(); }
    private LinearLayout.LayoutParams row(int topMargin) {
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2); params.topMargin=dp(topMargin); return params;
    }
    private LinearLayout.LayoutParams paneParams() {
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,0,1); params.topMargin=dp(8); return params;
    }
    private int dp(int value) { return NativeDialog.dp(owner,value); }
}
