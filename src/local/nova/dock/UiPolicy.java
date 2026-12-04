package local.nova.dock;

import android.content.Context;

/** UI callbacks recheck this policy before changing either saved preferences or native settings. */
final class UiPolicy {
    private UiPolicy() { }
    static boolean editable(Context context) {
        return Store.managed(context) && !DockService.isStopping() && !DockService.isStarting();
    }
    static String reason(Context context) {
        if (DockService.isStopping()) return context.getString(R.string.status_stopping_control);
        if (DockService.isStarting()) return context.getString(R.string.status_starting_control);
        ViewSnapshot state=DockService.snapshot();
        if (state==null) return context.getString(R.string.status_reading_device);
        if (!state.supported) return AppText.error(context,"unsupported_device","");
        if (!state.permitted) return AppText.error(context,"vendor_unavailable","");
        if (state.globalError!=null) return AppText.error(context,state.globalError,"");
        if ("error".equals(Store.statusCode(context))) return AppStatus.text(context);
        return "";
    }
}
