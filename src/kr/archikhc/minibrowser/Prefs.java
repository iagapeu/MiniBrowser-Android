package kr.archikhc.minibrowser;

import android.content.Context;
import android.os.Environment;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Settings. If /sdcard/ArchiKHC/MiniBrowser/settings.json exists it is read first
 * (portable mode); otherwise the file inside the app is used.
 */
final class Prefs {
    static final String HOME = "mini://home";

    static final class Site {
        String name;
        String url;

        Site(String n, String u) {
            name = n;
            url = u;
        }
    }

    final List<Site> sites = new ArrayList<Site>();
    final Set<String> grantedHosts = new LinkedHashSet<String>();
    String startPage = HOME;
    int keepAwake = 0;          // 0 always, 1 only while charging, 2 off
    int brightness = 0;         // 0 follow system, else 1..100
    boolean bootStart = true;
    boolean cornerButton = true;
    int cornerPos = 0;          // 0 top right, 1 top left, 2 bottom right, 3 bottom left
    int cornerOpacity = 40;
    int refreshMin = 0;
    int zoom = 100;
    boolean desktopMode = false;
    boolean lockTask = false;
    boolean firstRunDone = false;
    long lastUpdateCheck = 0;
    String homepage = Config.HOMEPAGE;
    String blog = Config.BLOG;

    /** True when the settings were read from the public folder. */
    boolean portable = false;

    static File externalFile() {
        return new File(new File(Environment.getExternalStorageDirectory(), Config.DATA_DIR), "settings.json");
    }

    static File internalFile(Context c) {
        return new File(c.getFilesDir(), "settings.json");
    }

    static Prefs load(Context c) {
        Prefs p = new Prefs();
        File f = null;
        try {
            File ext = externalFile();
            if (ext.isFile() && ext.canRead()) {
                f = ext;
                p.portable = true;
            }
        } catch (Exception ignored) {
            f = null;
        }
        if (f == null) {
            File in = internalFile(c);
            if (in.isFile()) f = in;
        }
        if (f != null) {
            try {
                p.fromJson(new JSONObject(read(f)));
            } catch (Exception e) {
                // A broken file must not stop the app; keep a copy and use defaults.
                try {
                    f.renameTo(new File(f.getPath() + ".bad"));
                } catch (Exception ignored) {
                    // nothing more to do
                }
                Prefs d = new Prefs();
                d.portable = p.portable;
                return d;
            }
        }
        return p;
    }

    private void fromJson(JSONObject j) throws Exception {
        sites.clear();
        JSONArray a = j.optJSONArray("sites");
        if (a != null) {
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                String u = o.optString("url", "");
                if (u.length() == 0) continue;
                String n = o.optString("name", u);
                sites.add(new Site(n.length() == 0 ? u : n, u));
            }
        }
        grantedHosts.clear();
        JSONArray g = j.optJSONArray("grantedHosts");
        if (g != null) for (int i = 0; i < g.length(); i++) grantedHosts.add(g.getString(i));
        startPage = j.optString("startPage", HOME);
        if (startPage.length() == 0) startPage = HOME;
        keepAwake = clamp(j.optInt("keepAwake", 0), 0, 2);
        brightness = clamp(j.optInt("brightness", 0), 0, 100);
        bootStart = j.optBoolean("bootStart", true);
        cornerButton = j.optBoolean("cornerButton", true);
        cornerPos = clamp(j.optInt("cornerPos", 0), 0, 3);
        cornerOpacity = clamp(j.optInt("cornerOpacity", 40), 5, 100);
        refreshMin = clamp(j.optInt("refreshMin", 0), 0, 1440);
        zoom = clamp(j.optInt("zoom", 100), 50, 300);
        desktopMode = j.optBoolean("desktopMode", false);
        lockTask = j.optBoolean("lockTask", false);
        firstRunDone = j.optBoolean("firstRunDone", false);
        lastUpdateCheck = j.optLong("lastUpdateCheck", 0);
        homepage = j.optString("homepage", Config.HOMEPAGE);
        blog = j.optString("blog", Config.BLOG);
    }

    private JSONObject toJson() throws Exception {
        JSONObject j = new JSONObject();
        JSONArray a = new JSONArray();
        for (Site s : sites) {
            JSONObject o = new JSONObject();
            o.put("name", s.name);
            o.put("url", s.url);
            a.put(o);
        }
        j.put("sites", a);
        JSONArray g = new JSONArray();
        for (String h : grantedHosts) g.put(h);
        j.put("grantedHosts", g);
        j.put("startPage", startPage);
        j.put("keepAwake", keepAwake);
        j.put("brightness", brightness);
        j.put("bootStart", bootStart);
        j.put("cornerButton", cornerButton);
        j.put("cornerPos", cornerPos);
        j.put("cornerOpacity", cornerOpacity);
        j.put("refreshMin", refreshMin);
        j.put("zoom", zoom);
        j.put("desktopMode", desktopMode);
        j.put("lockTask", lockTask);
        j.put("firstRunDone", firstRunDone);
        j.put("lastUpdateCheck", lastUpdateCheck);
        j.put("homepage", homepage);
        j.put("blog", blog);
        return j;
    }

    /** Saves to the public folder in portable mode, otherwise inside the app. */
    boolean save(Context c) {
        File target = portable ? externalFile() : internalFile(c);
        try {
            File dir = target.getParentFile();
            if (dir != null && !dir.isDirectory() && !dir.mkdirs()) throw new Exception("mkdirs");
            File tmp = new File(target.getPath() + ".tmp");
            FileOutputStream out = new FileOutputStream(tmp);
            try {
                out.write(toJson().toString(2).getBytes("UTF-8"));
            } finally {
                out.close();
            }
            if (target.exists() && !target.delete()) throw new Exception("delete");
            if (!tmp.renameTo(target)) throw new Exception("rename");
            return true;
        } catch (Exception e) {
            if (portable) {
                // Public folder is not writable (permission). Fall back to the app folder.
                portable = false;
                return save(c);
            }
            return false;
        }
    }

    /** Turns portable mode on or off. Returns false if the public folder cannot be written. */
    boolean setPortable(Context c, boolean on) {
        if (on == portable) return true;
        if (on) {
            portable = true;
            if (!save(c)) return false;
            return portable;
        }
        File ext = externalFile();
        try {
            if (ext.exists()) {
                File bak = new File(ext.getPath() + ".bak");
                if (bak.exists()) bak.delete();
                ext.renameTo(bak);
            }
        } catch (Exception ignored) {
            // the old file may stay; the internal copy is written below
        }
        portable = false;
        return save(c);
    }

    boolean isRegisteredHost(String host) {
        if (host == null || host.length() == 0) return false;
        if (grantedHosts.contains(host)) return true;
        for (Site s : sites) {
            try {
                String h = android.net.Uri.parse(s.url).getHost();
                if (host.equalsIgnoreCase(h)) return true;
            } catch (Exception ignored) {
                // skip unreadable address
            }
        }
        return false;
    }

    static int clamp(int v, int min, int max) {
        return v < min ? min : (v > max ? max : v);
    }

    private static String read(File f) throws Exception {
        InputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            return new String(b.toByteArray(), "UTF-8");
        } finally {
            in.close();
        }
    }
}
