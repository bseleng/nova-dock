package local.nova.dock;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

/** Details and per-device controls for the tested wired 8BitDo. */
final class ControllerSettings extends ScrollView {
    private final MainActivity owner;
    private final Runnable changed;
    private final Switch usbRumble,remember;
    private final Button requestAccess;
    private final TextView status,rememberHint;
    private boolean refreshing;

    ControllerSettings(MainActivity owner,Runnable changed) {
        super(owner);
        this.owner=owner;
        this.changed=changed;
        setId(R.id.device_details);
        setFocusable(false);
        LinearLayout body=NativeDialog.column(owner);
        body.setPadding(dp(6),dp(6),dp(6),dp(6));
        addView(body);

        LinearLayout summary=new LinearLayout(owner);
        summary.setGravity(Gravity.CENTER_VERTICAL);
        summary.setPadding(dp(10),dp(2),dp(10),dp(4));
        summary.addView(photo(owner),new LinearLayout.LayoutParams(dp(88),dp(78)));
        LinearLayout info=NativeDialog.column(owner);
        LinearLayout.LayoutParams infoSize=new LinearLayout.LayoutParams(0,-2,1);
        infoSize.leftMargin=dp(16);
        summary.addView(info,infoSize);
        info.addView(NativeDialog.text(owner,owner.getString(R.string.device_8bitdo_wired),17,NativeDialog.TEXT));
        info.addView(NativeDialog.text(owner,owner.getString(R.string.firmware_8bitdo_wired),13,NativeDialog.MUTED),row(5));
        body.addView(summary,row(0));

        usbRumble=NativeDialog.settingsSwitch(owner,R.string.label_usb_rumble,R.id.toggle_usb_rumble);
        usbRumble.setOnCheckedChangeListener((button,checked)->change(()->DockService.usbRumble(owner,checked)));
        body.addView(usbRumble,row(10));
        body.addView(hint(R.string.description_usb_rumble),row(4));

        status=hint(0);
        status.setId(R.id.status_usb_rumble);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        body.addView(status,row(7));
        requestAccess=NativeDialog.button(owner,R.string.action_request_usb_access,R.id.action_retry_usb_access,
            ()->change(()->DockService.requestUsbRumblePermission(owner)));
        NativeDialog.compactButton(requestAccess);
        body.addView(requestAccess,row(8));

        remember=NativeDialog.settingsSwitch(owner,R.string.label_remember_usb_access,R.id.toggle_remember_usb_access);
        remember.setOnCheckedChangeListener((button,checked)->change(()->DockService.rememberUsbRumbleAccess(owner,checked)));
        body.addView(remember,row(10));
        rememberHint=hint(R.string.description_remember_usb_access);
        body.addView(rememberHint,row(4));
    }

    static View deviceRow(Context context,Runnable open) {
        LinearLayout row=new LinearLayout(context);
        row.setId(R.id.device_8bitdo);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setContentDescription(context.getString(R.string.device_8bitdo_wired));
        row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host,AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host,info);
                info.setClassName(Button.class.getName());
            }
        });
        GamepadControls.style(row,0xff283a3d,NativeDialog.ACCENT,14);
        row.setPadding(NativeDialog.dp(context,16),NativeDialog.dp(context,8),NativeDialog.dp(context,16),NativeDialog.dp(context,8));
        row.setMinimumHeight(NativeDialog.dp(context,88));
        row.setOnClickListener(v->open.run());
        GamepadControls.focusOnTouch(row);
        row.addView(photo(context),new LinearLayout.LayoutParams(NativeDialog.dp(context,76),NativeDialog.dp(context,68)));

        TextView name=NativeDialog.text(context,context.getString(R.string.device_8bitdo_wired),16,NativeDialog.TEXT);
        name.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams nameSize=new LinearLayout.LayoutParams(0,-2,1);
        nameSize.leftMargin=NativeDialog.dp(context,16);
        nameSize.rightMargin=NativeDialog.dp(context,12);
        row.addView(name,nameSize);
        ImageView chevron=new ImageView(context);
        chevron.setImageResource(R.drawable.ic_chevron_right);
        chevron.setColorFilter(NativeDialog.MUTED);
        chevron.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(chevron,new LinearLayout.LayoutParams(NativeDialog.dp(context,20),NativeDialog.dp(context,20)));
        return row;
    }

    private static ImageView photo(Context context) {
        ImageView image=new ImageView(context);
        // Front view from 8BitDo's product sheet for the Ultimate Wired Controller for Xbox.
        // https://www.8bitdo.com/images/2022/wired-controller-xbox/slide-white.png
        image.setImageResource(R.drawable.photo_8bitdo_ultimate_xbox);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        return image;
    }

    void refresh(boolean editable,boolean ready) {
        boolean enabled=GipBridge.enabled(owner);
        GipBridge.Access access=DockService.usbRumbleAccess();
        refreshing=true;
        usbRumble.setChecked(enabled);
        usbRumble.setEnabled(editable && ready);
        remember.setChecked(GipBridge.rememberAccess(owner));
        remember.setEnabled(enabled && editable && ready);
        refreshing=false;
        remember.setVisibility(enabled?VISIBLE:GONE);
        rememberHint.setVisibility(enabled?VISIBLE:GONE);

        int label=!editable?R.string.label_view_only:enabled?access.label:0;
        status.setVisibility(label==0?GONE:VISIBLE);
        if (label!=0 && !owner.getString(label).contentEquals(status.getText())) status.setText(label);
        status.setTextColor(editable && enabled && access==GipBridge.Access.GRANTED?NativeDialog.ACCENT:NativeDialog.MUTED);

        boolean showRequest=editable && enabled && access.canRequest();
        if (!showRequest && requestAccess.isFocused()) usbRumble.requestFocus();
        requestAccess.setVisibility(showRequest?VISIBLE:GONE);
        requestAccess.setEnabled(showRequest && ready);
        if (showRequest) {
            int action=access==GipBridge.Access.NEEDS_PERMISSION?R.string.action_request_usb_access:R.string.action_retry_usb_access;
            if (!owner.getString(action).contentEquals(requestAccess.getText())) requestAccess.setText(action);
        }
    }

    View firstControl(View fallback) {
        if (requestAccess.isShown() && requestAccess.isEnabled()) return requestAccess;
        return usbRumble.isEnabled()?usbRumble:fallback;
    }

    private void change(Runnable request) {
        if (refreshing) return;
        try { if (UiPolicy.editable(owner)) request.run(); }
        catch (RuntimeException error) { Toast.makeText(owner,AppText.error(owner,error),Toast.LENGTH_LONG).show(); }
        changed.run();
    }

    private TextView hint(int resource) {
        TextView hint=NativeDialog.text(owner,resource==0?"":owner.getString(resource),13,NativeDialog.MUTED);
        hint.setPadding(dp(10),0,dp(10),0);
        return hint;
    }

    private LinearLayout.LayoutParams row(int margin) {
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2); params.topMargin=dp(margin); return params;
    }

    private int dp(int value) { return NativeDialog.dp(owner,value); }
}
