package local.nova.dock;

import android.app.Activity;
import android.os.Build;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One GitHub release per page, with the same window and controller actions as Settings. */
final class UpdatesDialog {
    private final Activity owner;
    private final NativeDialog panel;
    private final PressGate shoulders=new PressGate();
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Button left,right,action;
    private final TextView badge,indicator,notes,message;
    private final ScrollView scroll;
    private final String current;
    private List<ReleaseCatalog.Release> pages=Collections.emptyList();
    private int index;
    private boolean busy,failed;
    private String result="";

    UpdatesDialog(Activity owner,View returnFocus,Runnable closed) {
        this.owner=owner;
        current=UpdateApk.installedVersion(owner);
        panel=new NativeDialog(owner,R.string.updates_title,returnFocus,true);
        panel.header.titleView.setId(R.id.release_title);
        panel.dismissed=()->{ worker.shutdownNow(); closed.run(); };

        LinearLayout metadata=new LinearLayout(owner);
        metadata.setGravity(Gravity.CENTER_VERTICAL);
        TextView installed=NativeDialog.text(owner,owner.getString(R.string.updates_installed,current),12,NativeDialog.MUTED);
        metadata.addView(installed,new LinearLayout.LayoutParams(0,-2,1));
        badge=NativeDialog.text(owner,"",12,NativeDialog.ACCENT);
        metadata.addView(badge,new LinearLayout.LayoutParams(-2,-2));
        metadata.setPadding(dp(6),dp(8),dp(6),dp(10));
        panel.root.addView(metadata);

        scroll=new ScrollView(owner);
        scroll.setFocusable(false);
        LinearLayout body=NativeDialog.column(owner);
        body.setPadding(dp(6),dp(6),dp(6),dp(10));
        notes=NativeDialog.text(owner,"",15,NativeDialog.TEXT);
        notes.setId(R.id.release_notes);
        notes.setLineSpacing(dp(2),1);
        body.addView(notes);
        message=NativeDialog.text(owner,"",12,NativeDialog.MUTED);
        message.setId(R.id.release_message);
        message.setLineSpacing(dp(2),1);
        message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        message.setPadding(0,dp(12),0,0);
        body.addView(message);
        scroll.addView(body);
        panel.root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));

        LinearLayout footer=new LinearLayout(owner);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        footer.setPadding(0,dp(8),0,0);
        left=shoulder("L1",R.id.release_previous,R.string.updates_newer,-1);
        right=shoulder("R1",R.id.release_next,R.string.updates_older,1);
        indicator=NativeDialog.text(owner,"",12,NativeDialog.MUTED);
        indicator.setId(R.id.release_page);
        indicator.setGravity(Gravity.CENTER);
        footer.addView(left);
        footer.addView(indicator,new LinearLayout.LayoutParams(dp(54),-2));
        footer.addView(right);
        footer.addView(new View(owner),new LinearLayout.LayoutParams(0,0,1));
        action=NativeDialog.button(owner,R.string.updates_retry,R.id.release_action,this::activate);
        NativeDialog.compactButton(action);
        panel.close.setNextFocusDownId(R.id.release_action);
        action.setNextFocusUpId(R.id.action_close_dialog);
        footer.addView(action);
        panel.root.addView(footer,new LinearLayout.LayoutParams(-1,-2));
        panel.show(true,panel.close);
        panel.dialog.setOnKeyListener((dialog,key,event)->shoulderKey(key,event));
        panel.root.getViewTreeObserver().addOnWindowFocusChangeListener(focused->{ if (!focused) shoulders.reset(); });
        check();
    }

    private Button shoulder(String key,int id,int label,int step) {
        Button button=NativeDialog.button(owner,label,id,()->turn(step));
        NativeDialog.compactButton(button);
        button.setMinimumWidth(dp(46));
        button.setMinWidth(dp(46));
        button.setText(key);
        button.setContentDescription(owner.getString(label)+" · "+key);
        return button;
    }

    private boolean shoulderKey(int key,KeyEvent event) {
        if (key!=KeyEvent.KEYCODE_BUTTON_L1 && key!=KeyEvent.KEYCODE_BUTTON_R1) return false;
        InputDevice device=event.getDevice();
        boolean gamepad=event.isFromSource(InputDevice.SOURCE_GAMEPAD) || device!=null && device.supportsSource(InputDevice.SOURCE_GAMEPAD);
        if (shoulders.key(key,event.getAction(),event.getDeviceId(),event.getDownTime(),event.getRepeatCount(),
            event.isCanceled(),gamepad && panel.root.hasWindowFocus() && !busy)) turn(key==KeyEvent.KEYCODE_BUTTON_R1?1:-1);
        return true;
    }

    private void turn(int step) {
        int next=index+step;
        if (busy || next<0 || next>=pages.size()) return;
        GamepadControls.stop(panel.dialog);
        shoulders.reset();
        index=next;
        result="";
        paint();
        scroll.scrollTo(0,0);
    }

    private void check() {
        busy=true;
        failed=false;
        paint();
        worker.execute(()->{
            try {
                List<ReleaseCatalog.Release> found=ReleaseCatalog.fetch();
                owner.runOnUiThread(()->{
                    if (!showing()) return;
                    pages=found;
                    busy=false;
                    paint();
                });
            } catch (Exception error) {
                owner.runOnUiThread(()->{
                    if (!showing()) return;
                    failed=true;
                    busy=false;
                    paint();
                });
            }
        });
    }

    private void activate() {
        if (busy) return;
        if (failed) { check(); return; }
        if (!UiPolicy.editable(owner) || pages.isEmpty()) return;
        ReleaseCatalog.Release release=pages.get(index);
        int direction=ReleaseCatalog.compare(release.version,current);
        if (direction==0 || direction<0 && Build.VERSION.SDK_INT<29) return;
        busy=true;
        result=owner.getString(R.string.updates_downloading);
        paint();
        worker.execute(()->download(release,direction));
    }

    private void download(ReleaseCatalog.Release release,int direction) {
        File file=null;
        boolean exporting=false;
        try {
            file=UpdateApk.prepare(owner,release,direction);
            if (!UiPolicy.editable(owner)) {
                finish(R.string.label_view_only);
            } else if (direction<0) {
                exporting=true;
                String saved=UpdateApk.export(owner,file,release.filename());
                finish(R.string.updates_saved,saved);
            } else {
                File ready=file;
                owner.runOnUiThread(()->install(ready,release));
                file=null;
            }
        } catch (ReleaseCatalog.InvalidApk error) {
            finish(R.string.updates_bad_apk);
        } catch (IOException | RuntimeException error) {
            finish(exporting?R.string.updates_export_failed:R.string.updates_download_failed);
        } finally { if (file!=null) file.delete(); }
    }

    private void install(File ready,ReleaseCatalog.Release release) {
        if (showing() && panel.root.hasWindowFocus() && UiPolicy.editable(owner)) {
            try {
                UpdateApk.install(owner,ready,release.filename());
                finish(R.string.updates_confirm_android);
                return;
            } catch (RuntimeException error) { finish(R.string.updates_install_failed); }
        } else finish(R.string.updates_install_paused);
        ready.delete();
    }

    private void finish(int label,Object... args) {
        owner.runOnUiThread(()->{
            if (!showing()) return;
            busy=false;
            result=owner.getString(label,args);
            paint();
        });
    }

    void refreshPolicy() {
        if (pages.isEmpty()) { action.setEnabled(!busy && failed); return; }
        int direction=ReleaseCatalog.compare(pages.get(index).version,current);
        action.setEnabled(!busy && UiPolicy.editable(owner) && (direction>0 || direction<0 && Build.VERSION.SDK_INT>=29));
    }

    private void paint() {
        boolean loaded=!pages.isEmpty();
        View[] controls={left,right,indicator};
        for (View control:controls) control.setVisibility(loaded?View.VISIBLE:View.GONE);
        badge.setVisibility(loaded?View.VISIBLE:View.GONE);
        action.setVisibility(loaded || failed?View.VISIBLE:View.GONE);
        if (!loaded) {
            panel.setTitle(R.string.updates_title);
            notes.setText(busy?R.string.updates_checking:failed?R.string.updates_check_failed:R.string.updates_empty);
            message.setVisibility(View.GONE);
            action.setText(R.string.updates_retry);
        } else {
            ReleaseCatalog.Release release=pages.get(index);
            int direction=ReleaseCatalog.compare(release.version,current);
            panel.setTitle(release.tag());
            badge.setText(direction<0?R.string.updates_previous:direction>0?R.string.updates_available:R.string.updates_current);
            notes.setText(notesFor(release));
            action.setVisibility(direction==0?View.GONE:View.VISIBLE);
            action.setText(direction<0?R.string.updates_export:R.string.updates_install);
            left.setEnabled(!busy && index>0);
            right.setEnabled(!busy && index<pages.size()-1);
            indicator.setText(owner.getString(R.string.updates_page,index+1,pages.size()));
            String text=result;
            if (text.isEmpty() && direction<0) text=owner.getString(Build.VERSION.SDK_INT>=29?R.string.updates_rollback:R.string.updates_rollback_legacy);
            message.setText(text);
            message.setVisibility(text.isEmpty()?View.GONE:View.VISIBLE);
        }
        refreshPolicy();
    }

    private String notesFor(ReleaseCatalog.Release release) {
        switch (release.version) {
            case "0.1.0": return owner.getString(R.string.release_0_1_0);
            case "0.2.0": return owner.getString(R.string.release_0_2_0);
            case "0.3.0": return owner.getString(R.string.release_0_3_0);
            case "0.4.0": return owner.getString(R.string.release_0_4_0);
            case "0.5.0": return owner.getString(R.string.release_0_5_0);
            case "0.6.0": return owner.getString(R.string.release_0_6_0);
            default:
                String text=ReleaseCatalog.notes(release.notes,"ru".equals(owner.getString(R.string.release_notes_language)));
                return text.isEmpty()?owner.getString(R.string.updates_no_notes):text;
        }
    }

    private boolean showing() { return panel.dialog.isShowing() && !owner.isFinishing() && !owner.isDestroyed(); }
    private int dp(int value) { return NativeDialog.dp(owner,value); }
    void dismiss() { panel.dialog.dismiss(); }
}
