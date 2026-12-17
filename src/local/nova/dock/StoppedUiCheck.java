package local.nova.dock;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Instrumentation;
import android.app.LocaleManager;
import android.app.UiAutomation;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.LocaleList;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inspector.WindowInspector;
import android.widget.Button;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Switch;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Opt-in UI acceptance for stopped/view-only sessions. Real full Clear/Restore holds
 * are never attempted. Native settings are read/compared, never silently restored;
 * the coordinator owns its external hardware snapshot and final restoration.
 */
final class StoppedUiCheck {
    private interface Ui<T> { T get() throws Exception; }
    private static final long LIMIT_MS=120_000L;
    private final Instrumentation instrumentation;
    private final Context context;
    private final boolean successfulResume,persistOnly;
    private final StringBuffer report=new StringBuffer();
    private volatile String phase="prepare";
    private volatile boolean cancelled;
    private UiAutomation automation;
    private MainActivity activity;
    private View mainRoot;
    private Map<String,Object> originalPreferences,readonlyPreferences;
    private LocaleList originalLocales;
    private Map<String,String> readonlyNative;
    private String readonlyHistory;
    private boolean originalAutomatic,originalManual;

    private StoppedUiCheck(Instrumentation instrumentation,boolean resume,boolean persist) {
        this.instrumentation=instrumentation; context=instrumentation.getTargetContext();
        successfulResume=resume; persistOnly=persist;
    }
    static void run(Instrumentation instrumentation,boolean resume,boolean persist) {
        StoppedUiCheck check=new StoppedUiCheck(instrumentation,resume,persist);
        FutureTask<Throwable> task=new FutureTask<>(()->{
            Throwable failure=null;
            try { check.exercise(); } catch (Throwable error) { failure=error; }
            finally {
                if (!check.cancelled) try { check.restore(); }
                catch (Throwable error) {
                    check.report.append("fixtureRestore=FAIL; ").append(error).append('\n');
                    if (failure==null) failure=error; else failure.addSuppressed(error);
                }
            }
            return failure;
        });
        Thread worker=new Thread(task,"NovaStoppedUiCheck"); worker.setDaemon(true); worker.start();
        int result=Activity.RESULT_OK;
        try {
            Throwable failure=task.get(LIMIT_MS,TimeUnit.MILLISECONDS);
            if (failure!=null) {
                result=Activity.RESULT_CANCELED;
                check.report.append("StoppedUi=FAIL; phase=").append(check.phase).append("; ").append(failure).append('\n');
            } else check.report.append("StoppedUi=PASS\n");
        } catch (TimeoutException error) {
            result=Activity.RESULT_CANCELED; check.cancelled=true; task.cancel(true);
            check.report.append("StoppedUi=TIMEOUT; phase=").append(check.phase)
                .append("; no further UI input; coordinator restores external state\n");
        } catch (Throwable error) {
            result=Activity.RESULT_CANCELED; check.cancelled=true; task.cancel(true);
            check.report.append("StoppedUi=FAIL; phase=").append(check.phase).append("; ").append(error).append('\n');
        }
        Bundle bundle=new Bundle(); bundle.putString("stream",check.report.toString()); instrumentation.finish(result,bundle);
    }

    private void exercise() throws Exception {
        originalPreferences=preferences();
        LocaleManager locales=context.getSystemService(LocaleManager.class);
        require(locales!=null,"Android per-app locales unavailable"); originalLocales=locales.getApplicationLocales();
        originalAutomatic=Store.managed(context)?Store.enabled(context):Store.prefs(context).getBoolean("resume_automatic",Store.enabled(context));
        originalManual=Store.manualDocked(context);
        if (persistOnly) {
            require(!Store.managed(context) && Store.viewOnlyAcknowledged(context),"Persistence stage requires an already stopped, acknowledged session");
            readonlyNative=nativeState(); readonlyPreferences=protectedPreferences(); readonlyHistory=history();
            launch(); connectInput(); waitBanner(); require(!overlayShown(),"Process/reopen lost acknowledged View-only choice");
            readOnly("persisted process launch");
            report.append("StoppedPersistence=PASS; pre-existing acknowledged choice survived process launch; no management/FGS\n");
            return;
        }
        mark("stop.beforeLaunch");
        // Stop before opening Main: its existing managed session may have a live
        // manual override that a cold management restart would otherwise replace.
        if (Store.managed(context) || DockService.isStarting() || DockService.isStopping()) DockService.start(context,DockService.STOP);
        settledStop();
        require(Store.manualDocked(context)==originalManual,"Stop changed the previous manual selection");
        require(Store.prefs(context).getBoolean("resume_automatic",originalAutomatic)==originalAutomatic,"Stop lost the previous automatic choice");
        readonlyNative=nativeState();
        freshPromptFixture();
        DockService.refreshReadOnly(context,true);
        waitFor(()->{
            ViewSnapshot state=DockService.snapshot();
            return DockService.canResume(context) || state!=null && (!state.supported || !state.permitted || state.globalError!=null);
        },10000,"Stopped read did not publish readiness");
        Map<String,Object> beforeLaunch=protectedPreferences(); launch(); connectInput();
        View overlay=waitOverlay(); overlayIsolation(overlay);
        require(beforeLaunch.equals(protectedPreferences()),"Opening/reading the stopped overlay changed saved preferences");
        require(readonlyNative.equals(nativeState()),"Opening/reading the stopped overlay changed native settings");
        mark("overlay.startKeyChoosesViewOnly");
        repeatedKey(KeyEvent.KEYCODE_BUTTON_START); waitBanner(); safeDismissFocus(); baseline();
        orphan(KeyEvent.KEYCODE_BUTTON_START); orphan(KeyEvent.KEYCODE_BUTTON_A);
        require(ui(this::activeRoot)==mainRoot,"An old overlay release opened a parent action");
        readOnly("Start shortcut dismissal and late releases");

        mark("viewOnly.readSurfaces"); readSurfaces();
        mark("viewOnly.recreate"); recreate(); waitBanner(); safeDismissFocus();
        require(!overlayShown(),"Activity recreation re-prompted an acknowledged choice"); readOnly("activity recreate");
        mark("viewOnly.language"); changeLanguage(); waitBanner();
        require(!overlayShown(),"Language recreation re-prompted an acknowledged choice"); readOnly("language change");
        mark("viewOnly.finishAndReopen"); finishActivity(); launch(); waitBanner();
        require(!overlayShown(),"Activity reopen re-prompted an acknowledged choice"); readOnly("activity reopen");

        // Only the acknowledgement bit is reset for independent input rounds;
        // this fixture reset does not claim to test a new real Stop generation.
        mark("overlay.bKeyChoosesViewOnly"); freshPromptFixture(); recreate(); waitOverlay(); key(KeyEvent.KEYCODE_BUTTON_B); waitBanner(); safeDismissFocus(); baseline(); readOnly("B dismissal");
        mark("overlay.touchChoosesViewOnly"); freshPromptFixture(); recreate(); View touchOverlay=waitOverlay(); tap(required(touchOverlay,R.id.stopped_view_only)); waitBanner(); safeDismissFocus(); baseline(); readOnly("touch View-only choice");
        mark("resume.failureBeforeService"); failedStartup();
        if (successfulResume) realResumeAndBackgroundStop();
        else report.append("SuccessfulResume=NOT_REQUESTED; opt-in stoppedResume=true may legitimately apply the saved profile\n");
        report.append("NativeRestoration=COORDINATOR_OWNED; no native restore writes issued by this helper\n");
    }

    private void overlayIsolation(View overlay) throws Exception {
        mark("overlay.focusAndInputIsolation");
        View overlayWindow=ui(overlay::getRootView);
        View start=required(overlay,R.id.stopped_start),view=required(overlay,R.id.stopped_view_only);
        require(ui(()->overlayWindow.findFocus()==(DockService.canResume(context)?start:view)),"Overlay initial focus does not match canResume");
        List<View> choices=ui(()->focusable(overlay));
        boolean ready=ui(start::isEnabled);
        require(choices.size()==(ready?2:1) && choices.contains(view) && (!ready || choices.contains(start)),"Overlay focus targets must be its available choices only");
        ScrollView scroll=ui(()->first(mainRoot,ScrollView.class)); require(scroll!=null,"Main scrolling viewport missing");
        int before=ui(scroll::getScrollY); View focus=ui(overlayWindow::findFocus);
        axis(1); pause(250); axis(0); pause(120);
        require(ui(()->scroll.getScrollY()==before && overlayWindow.findFocus()==focus),"Overlay RZ input reached Main content/focus");
        for (int code:new int[]{KeyEvent.KEYCODE_DPAD_DOWN,KeyEvent.KEYCODE_DPAD_RIGHT,KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_LEFT}) {
            key(code); require(ui(()->overlayWindow.findFocus()==start || overlayWindow.findFocus()==view),"D-pad focus escaped the two overlay choices");
        }
        for (float[] direction:new float[][]{{1,0},{-1,0},{0,1},{0,-1}}) {
            motion(direction[0],direction[1],0); pause(70); motion(0,0,0); pause(100);
            require(ui(()->overlayWindow.findFocus()==start || overlayWindow.findFocus()==view),"Left-stick focus escaped overlay choices");
        }
        focus(ui(start::isEnabled)?start:view);
        Map<String,Object> preferencesBefore=protectedPreferences();
        for (int code:new int[]{KeyEvent.KEYCODE_BUTTON_A,KeyEvent.KEYCODE_BUTTON_START,KeyEvent.KEYCODE_BUTTON_B,KeyEvent.KEYCODE_BUTTON_SELECT}) {
            long down=SystemClock.uptimeMillis(); rawKey(KeyEvent.ACTION_DOWN,code,0,0,down);
            rawKey(KeyEvent.ACTION_DOWN,code,1,KeyEvent.FLAG_LONG_PRESS,down);
            rawKey(KeyEvent.ACTION_UP,code,0,KeyEvent.FLAG_CANCELED,down); pause(70);
            require(overlayShown() && !Store.managed(context),"Canceled/repeated overlay press performed an action: "+code);
            orphan(code); require(overlayShown() && !Store.managed(context),"Orphan overlay UP performed an action: "+code);
        }
        key(KeyEvent.KEYCODE_BUTTON_SELECT); require(overlayShown(),"Select dismissed the overlay");
        require(preferencesBefore.equals(protectedPreferences()) && !Store.viewOnlyAcknowledged(context),"Canceled/orphan/Select input changed stopped choices");
        tap(required(mainRoot,R.id.action_log));
        require(overlayShown() && !activeRootContains(R.id.journal_list),"Touch outside the card reached the underlying Main action");
        report.append("StoppedOverlay=PASS; two targets; initial focus; Dpad/left-stick trap; RZ/touch isolation; canceled/repeat/orphan keys; Select no-op\n");
    }

    private void readSurfaces() throws Exception {
        Rect banner=ui(()->bounds(requiredUnchecked(mainRoot,R.id.view_only_banner)));
        focus(required(mainRoot,R.id.action_log)); axis(1); pause(220); axis(0); pause(90);
        require(banner.equals(ui(()->bounds(requiredUnchecked(mainRoot,R.id.view_only_banner)))),"View-only banner scrolled with content");
        for (int id:new int[]{R.id.dock_rate,R.id.dock_fan,R.id.dock_performance,R.id.dock_controller,R.id.dock_bypass,R.id.handheld_rate,R.id.handheld_fan,R.id.handheld_performance,R.id.handheld_controller,R.id.handheld_bypass,R.id.dock_output,R.id.handheld_output}) {
            View tile=required(mainRoot,id); require(ui(()->!tile.isClickable()),"Read-only tile is clickable: "+id);
        }
        for (int id:new int[]{R.id.manual_docked,R.id.manual_handheld}) blocked(required(mainRoot,id),"manual "+id);
        View refreshMain=required(mainRoot,R.id.action_retry_state);
        if (ui(refreshMain::isShown)) { focus(refreshMain); tap(refreshMain); readOnly("read-only Main Refresh"); }
        // One stale tile listener bypasses clickable state to verify its owner guard.
        ui(()->{ requiredUnchecked(mainRoot,R.id.handheld_fan).performClick(); return null; }); readOnly("late profile-tile callback");
        key(KeyEvent.KEYCODE_BUTTON_R1);
        waitFor(()->mainShown(R.id.handheld_vibration) && !mainShown(R.id.handheld_rate),4000,"Shoulder navigation did not switch both cards in View-only");
        for (boolean docked:new boolean[]{true,false}) for (int setting=Profile.VIBRATION;setting<Profile.COUNT;setting++) {
            View tile=required(mainRoot,ProfileCard.tileId(docked,setting));
            require(ui(()->tile.isShown() && !tile.isClickable()),"A page two tile is editable in View-only");
        }
        blocked(required(mainRoot,R.id.test_vibration),"View-only vibration test");
        key(KeyEvent.KEYCODE_BUTTON_A); readOnly("read-only page two");
        key(KeyEvent.KEYCODE_BUTTON_L1);
        waitFor(()->mainShown(R.id.handheld_rate) && !mainShown(R.id.handheld_vibration),4000,"Previous shoulder did not return to page one");
        key(KeyEvent.KEYCODE_BUTTON_START); View settings=waitWindow(R.id.language);
        require(ui(()->hiddenOrAbsent(settings,R.id.action_restore_settings)),"Restore remains visible in View-only Settings");
        for (int id:new int[]{R.id.toggle_automatic,R.id.toggle_start_on_boot,R.id.toggle_screen_off,R.id.toggle_show_refresh}) {
            Switch control=(Switch)required(settings,id); require(ui(()->!control.isEnabled()),"Managing/global switch is enabled: "+id);
            // Disabled widgets can still receive a queued OnCheckedChange callback.
            ui(()->{ boolean saved=control.isChecked(); control.setChecked(!saved); control.setChecked(saved); return null; });
            readOnly("late disabled-switch callback "+id);
        }
        View refreshSettings=required(settings,R.id.action_refresh_settings);
        if (ui(refreshSettings::isShown)) { focus(refreshSettings); tap(refreshSettings); readOnly("read-only Settings Refresh"); }
        require(ui(()->requiredUnchecked(settings,R.id.language).isEnabled()),"Language selection is blocked in View-only");
        key(KeyEvent.KEYCODE_BUTTON_SELECT); require(activeRootContains(R.id.language),"Select activated hidden Restore");
        key(KeyEvent.KEYCODE_BUTTON_B); waitMain(); readOnly("Settings inspection");

        key(KeyEvent.KEYCODE_BUTTON_SELECT); View journal=waitWindow(R.id.journal_list);
        require(ui(()->hiddenOrAbsent(journal,R.id.action_clear_log)),"Clear remains visible in View-only Log");
        ListView list=(ListView)required(journal,R.id.journal_list);
        if (ui(()->list.canScrollList(1))) { int first=ui(list::getFirstVisiblePosition); axis(1); pause(180); axis(0); pause(80); require(ui(()->list.getFirstVisiblePosition()!=first || list.getChildCount()>0 && list.getChildAt(0).getTop()<0),"Read-only Log cannot scroll"); }
        key(KeyEvent.KEYCODE_BUTTON_SELECT); require(activeRootContains(R.id.journal_list),"Select activated hidden Clear");
        key(KeyEvent.KEYCODE_BUTTON_B); waitMain(); readOnly("Log inspection");

        // The real editor may survive Stop even though new Main tiles are nonclickable.
        OutputDialog editor=ui(()->new OutputDialog(activity,requiredUnchecked(mainRoot,R.id.handheld_output),false,OutputProfiles.get(context,false)));
        try {
            View root=waitWindow(R.id.output_aspect);
            for (int id:new int[]{R.id.output_aspect,R.id.output_mode,R.id.action_apply_output}) blocked(required(root,id),"read-only output "+id);
            key(KeyEvent.KEYCODE_BUTTON_B); waitMain();
        } finally { ui(()->{ editor.dismiss(); return null; }); }
        readOnly("read-only Output editor");
        report.append("StrictViewOnly=PASS; pinned banner; saved profiles/manual/boot/globals/output blocked; read-only refresh guarded; Clear/Restore hidden; log/language available; stale tile/switch listeners guarded\n");
    }

    private void failedStartup() throws Exception {
        Map<String,String> before=nativeState(); Map<String,Object> protectedBefore=profileAndChoicePreferences();
        DockService.refreshReadOnly(context,true);
        waitFor(()->DockService.canResume(context),8000,"Startup-failure fixture requires a fresh resumable read");
        boolean[] dispatched={false};
        Context denied=new ContextWrapper(context) {
            @Override public ComponentName startForegroundService(Intent intent) { dispatched[0]=true; throw new IllegalStateException("StoppedUiCheck injected startup failure before dispatch"); }
        };
        boolean rejected=false;
        try { DockService.resume(denied); } catch (RuntimeException expected) { rejected=true; }
        require(rejected && dispatched[0],"Startup-failure fixture did not reach its injected pre-dispatch failure");
        waitFor(()->!Store.managed(context) && !DockService.isStarting() && !DockService.isStopping(),6000,"Failed Start left a managed/starting session");
        require(before.equals(nativeState()),"Failed Start changed native settings");
        require(protectedBefore.equals(profileAndChoicePreferences()),"Failed Start changed a profile or previous management choice");
        require(!ownServiceRunning(),"Failed Start created a foreground service");
        // Failure resets acknowledgement; a UI lifecycle must present a real choice.
        recreate(); waitOverlay(); key(KeyEvent.KEYCODE_BUTTON_B); waitBanner(); safeDismissFocus(); baseline(); readOnly("failed Start then View-only");
        report.append("ResumeFailure=PASS; injected before startForegroundService; managed/starting rolled back; previous choices and native settings unchanged; stopped choice remains usable\n");
    }

    private void realResumeAndBackgroundStop() throws Exception {
        mark("resume.explicitA.optIn");
        DockService.refreshReadOnly(context,true);
        waitFor(()->DockService.canResume(context),8000,"Explicit successful resume needs a fresh Retroid read");
        long generation=Store.stopGeneration(context);
        focus(required(mainRoot,R.id.view_only_start)); key(KeyEvent.KEYCODE_BUTTON_A);
        waitFor(()->Store.managed(context) && !DockService.isStarting() && !DockService.isStopping() && "applied".equals(Store.statusCode(context)),16000,"Explicit Start did not settle to an applied session");
        require(Store.enabled(context)==originalAutomatic && Store.manualDocked(context)==originalManual,"Resume changed previous automatic/manual choice");
        require(!mainShown(R.id.view_only_banner) && !overlayShown(),"Successful Start left stopped UI visible");
        report.append("SuccessfulResume=PASS; explicit A; restored automatic=").append(originalAutomatic).append("; manualDocked=").append(originalManual).append("; applying the saved profile may replace temporary native overrides\n");
        Map<String,String> resumedNative=nativeState();
        Set<String> replacedOverrides=new HashSet<>();
        for (String key:resumedNative.keySet()) if (!java.util.Objects.equals(readonlyNative.get(key),resumedNative.get(key))) replacedOverrides.add(key);
        report.append("SuccessfulResumeNativeChanges=").append(replacedOverrides).append("; expected matching-profile application; external coordinator restores prior overrides\n");
        readonlyNative=resumedNative;
        // Open the actual Main-owned editor and change only its local draft.
        focus(required(mainRoot,R.id.handheld_output)); key(KeyEvent.KEYCODE_BUTTON_A);
        View editorRoot=waitWindow(R.id.output_aspect);
        OutputSpec saved=OutputProfiles.get(context,false);
        focus(required(editorRoot,R.id.output_aspect)); key(KeyEvent.KEYCODE_BUTTON_A);
        View aspectRoot=waitList(2); ListView aspects=ui(()->first(aspectRoot,ListView.class));
        selectNativeRow(aspects,saved.aspect==OutputMode.Aspect.FOUR_THREE?1:0);
        key(KeyEvent.KEYCODE_BUTTON_A); waitWindow(R.id.action_apply_output);
        View oldApply=required(editorRoot,R.id.action_apply_output);
        require(ui(oldApply::isEnabled),"Changed local output draft did not enable Apply");
        DockService.start(context,DockService.STOP); settledStop(); waitOverlay(); key(KeyEvent.KEYCODE_BUTTON_B); waitBanner(); baseline();
        require(ui(()->!editorRoot.isAttachedToWindow()),"Stop left the old mutable editor attached");
        ui(()->{ oldApply.performClick(); return null; }); readOnly("stale Output Apply after Stop");
        require(Store.stopGeneration(context)>generation,"A new Stop did not advance its generation");
        // Start once more, then stop while Main is closed, exercising reopen choice.
        DockService.refreshReadOnly(context,true);
        waitFor(()->DockService.canResume(context),8000,"Background-stop fixture requires resumable readiness");
        focus(required(mainRoot,R.id.view_only_start)); key(KeyEvent.KEYCODE_BUTTON_A);
        waitFor(()->Store.managed(context) && !DockService.isStarting() && "applied".equals(Store.statusCode(context)),16000,"Background-stop fixture Start did not settle");
        finishActivity(); DockService.start(context,DockService.STOP); settledStop(); launch(); waitOverlay();
        require(!Store.viewOnlyAcknowledged(context),"New background Stop reused the old acknowledged choice");
        key(KeyEvent.KEYCODE_BUTTON_B); waitBanner(); safeDismissFocus(); baseline(); readOnly("background Stop and reopen");
        report.append("NewStopPrompt=PASS; foreground stale editor and background Stop both re-prompt; acknowledged choice is generation scoped\n");
    }

    private void changeLanguage() throws Exception {
        String current=ui(()->activity.getResources().getConfiguration().getLocales().get(0).getLanguage());
        String target="en".equals(current)?"ru":"en";
        key(KeyEvent.KEYCODE_BUTTON_START); View settings=waitWindow(R.id.language);
        focus(required(settings,R.id.language)); key(KeyEvent.KEYCODE_BUTTON_A);
        View root=waitList(3); ListView list=ui(()->first(root,ListView.class)); focus(list);
        selectNativeRow(list,"ru".equals(target)?1:2);
        Instrumentation.ActivityMonitor monitor=instrumentation.addMonitor(MainActivity.class.getName(),null,false);
        try {
            key(KeyEvent.KEYCODE_BUTTON_A); Activity next=monitor.waitForActivityWithTimeout(6000);
            require(next instanceof MainActivity,"Language change did not recreate Main"); activity=(MainActivity)next; mainRoot=ui(()->activity.getWindow().getDecorView()); waitMain();
        } finally { instrumentation.removeMonitor(monitor); }
        require(target.equals(AppText.language(context)),"Language UI did not persist the selected locale");
        report.append("ViewOnlyLanguage=PASS; selected ").append(target).append(" with Dpad/A; no management restart\n");
    }

    private void selectNativeRow(ListView list,int wanted) throws Exception {
        focus(list); key(KeyEvent.KEYCODE_DPAD_UP);
        int selected=ui(list::getSelectedItemPosition);
        for (int i=0;i<8 && selected==ListView.INVALID_POSITION;i++) { key(KeyEvent.KEYCODE_DPAD_DOWN); selected=ui(list::getSelectedItemPosition); }
        require(selected!=ListView.INVALID_POSITION,"Native list has no controller selection");
        for (int i=0;i<8 && selected!=wanted;i++) { key(selected<wanted?KeyEvent.KEYCODE_DPAD_DOWN:KeyEvent.KEYCODE_DPAD_UP); selected=ui(list::getSelectedItemPosition); }
        require(selected==wanted,"Native D-pad did not reach row "+wanted);
    }
    private void baseline() throws Exception {
        waitFor(()->!DockService.isStarting() && !DockService.isStopping() && !ownServiceRunning(),7000,"Stopped service did not settle");
        if (readonlyNative==null) readonlyNative=nativeState();
        require(readonlyNative.equals(nativeState()),"A stopped input changed native settings before its baseline");
        readonlyPreferences=protectedPreferences(); readonlyHistory=history();
    }
    private void readOnly(String step) throws Exception {
        require(!Store.managed(context) && !DockService.isStarting(),step+": management restarted");
        require(Store.viewOnlyAcknowledged(context),step+": View-only acknowledgement was lost");
        require(readonlyPreferences.equals(protectedPreferences()),step+": saved profile/control preference changed");
        require(readonlyNative.equals(nativeState()),step+": native setting changed");
        require(readonlyHistory.equals(history()),step+": log was cleared or a hidden session wrote events");
        require(!ownServiceRunning(),step+": reading started a foreground service");
        report.append("ReadOnlyInvariant=PASS; ").append(step).append('\n');
    }
    private void safeDismissFocus() throws Exception {
        View start=required(mainRoot,R.id.view_only_start);
        require(ui(()->mainRoot.findFocus()!=start),"Dismissal left focus on the management Start action");
    }
    private void freshPromptFixture() {
        require(!Store.managed(context),"Cannot reset acknowledgement while managed");
        require(Store.prefs(context).edit().putBoolean("view_only_acknowledged",false).commit(),"Could not prepare acknowledgement-only fixture");
    }
    private void settledStop() throws Exception {
        waitFor(()->!Store.managed(context) && !DockService.isStarting() && !DockService.isStopping() && !ownServiceRunning(),10000,"Stop did not quiesce");
    }
    private void blocked(View view,String label) throws Exception { require(ui(()->!view.isShown() || !view.isEnabled() || !view.isClickable()),label+" remains actionable"); }
    private Map<String,Object> protectedPreferences() {
        Map<String,Object> values=preferences(); values.keySet().removeIf(k->k.equals("history") || k.equals("status") || k.startsWith("status_")); return values;
    }
    private Map<String,Object> profileAndChoicePreferences() {
        Map<String,Object> values=protectedPreferences();
        values.keySet().removeIf(k->k.equals("managed") || k.equals("enabled") || k.equals("view_only_acknowledged") || k.equals("stop_generation")); return values;
    }
    private String history() { return Store.prefs(context).getString("history",""); }
    private Map<String,Object> preferences() {
        Map<String,Object> copy=new HashMap<>();
        for (Map.Entry<String,?> entry:Store.prefs(context).getAll().entrySet()) {
            Object value=entry.getValue(); if (value instanceof Set) value=new HashSet<>((Set<?>)value); copy.put(entry.getKey(),value);
        }
        return copy;
    }
    private Map<String,String> nativeState() {
        synchronized (DockService.hardware) {
            Retroid retroid=new Retroid(context); Map<String,String> values=new HashMap<>(retroid.snapshot());
            GlobalSettings.Snapshot global=new GlobalSettings(context,retroid.bridge).read();
            values.put("window",global.window.width+"x"+global.window.height+":"+global.window.overridden);
            values.put("screen_off",global.screenRaw); values.put("refresh_overlay",Boolean.toString(global.showRefresh));
            for (Map.Entry<VendorBridge.DpProperty,String> entry:global.properties.entrySet()) values.put("dp."+entry.getKey().name(),entry.getValue());
            return values;
        }
    }
    @SuppressWarnings("deprecation") private boolean ownServiceRunning() {
        ActivityManager manager=context.getSystemService(ActivityManager.class);
        require(manager!=null,"ActivityManager unavailable");
        for (ActivityManager.RunningServiceInfo service:manager.getRunningServices(50))
            if (service.service.getPackageName().equals(context.getPackageName()) && service.service.getClassName().equals(DockService.class.getName())) return true;
        return false;
    }
    private void restore() throws Exception {
        mark("fixture.restore");
        try {
            if (automation!=null) axis(0);
            if (Store.managed(context) || DockService.isStarting() || DockService.isStopping()) DockService.start(context,DockService.STOP);
            settledStop(); finishActivity();
            if (originalLocales!=null) {
                LocaleManager manager=context.getSystemService(LocaleManager.class);
                if (manager!=null && !originalLocales.equals(manager.getApplicationLocales())) manager.setApplicationLocales(originalLocales);
                require(manager!=null && originalLocales.equals(manager.getApplicationLocales()),"Per-app locale restoration failed");
            }
        } finally {
            if (originalPreferences!=null) {
                SharedPreferences.Editor edit=Store.prefs(context).edit().clear();
                for (Map.Entry<String,Object> entry:originalPreferences.entrySet()) {
                    String key=entry.getKey(); Object value=entry.getValue();
                    if (value instanceof Boolean) edit.putBoolean(key,(Boolean)value);
                    else if (value instanceof Integer) edit.putInt(key,(Integer)value);
                    else if (value instanceof Long) edit.putLong(key,(Long)value);
                    else if (value instanceof Float) edit.putFloat(key,(Float)value);
                    else if (value instanceof String) edit.putString(key,(String)value);
                    else if (value instanceof Set) { @SuppressWarnings("unchecked") Set<String> set=(Set<String>)value; edit.putStringSet(key,new HashSet<>(set)); }
                    else throw new IllegalStateException("Unsupported original preference type: "+key);
                }
                require(edit.commit() && originalPreferences.equals(preferences()),"Typed/presence preference restoration failed");
            }
        }
        report.append("FixtureRestored=PASS; exact typed/presence prefs and per-app locales; service remains stopped until coordinator reopens the original session\n");
    }

    private void launch() throws Exception {
        mark("activity.launch");
        FutureTask<Activity> task=new FutureTask<>(()->instrumentation.startActivitySync(new Intent(context,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP)));
        Thread launch=new Thread(task,"NovaStoppedActivityLaunch"); launch.setDaemon(true); launch.start();
        Activity result=task.get(6000,TimeUnit.MILLISECONDS); require(result instanceof MainActivity,"Main launch failed"); activity=(MainActivity)result;
        mainRoot=ui(()->activity.getWindow().getDecorView()); waitActivityWindow();
    }
    private void recreate() throws Exception {
        Instrumentation.ActivityMonitor monitor=instrumentation.addMonitor(MainActivity.class.getName(),null,false);
        try { ui(()->{ activity.recreate(); return null; }); Activity next=monitor.waitForActivityWithTimeout(6000); require(next instanceof MainActivity,"Main recreation timed out"); activity=(MainActivity)next; mainRoot=ui(()->activity.getWindow().getDecorView()); waitActivityWindow(); }
        finally { instrumentation.removeMonitor(monitor); }
    }
    private void finishActivity() throws Exception {
        if (activity==null) return;
        MainActivity old=activity; ui(()->{ if (!old.isFinishing()) old.finish(); return null; });
        waitFor(old::isDestroyed,4000,"Main did not finish"); activity=null; mainRoot=null;
    }
    private void connectInput() { automation=instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES); require(automation!=null,"UiAutomation unavailable"); }
    private void waitActivityWindow() throws Exception { waitFor(()->ui(()->mainRoot.isAttachedToWindow() && mainRoot.isShown() && activeRoot()!=null),5000,"Activity and its owning window did not attach"); }
    private void waitMain() throws Exception { waitFor(()->ui(()->mainRoot.isAttachedToWindow() && mainRoot.hasWindowFocus()),5000,"Main window did not focus"); }
    private View waitOverlay() throws Exception { View owner=waitWindow(R.id.stopped_overlay); return required(owner,R.id.stopped_overlay); }
    private void waitBanner() throws Exception { waitFor(()->mainShown(R.id.view_only_banner) && !overlayShown() && ui(()->mainRoot.hasWindowFocus()),6000,"View-only banner/acknowledged choice missing"); }
    private View waitWindow(int id) throws Exception {
        final View[] found={null}; waitFor(()->{ found[0]=ui(()->{ View root=activeRoot(); return root!=null && root.findViewById(id)!=null?root:null; }); return found[0]!=null; },5000,"Window id missing "+id); return found[0];
    }
    private View waitList(int count) throws Exception {
        final View[] found={null}; waitFor(()->{ found[0]=ui(()->{ View root=activeRoot(); ListView list=root==null?null:first(root,ListView.class); return list!=null && list.getCount()==count?root:null; }); return found[0]!=null; },5000,"Native list missing "+count); return found[0];
    }
    private boolean activeRootContains(int id) throws Exception { return ui(()->activeRoot()!=null && activeRoot().findViewById(id)!=null); }
    private boolean mainShown(int id) throws Exception { return ui(()->{ View view=mainRoot==null?null:mainRoot.findViewById(id); return view!=null && view.isShown(); }); }
    private boolean overlayShown() throws Exception { return ui(()->{ for (View root:WindowInspector.getGlobalWindowViews()) { View overlay=root.findViewById(R.id.stopped_overlay); if (overlay!=null && overlay.isShown() && root.isAttachedToWindow()) return true; } return false; }); }
    private static boolean hiddenOrAbsent(View root,int id) { View view=root.findViewById(id); return view==null || !view.isShown(); }
    private View required(View root,int id) throws Exception { return ui(()->requiredUnchecked(root,id)); }
    private static View requiredUnchecked(View root,int id) { View view=root.findViewById(id); require(view!=null,"Required view missing "+id); return view; }
    private void focus(View view) throws Exception { ui(()->{ view.setFocusableInTouchMode(true); require(view.requestFocus(),"Cannot focus target"); return null; }); pause(70); }
    private static List<View> focusable(View root) {
        List<View> targets=new ArrayList<>();
        if (root.isShown() && root.isEnabled() && root.isFocusable()) targets.add(root);
        if (root instanceof ViewGroup) { ViewGroup group=(ViewGroup)root; for (int i=0;i<group.getChildCount();i++) targets.addAll(focusable(group.getChildAt(i))); }
        return targets;
    }
    private View activeRoot() {
        List<View> roots=WindowInspector.getGlobalWindowViews();
        for (int i=roots.size()-1;i>=0;i--) if (roots.get(i).hasWindowFocus() && roots.get(i).isAttachedToWindow() && roots.get(i).isShown()) return roots.get(i);
        return null;
    }
    private void key(int code) throws Exception {
        long down=SystemClock.uptimeMillis(); rawKey(KeyEvent.ACTION_DOWN,code,0,0,down); rawKey(KeyEvent.ACTION_UP,code,0,0,down); pause(100);
    }
    private void repeatedKey(int code) throws Exception {
        long down=SystemClock.uptimeMillis(); rawKey(KeyEvent.ACTION_DOWN,code,0,0,down);
        for (int repeat=1;repeat<=2;repeat++) { rawKey(KeyEvent.ACTION_DOWN,code,repeat,KeyEvent.FLAG_LONG_PRESS,down); pause(20); }
        rawKey(KeyEvent.ACTION_UP,code,0,0,down); pause(100);
    }
    private void orphan(int code) throws Exception { pause(2); rawKey(KeyEvent.ACTION_UP,code,0,0,SystemClock.uptimeMillis()); pause(70); }
    private void rawKey(int action,int code,int repeat,int flags,long down) throws Exception {
        running(); require(automation!=null,"Input not connected");
        boolean accepted=automation.injectInputEvent(new KeyEvent(down,SystemClock.uptimeMillis(),action,code,repeat,0,-1,0,flags,InputDevice.SOURCE_GAMEPAD),true);
        // InputDispatcher may reject an unmatched UP before it reaches any window.
        require(accepted || action==KeyEvent.ACTION_UP,"Input DOWN rejected "+code);
    }
    private void axis(float rz) throws Exception { motion(0,0,rz); }
    private void motion(float x,float y,float rz) throws Exception {
        if (automation==null || ui(this::activeRoot)==null) return;
        MotionEvent.PointerProperties pointer=new MotionEvent.PointerProperties(); pointer.id=0;
        MotionEvent.PointerCoords coords=new MotionEvent.PointerCoords(); coords.setAxisValue(MotionEvent.AXIS_X,x); coords.setAxisValue(MotionEvent.AXIS_Y,y); coords.setAxisValue(MotionEvent.AXIS_RZ,rz);
        long now=SystemClock.uptimeMillis(); MotionEvent event=MotionEvent.obtain(now,now,MotionEvent.ACTION_MOVE,1,new MotionEvent.PointerProperties[]{pointer},new MotionEvent.PointerCoords[]{coords},0,0,1,1,-1,0,InputDevice.SOURCE_JOYSTICK,0);
        try { require(automation.injectInputEvent(event,true),"RZ input rejected"); } finally { event.recycle(); }
    }
    private void tap(View view) throws Exception {
        Rect box=ui(()->{
            Rect visible=new Rect(); Point offset=new Point();
            require(view.isShown() && view.getGlobalVisibleRect(visible,offset),"Touch target invisible");
            Rect screen=bounds(view); visible.offset(screen.left-offset.x,screen.top-offset.y);
            require(screen.intersect(visible) && !screen.isEmpty(),"Touch target has no visible screen area"); return screen;
        });
        long down=SystemClock.uptimeMillis();
        MotionEvent.PointerProperties pointer=new MotionEvent.PointerProperties(); pointer.id=0; pointer.toolType=MotionEvent.TOOL_TYPE_FINGER;
        for (int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}) {
            MotionEvent.PointerCoords coords=new MotionEvent.PointerCoords(); coords.x=box.exactCenterX(); coords.y=box.exactCenterY(); coords.pressure=action==MotionEvent.ACTION_DOWN?1:0; coords.size=1;
            MotionEvent event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,1,new MotionEvent.PointerProperties[]{pointer},new MotionEvent.PointerCoords[]{coords},0,0,1,1,-1,0,InputDevice.SOURCE_TOUCHSCREEN,0);
            try { require(automation.injectInputEvent(event,true),"Touch injection rejected"); } finally { event.recycle(); }
        }
        pause(100);
    }
    private static Rect bounds(View view) { int[] location=new int[2]; view.getLocationOnScreen(location); return new Rect(location[0],location[1],location[0]+view.getWidth(),location[1]+view.getHeight()); }
    private <T> T ui(Ui<T> action) throws Exception {
        running(); final Object[] value=new Object[1]; final Throwable[] error=new Throwable[1];
        instrumentation.runOnMainSync(()->{ try { running(); value[0]=action.get(); } catch (Throwable failure) { error[0]=failure; } });
        if (error[0]!=null) throw new Exception("UI operation failed",error[0]);
        @SuppressWarnings("unchecked") T result=(T)value[0]; return result;
    }
    private void waitFor(Ui<Boolean> condition,long timeout,String message) throws Exception {
        long end=SystemClock.uptimeMillis()+timeout;
        while (!condition.get()) { running(); if (SystemClock.uptimeMillis()>=end) throw new IllegalStateException(message); pause(40); }
    }
    private static <T extends View> T first(View root,Class<T> type) {
        if (type.isInstance(root)) return type.cast(root);
        if (root instanceof ViewGroup) { ViewGroup group=(ViewGroup)root; for (int i=0;i<group.getChildCount();i++) { T found=first(group.getChildAt(i),type); if (found!=null) return found; } }
        return null;
    }
    private void mark(String next) { running(); phase=next; Bundle update=new Bundle(); update.putString("stream","StoppedUi phase="+next+"\n"); instrumentation.sendStatus(0,update); }
    private void running() { require(!cancelled,"Stopped UI check cancelled"); }
    private static void pause(long duration) { SystemClock.sleep(duration); }
    private static void require(boolean value,String message) { if (!value) throw new IllegalStateException(message); }
}
