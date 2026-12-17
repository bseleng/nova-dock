package local.nova.dock;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;

/** Grants the system installer temporary read access to a single verified cached APK. */
public final class UpdateApkProvider extends ContentProvider {
    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) { return UpdateApk.MIME; }

    @Override public ParcelFileDescriptor openFile(Uri uri,String mode) throws FileNotFoundException {
        File file=file(uri);
        if (!"r".equals(mode) || file==null) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String sort) {
        File file=file(uri);
        if (file==null || !file.isFile()) return null;
        String[] columns=projection==null?new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE}:projection;
        Object[] values=new Object[columns.length];
        for (int i=0;i<columns.length;i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(columns[i])) values[i]=uri.getLastPathSegment();
            if (OpenableColumns.SIZE.equals(columns[i])) values[i]=file.length();
        }
        MatrixCursor cursor=new MatrixCursor(columns,1);
        cursor.addRow(values);
        return cursor;
    }

    private File file(Uri uri) {
        List<String> path=uri.getPathSegments();
        if (path.size()!=2 || !path.get(0).matches("verified-[0-9]+\\.apk")
            || !path.get(1).matches("Nova-Dock-[0-9]+\\.[0-9]+\\.[0-9]+\\.apk")) return null;
        return new File(UpdateApk.cache(getContext()),path.get(0));
    }

    @Override public Uri insert(Uri uri,ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri,ContentValues values,String selection,String[] args) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri,String selection,String[] args) { throw new UnsupportedOperationException(); }
}
