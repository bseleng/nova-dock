package local.nova.dock;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.Signature;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;

final class UpdateApk {
    static final String MIME="application/vnd.android.package-archive";
    static final String AUTHORITY="local.nova.dock.update";
    private static final long CACHE_LIFETIME=24*60*60*1000L;
    private static final int SIGNATURES=Build.VERSION.SDK_INT>=28
        ?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES;

    private UpdateApk() { }

    static File cache(Context context) { return new File(context.getCacheDir(),"verified-release-apks"); }

    static String installedVersion(Context context) {
        try { return context.getPackageManager().getPackageInfo(context.getPackageName(),0).versionName; }
        catch (PackageManager.NameNotFoundException impossible) { throw new IllegalStateException(impossible); }
    }

    static File prepare(Context context,ReleaseCatalog.Release release,int direction) throws IOException {
        File directory=cache(context);
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Cannot stage APK");
        File[] staged=directory.listFiles();
        if (staged!=null) for (File file:staged) {
            if (System.currentTimeMillis()-file.lastModified()>CACHE_LIFETIME) file.delete();
        }
        File file=File.createTempFile("verified-",".apk",directory);
        boolean verified=false;
        try {
            ReleaseCatalog.download(release,file);
            PackageManager manager=context.getPackageManager();
            PackageInfo installed=manager.getPackageInfo(context.getPackageName(),SIGNATURES);
            PackageInfo candidate=manager.getPackageArchiveInfo(file.getAbsolutePath(),SIGNATURES);
            if (candidate==null || !installed.packageName.equals(candidate.packageName)
                || !release.version.equals(candidate.versionName) || Long.compare(code(candidate),code(installed))!=direction
                || code(candidate)<=0 || !sameSigner(installed,candidate)) throw new ReleaseCatalog.InvalidApk();
            ReleaseCatalog.checkCancelled();
            verified=true;
            return file;
        } catch (PackageManager.NameNotFoundException error) { throw new ReleaseCatalog.InvalidApk(); }
        finally { if (!verified) file.delete(); }
    }

    static void install(Activity activity,File file,String name) {
        Intent intent=new Intent(Intent.ACTION_VIEW);
        Uri uri=Uri.parse("content://"+AUTHORITY).buildUpon().appendPath(file.getName()).appendPath(name).build();
        intent.setDataAndType(uri,MIME);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        ResolveInfo installer=activity.getPackageManager().resolveActivity(intent,
            PackageManager.MATCH_DEFAULT_ONLY|PackageManager.MATCH_SYSTEM_ONLY);
        if (installer==null) throw new android.content.ActivityNotFoundException();
        intent.setClassName(installer.activityInfo.packageName,installer.activityInfo.name);
        activity.startActivity(intent);
    }

    static String export(Context context,File file,String filename) throws IOException {
        ContentResolver resolver=context.getContentResolver();
        ContentValues metadata=new ContentValues();
        metadata.put(MediaStore.Downloads.DISPLAY_NAME,filename);
        metadata.put(MediaStore.Downloads.MIME_TYPE,MIME);
        metadata.put(MediaStore.Downloads.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS);
        metadata.put(MediaStore.Downloads.IS_PENDING,1);
        ReleaseCatalog.checkCancelled();
        Uri uri=resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,metadata);
        if (uri==null) throw new IOException("Cannot create download");
        boolean complete=false;
        try {
            try (OutputStream output=resolver.openOutputStream(uri)) {
                if (output==null || Files.copy(file.toPath(),output)!=file.length()) throw new IOException("Download copy failed");
            }
            ReleaseCatalog.checkCancelled();
            ContentValues ready=new ContentValues();
            ready.put(MediaStore.Downloads.IS_PENDING,0);
            if (resolver.update(uri,ready,null,null)!=1) throw new IOException("Cannot publish download");
            // MediaStore resolves duplicate names when the pending download is published.
            try (Cursor row=resolver.query(uri,new String[]{MediaStore.Downloads.DISPLAY_NAME},null,null,null)) {
                if (row==null || !row.moveToFirst()) throw new IOException("Cannot read saved download name");
                String savedName=row.getString(0);
                if (savedName==null || savedName.isEmpty()) throw new IOException("Missing saved download name");
                complete=true;
                return savedName;
            }
        } finally { if (!complete) resolver.delete(uri,null,null); }
    }

    private static long code(PackageInfo info) {
        return Build.VERSION.SDK_INT>=28?info.getLongVersionCode():info.versionCode;
    }

    private static boolean sameSigner(PackageInfo installed,PackageInfo candidate) {
        Signature[] known=signatures(installed),received=signatures(candidate);
        return known!=null && received!=null && known.length!=0 && known.length==received.length
            && new HashSet<>(Arrays.asList(known)).equals(new HashSet<>(Arrays.asList(received)));
    }

    private static Signature[] signatures(PackageInfo info) {
        if (Build.VERSION.SDK_INT<28) return info.signatures;
        return info.signingInfo==null?null:info.signingInfo.getApkContentsSigners();
    }
}
