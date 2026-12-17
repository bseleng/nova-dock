package local.nova.dock;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Downloads come only from the public Nova Dock releases and GitHub's release CDN. */
final class ReleaseCatalog {
    private static final String API="https://api.github.com/repos/bseleng/nova-dock/releases?per_page=30";
    private static final String DOWNLOAD="https://github.com/bseleng/nova-dock/releases/download/";
    private static final int CATALOG_LIMIT=512*1024, APK_LIMIT=16*1024*1024, PAGE_LIMIT=5;
    private static final String NUMBER="(?:0|[1-9][0-9]{0,5})";
    private static final Pattern VERSION=Pattern.compile(NUMBER+"\\."+NUMBER+"\\."+NUMBER);
    private static final Pattern SHA256=Pattern.compile("sha256:[0-9a-f]{64}");

    static final class Release {
        final String version,notes,digest;
        final long size;

        private Release(String version,String notes,String digest,long size) {
            this.version=version;
            this.notes=notes;
            this.digest=digest;
            this.size=size;
        }

        String tag() { return "v"+version; }
        String filename() { return "Nova-Dock-"+version+".apk"; }
        String url() { return DOWNLOAD+tag()+"/"+filename(); }
    }

    private ReleaseCatalog() { }

    static List<Release> fetch() throws IOException,JSONException {
        ByteArrayOutputStream output=new ByteArrayOutputStream();
        receive(new URL(API),output,CATALOG_LIMIT,false);
        return parse(new JSONArray(output.toString(StandardCharsets.UTF_8.name())));
    }

    static List<Release> parse(JSONArray json) {
        TreeMap<String,Release> ordered=new TreeMap<>((left,right)->compare(right,left));
        for (int i=0;i<json.length();i++) {
            JSONObject item=json.optJSONObject(i);
            if (item==null || item.optBoolean("draft") || item.optString("published_at","").isEmpty()
                || item.isNull("published_at")) continue;
            String tag=item.optString("tag_name"),version=tag.startsWith("v")?tag.substring(1):"";
            if (!VERSION.matcher(version).matches() || ordered.containsKey(version)) continue;
            JSONArray assets=item.optJSONArray("assets");
            if (assets==null) continue;
            String filename="Nova-Dock-"+version+".apk", url=DOWNLOAD+tag+"/"+filename;
            for (int j=0;j<assets.length();j++) {
                JSONObject asset=assets.optJSONObject(j);
                if (asset==null || !filename.equals(asset.optString("name")) || !"uploaded".equals(asset.optString("state"))
                    || !url.equals(asset.optString("browser_download_url"))) continue;
                long size=asset.optLong("size");
                String digest=asset.optString("digest");
                if (size>0 && size<=APK_LIMIT && SHA256.matcher(digest).matches()) {
                    ordered.put(version,new Release(version,item.optString("body",""),digest.substring(7),size));
                    break;
                }
            }
        }
        List<Release> result=new ArrayList<>(PAGE_LIMIT);
        for (Release release:ordered.values()) {
            result.add(release);
            if (result.size()==PAGE_LIMIT) break;
        }
        return result;
    }

    static int compare(String left,String right) {
        if (!VERSION.matcher(left).matches() || !VERSION.matcher(right).matches()) {
            throw new IllegalArgumentException("Invalid release version");
        }
        String[] parts=left.split("\\."),other=right.split("\\.");
        for (int i=0;i<parts.length;i++) {
            int difference=Integer.compare(Integer.parseInt(parts[i]),Integer.parseInt(other[i]));
            if (difference!=0) return difference;
        }
        return 0;
    }

    static String notes(String body,boolean russian) {
        String section=russian?"## Русский":"## English";
        StringBuilder text=new StringBuilder();
        boolean selected=false;
        int lines=0;
        for (String line:body.split("\\r?\\n")) {
            line=line.trim();
            if (line.startsWith("## ")) {
                if (selected) break;
                selected=line.equalsIgnoreCase(section);
            } else if (selected && (line.startsWith("- ") || line.startsWith("* "))) {
                String detail=line.substring(2).trim();
                if (detail.isEmpty()) continue;
                if (lines++>0) text.append("\n\n");
                text.append("• ").append(detail,0,Math.min(detail.length(),240));
                if (lines==6) break;
            }
        }
        return text.toString();
    }

    static void download(Release release,File output) throws IOException {
        MessageDigest sha256;
        try { sha256=MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
        try (DigestOutputStream stream=new DigestOutputStream(new FileOutputStream(output),sha256)) {
            if (receive(new URL(release.url()),stream,release.size,true)!=release.size) throw new InvalidApk();
        }
        StringBuilder actual=new StringBuilder(64);
        for (byte value:sha256.digest()) {
            actual.append(Character.forDigit((value&255)>>>4,16)).append(Character.forDigit(value&15,16));
        }
        if (!release.digest.contentEquals(actual)) throw new InvalidApk();
    }

    private static long receive(URL url,OutputStream output,long limit,boolean apk) throws IOException {
        long start=System.nanoTime();
        for (int redirects=0;redirects<4;redirects++) {
            checkCancelled();
            HttpsURLConnection connection=(HttpsURLConnection)url.openConnection();
            try {
                connection.setConnectTimeout(8000);
                connection.setReadTimeout(10000);
                connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty("User-Agent","NovaDock");
                if (!apk) connection.setRequestProperty("Accept","application/vnd.github+json");
                int status=connection.getResponseCode();
                if (apk && (status==301 || status==302 || status==303 || status==307 || status==308)) {
                    String location=connection.getHeaderField("Location");
                    if (location==null) throw new IOException("Missing download location");
                    URL next=new URL(url,location);
                    if (!"https".equals(next.getProtocol()) || !"release-assets.githubusercontent.com".equals(next.getHost())
                        || next.getUserInfo()!=null || (next.getPort()!=-1 && next.getPort()!=443)) {
                        throw new IOException("Unexpected download location");
                    }
                    url=next;
                    continue;
                }
                if (status!=200) throw new IOException("GitHub status "+status);
                if (connection.getContentLengthLong()>limit) throw new IOException("Response too large");
                try (InputStream input=connection.getInputStream()) {
                    byte[] buffer=new byte[16*1024];
                    long total=0;
                    for (int count;(count=input.read(buffer))!=-1;) {
                        checkCancelled();
                        total+=count;
                        if (total>limit) throw new IOException("Response too large");
                        if (System.nanoTime()-start>40_000_000_000L) throw new IOException("GitHub request timed out");
                        output.write(buffer,0,count);
                    }
                    return total;
                }
            } finally { connection.disconnect(); }
        }
        throw new IOException("Too many redirects");
    }

    static void checkCancelled() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
    }

    static final class InvalidApk extends IOException { }
}
