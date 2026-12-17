package local.nova.dock;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.hardware.display.DisplayManager;
import android.view.Display;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;

final class Retroid {
    static final String VIBRATION_KEY="vibrate_on", TRIGGERS_KEY="trigger_input_mode";
    static final String BLUETOOTH_KEY="bluetooth_on", ZEN_KEY="zen_mode";
    static final String[] SYSTEM_KEYS = {"min_refresh_rate", "peak_refresh_rate", "performance_mode", "fan_mode", "fan_speed", "temp_abxy_layout_mode", "no_create_gamepad_button_layout", "flip_button_layout", "is_charging_separation", VIBRATION_KEY, TRIGGERS_KEY};
    static final String[] KEYS = profileKeys();
    final Context context;
    final VendorBridge bridge = new VendorBridge();
    Retroid(Context c) { context = c.getApplicationContext(); }
    private static String[] profileKeys() {
        String[] result=java.util.Arrays.copyOf(SYSTEM_KEYS,SYSTEM_KEYS.length+2);
        result[SYSTEM_KEYS.length]=ZEN_KEY;
        result[SYSTEM_KEYS.length+1]=BLUETOOTH_KEY;
        return result;
    }
    boolean supported() { return "Retroid Pocket Nova".equals(Build.MODEL) && Build.VERSION.SDK_INT == 33; }
    boolean permitted() { return bridge.available(); }
    String get(String key) {
        if (BLUETOOTH_KEY.equals(key)) {
            int state=bluetoothState();
            if (state==BluetoothAdapter.STATE_ON) return "1";
            if (state==BluetoothAdapter.STATE_OFF) return "0";
            return null;
        }
        if (ZEN_KEY.equals(key)) {
            int mode=Settings.Global.getInt(context.getContentResolver(),ZEN_KEY,0);
            return mode>=0 && mode<=3?Integer.toString(mode):null;
        }
        return Settings.System.getString(context.getContentResolver(),key);
    }
    private int bluetoothState() {
        BluetoothManager manager=context.getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter=manager==null?null:manager.getAdapter();
        return adapter==null?BluetoothAdapter.ERROR:adapter.getState();
    }
    void put(String key, String value) {
        bridge.write(key, value);
    }
    Map<String, String> snapshot() {
        Map<String, String> values = new LinkedHashMap<>();
        for (String key : KEYS) values.put(key, get(key));
        return values;
    }
    void saveOriginal() {
        SharedPreferences p = Store.prefs(context);
        SharedPreferences.Editor edit = p.edit();
        boolean changed=!p.getBoolean("saved_original",false);
        // Capture only newly managed keys on upgrade; never replace an earlier original value.
        for (String key : KEYS) {
            if (p.contains("present_"+key)) continue;
            String value=get(key);
            // A radio in transition has no settled original value to restore.
            if (value==null && (BLUETOOTH_KEY.equals(key) || ZEN_KEY.equals(key))) continue;
            edit.putString("original_"+key,value).putBoolean("present_"+key,value!=null);
            changed=true;
        }
        if (changed && !edit.putBoolean("saved_original",true).commit()) throw new Failure("original_save_failed");
    }
    void restore(Map<String, String> values) throws InterruptedException {
        // Both charging and performance changes can asynchronously rewrite the fan preset.
        if (values.containsKey("is_charging_separation")) put("is_charging_separation",values.get("is_charging_separation"));
        if (values.containsKey("performance_mode")) put("performance_mode",values.get("performance_mode"));
        Thread.sleep(700);
        for (String key:SYSTEM_KEYS) {
            if (!"performance_mode".equals(key) && !"is_charging_separation".equals(key) && values.containsKey(key)) put(key,values.get(key));
        }
        String zen=values.get(ZEN_KEY), bluetooth=values.get(BLUETOOTH_KEY);
        if (zen!=null) setZen(Integer.parseInt(zen));
        if (bluetooth!=null) setBluetooth("1".equals(bluetooth));
    }
    void restoreOriginal() throws InterruptedException {
        SharedPreferences p = Store.prefs(context);
        if (!p.getBoolean("saved_original", false)) return;
        Map<String, String> values = new LinkedHashMap<>();
        for (String key : KEYS) if (p.contains("present_"+key)) values.put(key, p.getBoolean("present_" + key, false) ? p.getString("original_" + key, null) : null);
        restore(values);
    }
    float highRate() {
        float rate = 60f;
        Display d = context.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        if (d != null) for (Display.Mode m : d.getSupportedModes()) rate = Math.max(rate, m.getRefreshRate());
        return Math.min(rate, 120.00001f);
    }
    void controller(int layout) {
        // Exact write order of Retroid's own quick settings tile.
        put("temp_abxy_layout_mode", Integer.toString(layout));
        put("no_create_gamepad_button_layout", layout==2 ? "1" : "0");
        put("flip_button_layout", layout==0 ? "1" : "0");
    }
    boolean apply(boolean docked, boolean requireConnection) throws InterruptedException {
        return apply(docked,()->requireConnection);
    }
    boolean apply(boolean docked,BooleanSupplier requireConnection) throws InterruptedException {
        return apply(docked,requireConnection,()->true);
    }
    boolean apply(boolean docked,BooleanSupplier requireConnection,BooleanSupplier active) throws InterruptedException {
        if (!active.getAsBoolean()) return false;
        if (!supported() || !permitted()) throw new Failure("unsupported_device");
        saveOriginal();
        Profile profile=Profiles.get(context,docked);
        if (requireConnection.getAsBoolean() && !Boolean.valueOf(docked).equals(Detector.sample(context).connected)) return false;
        if (!active.getAsBoolean()) return false;
        vibration(profile.vibration);
        if (!active.getAsBoolean()) return false;
        triggers(profile.triggers);
        if (!active.getAsBoolean()) return false;
        if (!docked && !controllerMatches(profile)) controller(profile.layout);
        if (!active.getAsBoolean()) return false;
        rate(profile);
        if (!active.getAsBoolean()) return false;
        if (docked) fan(profile);
        // Settle this explicit application; subsequent system-tile edits remain temporary overrides.
        if (!active.getAsBoolean()) return false;
        bypass(profile);
        if (!active.getAsBoolean()) return false;
        put("performance_mode", Integer.toString(profile.performance));
        Thread.sleep(700);
        if (!active.getAsBoolean()) return false;
        if (requireConnection.getAsBoolean() && !Boolean.valueOf(docked).equals(Detector.sample(context).connected)) return false;
        fan(profile);
        if (!active.getAsBoolean()) return false;
        notifications(profile.notifications);
        if (!active.getAsBoolean()) return false;
        setBluetooth(profile.bluetooth);
        if (!active.getAsBoolean()) return false;
        if (requireConnection.getAsBoolean() && !Boolean.valueOf(docked).equals(Detector.sample(context).connected)) return false;
        if (docked && !controllerMatches(profile)) controller(profile.layout);
        return active.getAsBoolean();
    }
    private void rate(Profile profile) {
        float rate = profile.rate==120 ? highRate() : 60f;
        // Lower min first for 120 -> 60; raise peak first for 60 -> 120.
        if (profile.rate!=0) {
            float current;
            try { current=Float.parseFloat(get("peak_refresh_rate")); } catch (Exception e) { current=rate; }
            if (rate<current) { put("min_refresh_rate",Float.toString(rate)); put("peak_refresh_rate",Float.toString(rate)); }
            else { put("peak_refresh_rate",Float.toString(rate)); put("min_refresh_rate",Float.toString(rate)); }
        }
    }
    boolean applySetting(Profile profile,int setting,BooleanSupplier active,BooleanSupplier requireConnection) throws InterruptedException {
        if (!supported() || !permitted()) throw new Failure("vendor_unavailable");
        if (!active.getAsBoolean()) return false;
        if (requireConnection.getAsBoolean() && !Boolean.valueOf(profile.docked).equals(Detector.sample(context).connected)) return false;
        saveOriginal();
        if (!active.getAsBoolean()) return false;
        switch (setting) {
            case Profile.VIBRATION: vibration(profile.vibration); return active.getAsBoolean();
            case Profile.BLUETOOTH: setBluetooth(profile.bluetooth); return active.getAsBoolean();
            case Profile.NOTIFICATIONS: notifications(profile.notifications); return active.getAsBoolean();
            case Profile.TRIGGERS: triggers(profile.triggers); return active.getAsBoolean();
            default: break;
        }
        RuntimeSettings live=new RuntimeSettings(snapshot());
        int performance=live.value(profile,Profile.PERFORMANCE), fan=live.value(profile,Profile.FAN);
        String speed=get("fan_speed");
        switch (setting) {
            case Profile.RATE: rate(profile); break;
            case Profile.FAN:
                if (!Profile.fanAllowed(performance,profile.fan)) throw new Failure("fan_incompatible");
                fan(profile); break;
            case Profile.CONTROLLER:
                controller(profile.layout); break;
            case Profile.PERFORMANCE:
            case Profile.BYPASS:
                if (setting==Profile.PERFORMANCE) put("performance_mode",Integer.toString(profile.performance)); else bypass(profile);
                Thread.sleep(700L);
                if (!active.getAsBoolean()) return false;
                if (requireConnection.getAsBoolean() && !Boolean.valueOf(profile.docked).equals(Detector.sample(context).connected)) return false;
                int after=new RuntimeSettings(snapshot()).value(profile,Profile.PERFORMANCE);
                // Retroid couples these writes to Smart. Preserve a compatible live fan choice.
                if (after==(setting==Profile.PERFORMANCE?profile.performance:performance)) {
                    int desired=Profile.fanAllowed(after,fan)?fan:4;
                    fan(desired,desired==fan?speed:"35000");
                }
                break;
            default:throw new Failure("unknown_setting");
        }
        return true;
    }
    private void vibration(boolean enabled) {
        boolean current=!"0".equals(get(VIBRATION_KEY));
        if (current!=enabled) put(VIBRATION_KEY,enabled?"1":"0");
    }
    private void triggers(int mode) {
        String current=get(TRIGGERS_KEY);
        if (!Integer.toString(mode).equals(current==null?Integer.toString(Profile.BOTH):current)) {
            put(TRIGGERS_KEY,Integer.toString(mode));
        }
    }
    private void notifications(boolean enabled) throws InterruptedException {
        String current=get(ZEN_KEY);
        if (current==null) throw new Failure("notifications_failed");
        if ("0".equals(current)!=enabled) setZen(enabled?0:1);
    }
    private void setZen(int mode) throws InterruptedException {
        String target=Integer.toString(mode);
        if (target.equals(get(ZEN_KEY))) return;
        bridge.zen(mode);
        awaitValue(ZEN_KEY,target,2000,"notifications_failed");
    }
    private void setBluetooth(boolean enabled) throws InterruptedException {
        String target=enabled?"1":"0";
        if (target.equals(get(BLUETOOTH_KEY))) return;
        if (!Store.prefs(context).contains("present_"+BLUETOOTH_KEY)) {
            // An unrelated radio transition may have settled since the first snapshot.
            saveOriginal();
            if (!Store.prefs(context).contains("present_"+BLUETOOTH_KEY)) throw new Failure("bluetooth_failed");
        }
        bridge.bluetooth(enabled);
        awaitValue(BLUETOOTH_KEY,target,4500,"bluetooth_failed");
    }
    private void awaitValue(String key,String target,long timeout,String error) throws InterruptedException {
        long deadline=SystemClock.elapsedRealtime()+timeout;
        while (!target.equals(get(key))) {
            if (SystemClock.elapsedRealtime()>=deadline) throw new Failure(error);
            Thread.sleep(100);
        }
    }
    private void fan(Profile profile) {
        fan(profile.fan,"35000");
    }
    private void fan(int mode,String speed) {
        if (mode==6) put("fan_speed",speed!=null && speed.matches("[0-9]+")?speed:"35000");
        put("fan_mode",Integer.toString(mode));
    }
    boolean fanMatches(Profile profile) {
        return Integer.toString(profile.fan).equals(get("fan_mode")) && (profile.fan!=6 || "35000".equals(get("fan_speed")));
    }
    private void bypass(Profile profile) { put("is_charging_separation",profile.bypassCharging?"1":"0"); }
    boolean bypassMatches(Profile profile) { return (profile.bypassCharging?"1":"0").equals(get("is_charging_separation")); }
    private boolean controllerMatches(Profile profile) {
        return Integer.toString(profile.layout).equals(get("temp_abxy_layout_mode"))
            && (profile.layout==2?"1":"0").equals(get("no_create_gamepad_button_layout"))
            && (profile.layout==0?"1":"0").equals(get("flip_button_layout"));
    }
    boolean matches(boolean docked) {
        try {
            Profile profile=Profiles.get(context,docked);
            RuntimeSettings live=new RuntimeSettings(snapshot());
            return (profile.rate==0 || (Math.round(Float.parseFloat(get("min_refresh_rate")))==profile.rate && Math.round(Float.parseFloat(get("peak_refresh_rate")))==profile.rate))
                && Integer.toString(profile.performance).equals(get("performance_mode")) && fanMatches(profile) && controllerMatches(profile) && bypassMatches(profile)
                && get(BLUETOOTH_KEY)!=null && get(ZEN_KEY)!=null
                && live.value(profile,Profile.BLUETOOTH)==profile.intValue(Profile.BLUETOOTH)
                && live.value(profile,Profile.NOTIFICATIONS)==profile.intValue(Profile.NOTIFICATIONS)
                && live.value(profile,Profile.VIBRATION)==profile.intValue(Profile.VIBRATION)
                && live.value(profile,Profile.TRIGGERS)==profile.triggers;
        } catch (Exception e) { return false; }
    }
    String actual() {
        String perf = get("performance_mode"), fan = get("fan_mode");
        String p = "0".equals(perf)?"Standard":"1".equals(perf)?"Performance":"2".equals(perf)?"High Performance":"Неизвестно";
        String f;
        try { f=Profile.fanLabel(Integer.parseInt(fan)); } catch (Exception e) { f="Неизвестно"; }
        if ("6".equals(fan) && !"35000".equals(get("fan_speed"))) f="Custom";
        String pad = "1".equals(get("no_create_gamepad_button_layout")) ? "Контроллер выключен" : "1".equals(get("flip_button_layout")) ? "Контроллер Xbox" : "Контроллер Retro";
        String hz = get("peak_refresh_rate");
        try { hz = Integer.toString(Math.round(Float.parseFloat(hz))); } catch (Exception ignored) { }
        String bypass=get("is_charging_separation");
        return hz + " Гц  ·  " + p + "\n" + f + "  ·  " + pad+"\nОбходная зарядка: "+("1".equals(bypass)?"вкл.":"0".equals(bypass)?"выкл.":"неизвестно");
    }
}
