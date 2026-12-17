package local.nova.dock;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.Collections;

public final class MainActivity extends Activity {
    private final Handler main=new Handler(Looper.getMainLooper());
    private TextView status,permission;
    private ProfileCard dockCard,handheldCard;
    private Button retry,manualDock,manualHandheld,settingsButton,logButton;
    private LinearLayout manualModes;
    private OutputTile dockOutput,handheldOutput;
    private SettingsDialog settings;
    private OutputDialog output;
    private HistoryDialog history;
    private HeaderBar header;
    private AlertDialog access;
    private LinearLayout viewOnlyBanner;
    private Button startBanner;
    private StoppedDialog stopped;
    private boolean resumed;
    private boolean focusSafeNavigation;
    private boolean reopenDeviceDetails;
    private String startFailure="";
    private final PressGate pagePresses=new PressGate();
    private final GamepadVibration vibrationTest=new GamepadVibration(this,main,this::vibrationTileFocused);
    private TilePager tilePager;
    private Button testVibration;
    private PageControls tileControls;
    private int tilePage;
    private final Runnable observer=this::refresh;
    private final Runnable refreshLoop=new Runnable() {
        public void run() {
            if (Store.managed(MainActivity.this) && !DockService.isStopping() && !DockService.isStarting()) DockService.refreshRuntime(MainActivity.this); else DockService.refreshReadOnly(MainActivity.this);
            refresh(); main.postDelayed(this,1500L);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        reopenDeviceDetails=state!=null && state.getBoolean("reopen_device_details");
        LinearLayout page=NativeDialog.column(this); page.setBackgroundColor(NativeDialog.BG); page.setPadding(0,dp(12),0,0);
        header=new HeaderBar(this,"nova/dock",true); header.titleView.setId(R.id.title);
        header.setLeftAction(R.string.action_log,R.id.action_log,this::showLog); header.setRightAction(R.string.action_settings,R.id.action_settings,this::showSettings);
        logButton=header.left; settingsButton=header.right;
        logButton.setContentDescription(getString(R.string.a11y_log)); settingsButton.setContentDescription(getString(R.string.a11y_settings));
        LinearLayout.LayoutParams heading=new LinearLayout.LayoutParams(-1,dp(52)); heading.leftMargin=dp(18); heading.rightMargin=dp(18); page.addView(header,heading);
        viewOnlyBanner=new LinearLayout(this); viewOnlyBanner.setId(R.id.view_only_banner); viewOnlyBanner.setGravity(Gravity.CENTER_VERTICAL); viewOnlyBanner.setPadding(dp(12),dp(8),dp(8),dp(8)); viewOnlyBanner.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        android.graphics.drawable.GradientDrawable warning=NativeDialog.shape(this,0xff453a28,12); warning.setStroke(dp(1),0xff80683f); viewOnlyBanner.setBackground(warning);
        TextView viewOnlyLabel=NativeDialog.text(this,getString(R.string.label_view_only),13,0xffefd29d); viewOnlyLabel.setTypeface(null,Typeface.BOLD); viewOnlyLabel.setPadding(0,0,dp(12),0); viewOnlyBanner.addView(viewOnlyLabel,new LinearLayout.LayoutParams(0,-2,1));
        startBanner=NativeDialog.button(this,R.string.action_start_management,R.id.view_only_start,this::resumeManagement); startBanner.setTextColor(0xffffe6b8); GamepadControls.style(startBanner,0xff655132,0xffedc780,14,0xff78613b); startBanner.setMinHeight(dp(48)); viewOnlyBanner.addView(startBanner,new LinearLayout.LayoutParams(-2,-2));
        LinearLayout.LayoutParams banner=new LinearLayout.LayoutParams(-1,-2); banner.leftMargin=dp(18); banner.rightMargin=dp(18); banner.topMargin=dp(6); page.addView(viewOnlyBanner,banner); viewOnlyBanner.setVisibility(View.GONE);
        ScrollView profileScroll=new ScrollView(this);
        profileScroll.setFillViewport(true);
        LinearLayout root=NativeDialog.column(this);
        root.setPadding(dp(18),0,dp(18),dp(12));
        profileScroll.addView(root);
        page.addView(profileScroll,new LinearLayout.LayoutParams(-1,0,1));

        manualModes=new LinearLayout(this); manualModes.setOrientation(LinearLayout.HORIZONTAL);
        manualDock=NativeDialog.button(this,R.string.mode_docked,R.id.manual_docked,()->selectManual(true));
        manualHandheld=NativeDialog.button(this,R.string.mode_handheld,R.id.manual_handheld,()->selectManual(false));
        manualModes.addView(manualDock,new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams hand=new LinearLayout.LayoutParams(0,-2,1); hand.leftMargin=dp(8); manualModes.addView(manualHandheld,hand); root.addView(manualModes,spaced(10));
        status=NativeDialog.text(this,"",13,NativeDialog.ACCENT); status.setPadding(dp(12),dp(6),dp(12),0); status.setVisibility(View.GONE); root.addView(status);
        retry=NativeDialog.button(this,R.string.action_retry,R.id.action_retry_state,this::retry); retry.setVisibility(View.GONE); root.addView(retry,spaced(6));

        dockOutput=new OutputTile(true,R.id.dock_output,NativeDialog.ACCENT);
        handheldOutput=new OutputTile(false,R.id.handheld_output,0xffbeb1f7);

        LinearLayout profiles=new TileSizing.Cards(this);
        dockCard=new ProfileCard(this,true,setting->changeProfile(true,setting),dockOutput); handheldCard=new ProfileCard(this,false,setting->changeProfile(false,setting),handheldOutput);
        profiles.addView(dockCard,new LinearLayout.LayoutParams(0,-2,1)); LinearLayout.LayoutParams handheld=new LinearLayout.LayoutParams(0,-2,1); handheld.leftMargin=dp(12); profiles.addView(handheldCard,handheld);
        tilePager=new TilePager(this,2,dockCard::pageSpan,this::positionTilePages,step->turnPage(step,false));
        tilePager.setId(R.id.tiles_pager);
        tilePager.addView(profiles,new FrameLayout.LayoutParams(-1,-2));
        root.addView(tilePager,spaced(10));
        permission=NativeDialog.text(this,getString(R.string.access_unavailable),12,0xfff4aaa9); permission.setOnClickListener(v->showAccess()); GamepadControls.style(permission,0,NativeDialog.ACCENT,14); permission.setVisibility(View.GONE); root.addView(permission,spaced(8));
        page.addView(pageControls(),new LinearLayout.LayoutParams(-1,-2));
        tilePage=state==null?0:Math.min(1,Math.max(0,state.getInt("tile_page",0)));
        renderTilePage(false);
        setContentView(page); refresh();
        page.getViewTreeObserver().addOnGlobalFocusChangeListener((before,after)->{
            vibrationTest.reset();
            refreshVibrationTest();
        });
    }

    private FrameLayout pageControls() {
        FrameLayout bar=new FrameLayout(this);
        bar.setPadding(dp(18),dp(2),dp(18),dp(4));
        String version="";
        try { version=getPackageManager().getPackageInfo(getPackageName(),0).versionName; }
        catch (PackageManager.NameNotFoundException ignored) { }
        TextView versionLabel=NativeDialog.text(this,version,10,NativeDialog.MUTED);
        versionLabel.setContentDescription(getString(R.string.format_footer,version));
        bar.addView(versionLabel,new FrameLayout.LayoutParams(-2,-2,Gravity.LEFT|Gravity.CENTER_VERTICAL));
        tileControls=new PageControls(this,2,R.id.tiles_page_previous,R.id.tiles_page_indicator,R.id.tiles_page_next,
            step->turnPage(step,!tilePager.isInTouchMode()));
        bar.addView(tileControls,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));

        testVibration=NativeDialog.button(this,R.string.action_test_vibration,R.id.test_vibration,vibrationTest::testDevice);
        NativeDialog.compactButton(testVibration);
        testVibration.setMinHeight(dp(40));
        testVibration.setMinimumHeight(dp(40));
        testVibration.setFocusable(false);
        testVibration.setOnTouchListener(null);
        bar.addView(testVibration,new FrameLayout.LayoutParams(-2,-2,Gravity.RIGHT|Gravity.CENTER_VERTICAL));
        return bar;
    }

    private void renderTilePage(boolean animate) {
        dockCard.selectPage(tilePage);
        handheldCard.selectPage(tilePage);
        tileControls.select(tilePage,R.string.tiles_page);
        testVibration.setVisibility(tilePage==1?View.VISIBLE:View.INVISIBLE);
        tilePager.show(tilePage,animate);
        refreshVibrationTest();
    }

    private void positionTilePages(double position) {
        float progress=(float)position;
        dockCard.positionPages(progress);
        handheldCard.positionPages(progress);
        tileControls.position(progress);
    }

    private boolean vibrationTileFocused() {
        View focus=getCurrentFocus();
        return tilePage==1 && focus!=null && focus.isShown()
            && (focus.getId()==R.id.dock_vibration || focus.getId()==R.id.handheld_vibration);
    }

    private void refreshVibrationTest() {
        if (testVibration==null) return;
        boolean selected=vibrationTileFocused();
        int label=selected?R.string.action_test_vibration:R.string.hint_select_vibration;
        if (!getString(label).contentEquals(testVibration.getText())) {
            testVibration.setText(label);
            HeaderBar.setKeyIcon(testVibration,selected?R.drawable.ic_key_vibration:R.drawable.ic_device_vibration);
            Drawable icon=testVibration.getCompoundDrawables()[0];
            icon.setTintList(testVibration.getTextColors());
            if (!selected) testVibration.setCompoundDrawables(null,null,icon,null);
            testVibration.setContentDescription(getString(selected?R.string.a11y_test_vibration:R.string.a11y_select_vibration));
        }
        boolean available=vibrationTest.available();
        testVibration.setEnabled(available);
        if (!available) vibrationTest.reset();
    }

    private void turnPage(int step,boolean focusTiles) {
        int next=tilePage+step;
        if (next<0 || next>1) return;
        ProfileCard card=Store.lastDocked(this)?dockCard:handheldCard;
        if (dockCard.hasFocus()) card=dockCard;
        else if (handheldCard.hasFocus()) card=handheldCard;
        int column=card.focusedColumn(tilePage);
        GamepadControls.stop(this);
        vibrationTest.reset();
        tilePage=next;
        renderTilePage(true);
        if (focusTiles) card.focusFirstRow(tilePage,column);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (tileControls==null) return super.dispatchKeyEvent(event);
        int key=event.getKeyCode();
        if (key==KeyEvent.KEYCODE_BUTTON_L1 || key==KeyEvent.KEYCODE_BUTTON_R1) {
            boolean gamepad=event.isFromSource(InputDevice.SOURCE_GAMEPAD)
                || event.getDevice()!=null && event.getDevice().supportsSource(InputDevice.SOURCE_GAMEPAD);
            boolean active=gamepad && resumed && hasWindowFocus();
            if (pagePresses.key(key,event.getAction(),event.getDeviceId(),event.getDownTime(),
                    event.getRepeatCount(),event.isCanceled(),active)) {
                turnPage(key==KeyEvent.KEYCODE_BUTTON_R1?1:-1,true);
            }
            return true;
        }
        return vibrationTest.key(event) || super.dispatchKeyEvent(event);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("tile_page",tilePage);
        state.putBoolean("reopen_device_details",reopenDeviceDetails || settings!=null && settings.deviceDetailsVisible());
    }
    private void showSettings() {
        if (settings!=null && settings.panel.dialog.isShowing()) return;
        settings=new SettingsDialog(this,getCurrentFocus()==null?settingsButton:getCurrentFocus());
    }
    private void showLog() {
        if (history!=null && history.panel.dialog.isShowing()) return;
        history=new HistoryDialog(this,getCurrentFocus()==null?logButton:getCurrentFocus());
    }
    private void showOutput(boolean docked,View returnFocus) {
        if (!UiPolicy.editable(this)) return;
        output=new OutputDialog(this,returnFocus,docked,OutputProfiles.get(this,docked));
    }
    void saveOutput(boolean docked,OutputSpec selected) {
        if (!UiPolicy.editable(this)) return;
        try {
            OutputSpec before=OutputProfiles.get(this,docked);
            if (!before.equals(selected)) {
                OutputProfiles.save(this,docked,selected);
                Store.event(this,"output_saved",docked?"1":"0",before.aspect.name(),before.presetCode(),selected.aspect.name(),selected.presetCode());
            }
            if (Store.state(this).activeProfile(docked)) DockService.changeOutput(this,docked,selected);
            refresh();
        }
        catch (Exception e) { Toast.makeText(this,AppText.error(this,e),Toast.LENGTH_LONG).show(); }
    }
    void setAutomatic(boolean enabled) {
        if (!UiPolicy.editable(this)) { if (settings!=null) settings.refresh(); return; }
        if (enabled && !ready()) { showAccess(); if (settings!=null) settings.refresh(); return; }
        DockService.automatic(this,enabled); Store.event(this,"auto_changed",enabled?"1":"0");
        if (enabled) requestNotificationPermission(); refresh();
    }
    private boolean ready() { ViewSnapshot state=DockService.snapshot(); return state!=null && state.supported && state.permitted; }
    private void selectManual(boolean docked) {
        if (!UiPolicy.editable(this)) return;
        if (!ready()) { showAccess(); return; }
        DockService.manual(this,docked); requestNotificationPermission(); refresh();
    }
    private void changeProfile(boolean docked,int setting) {
        if (!UiPolicy.editable(this)) return;
        try {
            Profile before=Profiles.get(this,docked); boolean active=Store.state(this).activeProfile(docked);
            RuntimeSettings live=runtimeSettings(docked,active); int oldValue=active?live.value(before,setting):before.intValue(setting);
            Profile selected=active?before.next(setting,oldValue,live.value(before,Profile.PERFORMANCE)):before.next(setting);
            if (selected==before) return; Profiles.save(this,selected);
            Store.event(this,"profile_saved",docked?"1":"0",Integer.toString(setting),Integer.toString(oldValue),Integer.toString(selected.intValue(setting)),Integer.toString(before.fan),Integer.toString(selected.fan),active && live.customFan(before)?"1":"0");
            if (active) DockService.change(this,selected,setting);
            refresh();
        } catch (Exception e) { Toast.makeText(this,AppText.error(this,e),Toast.LENGTH_LONG).show(); }
    }
    private void refresh() {
        if (manualModes==null) return;
        boolean managed=Store.managed(this),docked=Store.lastDocked(this);
        boolean editable=UiPolicy.editable(this),busy=DockService.isStopping() || DockService.isStarting();
        refreshVibrationTest();
        manualModes.setVisibility(editable && !Store.enabled(this)?View.VISIBLE:View.GONE); boolean selected=Store.manualDocked(this); manualDock.setSelected(selected); manualHandheld.setSelected(!selected);
        manualDock.setEnabled(editable); manualHandheld.setEnabled(editable);
        viewOnlyBanner.setVisibility(!managed && Store.viewOnlyAcknowledged(this)?View.VISIBLE:View.GONE); startBanner.setEnabled(DockService.canResume(this));
        for (GlobalChanges.Key key:new GlobalChanges.Key[]{GlobalChanges.Key.SCREEN_OFF,GlobalChanges.Key.SHOW_REFRESH}) {
            GlobalChanges.Result failure=DockService.takeGlobalError(key);
            if (failure!=null) Toast.makeText(this,AppText.error(this,failure.error,failure.detail),Toast.LENGTH_LONG).show();
        }
        ViewSnapshot state=DockService.snapshot();
        boolean profileError="error".equals(Store.statusCode(this)),waiting="waiting".equals(Store.statusCode(this));
        boolean globalError=state!=null && state.globalError!=null;
        String problem=!startFailure.isEmpty()?startFailure:!managed || busy?UiPolicy.reason(this):profileError || waiting?AppStatus.text(this):globalError?AppText.error(this,state.globalError,""):"";
        status.setText(problem);
        status.setTextColor(!busy && (profileError || globalError || !startFailure.isEmpty() || state!=null && (!state.supported || !state.permitted))?0xfff4aaa9:NativeDialog.ACCENT); status.setVisibility(problem.isEmpty()?View.GONE:View.VISIBLE);
        retry.setText(managed?R.string.action_retry:R.string.action_refresh);
        retry.setVisibility(!busy && (profileError && managed || globalError || !managed && !problem.isEmpty())?View.VISIBLE:View.GONE);
        dockCard.setReadOnly(!editable); handheldCard.setReadOnly(!editable);
        dockOutput.update(state,editable && docked); handheldOutput.update(state,editable && !docked);
        RuntimeSettings live=runtimeSettings(docked,editable); dockCard.update(Profiles.get(this,true),editable && docked,live); handheldCard.update(Profiles.get(this,false),editable && !docked,live);
        permission.setVisibility(state!=null && (!state.permitted || !state.supported)?View.VISIBLE:View.GONE);
        if (settings!=null && settings.panel.dialog.isShowing()) settings.refresh();
        if (output!=null && output.panel.dialog.isShowing()) output.refreshLive();
        updateStoppedChoice();
    }
    private void retry() {
        if (!UiPolicy.editable(this)) { startFailure=""; DockService.refreshReadOnly(this,true); return; }
        if ("error".equals(Store.statusCode(this))) DockService.start(this,DockService.REAPPLY); else DockService.refresh(this);
    }
    private void resumeManagement() {
        if (Store.managed(this) || !DockService.canResume(this)) return;
        try { startFailure=""; DockService.resume(this); requestNotificationPermission(); }
        catch (Exception error) { startFailure=AppText.error(this,error); }
        refresh();
    }
    private void chooseViewOnly(long generation) {
        if (!Store.acknowledgeViewOnly(this,generation)) { refresh(); return; }
        focusSafeNavigation=true;
        dismissStopped(); refresh();
        logButton.post(this::focusReadOnlyNavigation);
    }
    private void focusReadOnlyNavigation() {
        if (focusSafeNavigation && resumed && !Store.managed(this) && Store.viewOnlyAcknowledged(this) && logButton.hasWindowFocus() && logButton.isShown()) {
            focusSafeNavigation=false; logButton.setFocusableInTouchMode(true); logButton.requestFocus();
        }
    }
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused) {
            pagePresses.reset();
            if (tilePager!=null) tilePager.finishMovement();
        } else if (logButton!=null) focusReadOnlyNavigation();
        refreshVibrationTest();
    }
    private void updateStoppedChoice() {
        if (!resumed || isFinishing() || isDestroyed()) return;
        if (Store.managed(this) || Store.viewOnlyAcknowledged(this)) { dismissStopped(); return; }
        long generation=Store.stopGeneration(this);
        if (stopped==null || stopped.generation!=generation || !stopped.isShowing()) {
            dismissStopped(); closeDialogs(); GamepadControls.stop(this);
            stopped=new StoppedDialog(this,generation,()->chooseViewOnly(generation),()->{
                if (generation==Store.stopGeneration(this) && !Store.managed(this)) resumeManagement();
            });
        }
        String code=Store.statusCode(this),reason=!startFailure.isEmpty()?startFailure:UiPolicy.reason(this);
        if (reason.isEmpty() && !DockService.canResume(this)) reason=getString(R.string.status_reading_device);
        stopped.update("stopped".equals(code) || "restored".equals(code)?R.string.stopped_title:R.string.not_running_title,reason,DockService.canResume(this));
        if (!stopped.isShowing()) stopped.show();
    }
    private void dismissStopped() {
        if (stopped!=null) { stopped.dismiss(); stopped=null; if (resumed) GamepadControls.attach(this,header,this::onBackPressed); }
    }
    private void closeDialogs() {
        if (access!=null) { access.dismiss(); access=null; }
        if (settings!=null) { settings.dismiss(); settings=null; }
        if (output!=null) { output.dismiss(); output=null; }
        if (history!=null) { history.dismiss(); history=null; }
    }
    private RuntimeSettings runtimeSettings(boolean docked,boolean active) {
        ViewSnapshot state=DockService.snapshot(); RuntimeSettings live=new RuntimeSettings(state==null?Collections.emptyMap():state.runtime);
        if (active) for (int setting=0;setting<Profile.COUNT;setting++) {
            SettingChanges.Request target=DockService.profileTarget(docked,setting);
            if (target!=null) live.pending(setting,target.profile.intValue(setting));
        }
        return live;
    }
    private void showAccess() {
        ViewSnapshot state=DockService.snapshot();
        if (state==null) { DockService.refresh(this); return; }
        if (access!=null && access.isShowing()) return;
        View returnFocus=settings!=null && settings.panel.dialog.isShowing()?settings.panel.dialog.getCurrentFocus():getCurrentFocus();
        HeaderAlertDialog info=new HeaderAlertDialog(this,R.string.dialog_access_title,returnFocus);
        info.builder.setMessage(state.supported?R.string.dialog_access_message:R.string.dialog_unsupported_message);
        info.dismissed=()->{ if (access==info.dialog) access=null; }; access=info.show(false,-1);
    }
    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},1);
    }
    @Override public void onResume() {
        super.onResume(); resumed=true; focusSafeNavigation=!Store.managed(this) && Store.viewOnlyAcknowledged(this); GamepadControls.attach(this,header,this::onBackPressed); DockService.observe(observer);
        if (UiPolicy.editable(this)) DockService.start(this,null);
        if (Store.managed(this)) DockService.refresh(this); else DockService.refreshReadOnly(this,true);
        main.post(refreshLoop); refresh(); focusReadOnlyNavigation();
        if (reopenDeviceDetails) {
            reopenDeviceDetails=false;
            if (UiPolicy.editable(this) || Store.viewOnlyAcknowledged(this)) {
                showSettings();
                settings.showDeviceDetails();
            }
        }
    }
    @Override public void onPause() {
        resumed=false; focusSafeNavigation=false;
        reopenDeviceDetails=settings!=null && settings.deviceDetailsVisible();
        pagePresses.reset();
        vibrationTest.reset();
        GamepadControls.stop(this);
        main.removeCallbacks(refreshLoop); DockService.unobserve(observer);
        dismissStopped(); closeDialogs(); super.onPause();
    }
    private final class OutputTile extends LinearLayout {
        private final TextView primary,secondary,hint;
        private final ImageView icon;
        private final boolean docked;
        private final int accent;
        OutputTile(boolean docked,int id,int accent) {
            super(MainActivity.this); setId(id); setOrientation(VERTICAL); setGravity(Gravity.CENTER);
            int inset=dp(ProfileCard.TILE_INSET),padding=dp(ProfileCard.TILE_PADDING);
            setPadding(inset,padding,inset,padding); setMinimumHeight(dp(ProfileCard.TILE_MIN_HEIGHT));
            this.docked=docked; this.accent=accent; GamepadControls.style(this,0xf228383b,accent,15); setOnClickListener(v->showOutput(docked,this));
            icon=new ImageView(MainActivity.this); icon.setImageResource(R.drawable.ic_output); icon.setImageTintList(android.content.res.ColorStateList.valueOf(accent)); icon.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            int iconSize=dp(ProfileCard.TILE_ICON);
            addView(icon,new LinearLayout.LayoutParams(iconSize,iconSize));
            primary=NativeDialog.text(MainActivity.this,getString(R.string.status_updating),14,NativeDialog.TEXT); primary.setTypeface(null,Typeface.BOLD); primary.setGravity(Gravity.CENTER); primary.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams label=new LinearLayout.LayoutParams(-1,-2); label.topMargin=dp(ProfileCard.VALUE_GAP); addView(primary,label);
            secondary=NativeDialog.text(MainActivity.this,"",9,NativeDialog.MUTED); secondary.setGravity(Gravity.CENTER); secondary.setPadding(0,dp(3),0,0); secondary.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); addView(secondary,new LinearLayout.LayoutParams(-1,-2));
            hint=NativeDialog.text(MainActivity.this,"",9,NativeDialog.MUTED); hint.setGravity(Gravity.CENTER); hint.setPadding(0,dp(3),0,0); hint.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); addView(hint,new LinearLayout.LayoutParams(-1,-2));
            setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View host,AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host,info);
                    boolean editable=UiPolicy.editable(MainActivity.this);
                    info.setClassName(editable?Button.class.getName():TextView.class.getName());
                    if (!editable) { info.setEnabled(false); info.setClickable(false); info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK); }
                }
            });
        }
        void update(ViewSnapshot state,boolean active) {
            boolean editable=UiPolicy.editable(MainActivity.this);
            setActivated(!editable); setClickable(editable); setFocusable(true);
            primary.setTextColor(editable?NativeDialog.TEXT:NativeDialog.DISABLED_TEXT);
            secondary.setTextColor(editable?NativeDialog.MUTED:NativeDialog.DISABLED_TEXT);
            icon.setImageTintList(android.content.res.ColorStateList.valueOf(editable?accent:NativeDialog.DISABLED_ICON));
            OutputSpec saved=OutputProfiles.get(MainActivity.this,docked);
            SettingChanges.Request target=active?DockService.profileTarget(docked,SettingChanges.OUTPUT):null;
            GlobalSettings.Snapshot actual=state!=null && state.globalError==null?state.globals:null;
            String value,resolution,detail="",summary;
            if (target!=null) {
                value=GlobalText.savedPrimary(MainActivity.this,target.output); resolution=GlobalText.savedSecondary(target.output); summary=GlobalText.savedSummary(MainActivity.this,target.output); detail=getString(R.string.applying);
            } else if (active && actual!=null) {
                value=GlobalText.compactPrimary(MainActivity.this,actual); resolution=GlobalText.compactSecondary(actual); summary=GlobalText.summary(MainActivity.this,actual);
                if (!saved.matches(actual.aspect,actual.preset)) detail=getString(R.string.saved_value,GlobalText.savedSummary(MainActivity.this,saved));
            } else if (active) {
                value=getString(R.string.value_unknown); resolution=""; summary=value; detail=getString(R.string.saved_value,GlobalText.savedSummary(MainActivity.this,saved));
            } else { value=GlobalText.savedPrimary(MainActivity.this,saved); resolution=GlobalText.savedSecondary(saved); summary=GlobalText.savedSummary(MainActivity.this,saved); }
            primary.setText(value); secondary.setText(resolution); secondary.setVisibility(resolution.isEmpty()?GONE:VISIBLE); hint.setText(detail); hint.setVisibility(detail.isEmpty()?GONE:VISIBLE);
            if (!UiPolicy.editable(MainActivity.this) && !active) summary=getString(R.string.saved_value,summary);
            setContentDescription(getString(docked?R.string.mode_docked:R.string.mode_handheld)+" · "+getString(R.string.setting_output_mode)+": "+summary+(detail.isEmpty()?"":". "+detail));
        }
    }
    private int dp(int value) { return NativeDialog.dp(this,value); }
    private LinearLayout.LayoutParams spaced(int top) { LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2); params.topMargin=dp(top); return params; }
}
