package local.nova.dock;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.LinkedHashMap;
import java.util.Map;

final class Profiles {
    private static final String[] SUFFIXES={"rate","performance","fan","bypass","layout","vibration","bluetooth","notifications","triggers"};
    private static String prefix(boolean docked) { return docked?"profile_dock_":"profile_handheld_"; }
    static Profile get(Context c, boolean docked) {
        SharedPreferences p=Store.prefs(c); Profile d=Profile.defaults(docked);
        String prefix=prefix(docked);
        try {
            int bypass=p.getInt(prefix+"bypass",d.bypassCharging?1:0);
            if (bypass!=0 && bypass!=1) throw new IllegalArgumentException("unknown_charge_mode");
            return new Profile(docked,p.getInt(prefix+"rate",d.rate),p.getInt(prefix+"fan",d.fan),p.getInt(prefix+"performance",d.performance),layout(p,prefix,d),bypass==1,
                choice(p,prefix+"vibration",d.vibration?1:0,1)==1,
                choice(p,prefix+"bluetooth",d.bluetooth?1:0,1)==1,
                choice(p,prefix+"notifications",d.notifications?1:0,1)==1,
                choice(p,prefix+"triggers",d.triggers,Profile.BOTH));
        }
        catch (IllegalArgumentException | ClassCastException e) { return d; }
    }
    private static int layout(SharedPreferences preferences,String prefix,Profile fallback) {
        return choice(preferences,prefix+"layout",fallback.layout,fallback.docked?2:1);
    }
    private static int choice(SharedPreferences preferences,String key,int fallback,int upper) {
        try {
            int value=preferences.getInt(key,fallback);
            return value>=0 && value<=upper?value:fallback;
        } catch (ClassCastException e) { return fallback; }
    }
    static void save(Context c, Profile profile) {
        String prefix=prefix(profile.docked);
        SharedPreferences.Editor edit=Store.prefs(c).edit();
        for (int setting=0;setting<Profile.COUNT;setting++) edit.putInt(prefix+SUFFIXES[setting],profile.intValue(setting));
        if (!edit.commit()) throw new Failure("profile_save_failed");
    }
    static Map<String,Integer> snapshot(Context c) {
        SharedPreferences p=Store.prefs(c); Map<String,Integer> values=new LinkedHashMap<>();
        for (boolean docked:new boolean[]{true,false}) for (String suffix:SUFFIXES) {
            String key=prefix(docked)+suffix;
            values.put(key,p.contains(key)?p.getInt(key,0):null);
        }
        return values;
    }
    static void restore(Context c, Map<String,Integer> values) {
        SharedPreferences.Editor edit=Store.prefs(c).edit();
        for (Map.Entry<String,Integer> entry:values.entrySet()) {
            if (entry.getValue()==null) edit.remove(entry.getKey()); else edit.putInt(entry.getKey(),entry.getValue());
        }
        edit.commit();
    }
}
