package kr.archikhc.minibrowser;

import java.net.URLEncoder;
import java.util.regex.Pattern;

final class Urls {
    private static final Pattern SCHEME = Pattern.compile("^[A-Za-z][A-Za-z0-9+.\\-]*://.*");
    private static final Pattern LOCAL = Pattern.compile(
            "^(localhost|\\d{1,3}(\\.\\d{1,3}){3})(:\\d+)?([/?#].*)?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern HOSTPORT = Pattern.compile("^[A-Za-z0-9\\-]+:\\d+([/?#].*)?$");
    private static final Pattern DOMAIN = Pattern.compile("^[^/?#]+\\.[^/?#.]{2,}(:\\d+)?([/?#].*)?$");

    private Urls() { }

    /** Turns typed text into an address. Returns null for empty or blocked input. */
    static String normalize(String text) {
        if (text == null) return null;
        String t = text.trim();
        if (t.length() == 0) return null;
        String low = t.toLowerCase();
        if (low.startsWith("javascript:") || low.startsWith("vbscript:") || low.startsWith("data:")) return null;
        if (low.startsWith("mini://")) return low;
        if (low.startsWith("about:")) return t;
        if (SCHEME.matcher(t).matches()) return t;
        if (t.indexOf(' ') < 0) {
            if (LOCAL.matcher(t).matches() || HOSTPORT.matcher(t).matches()) return "http://" + t;
            if (DOMAIN.matcher(t).matches()) return "https://" + t;
        }
        try {
            return "https://www.google.com/search?q=" + URLEncoder.encode(t, "UTF-8");
        } catch (Exception e) {
            return null;
        }
    }

    static String host(String url) {
        try {
            String h = android.net.Uri.parse(url).getHost();
            return h == null ? url : h;
        } catch (Exception e) {
            return url;
        }
    }
}
