package com.neuq.tt;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * 教务 Cookie 的最小实现：保留 Domain/Path/Expires/Secure/HttpOnly，
 * 只向匹配的 host/path 发送，Secure Cookie 只走 HTTPS。
 * Cookie 值不写日志；持久化由 Bridge 交给 SecureStore 加密。
 */
final class CookieJar {
    private final List<Cookie> list = new ArrayList<>();

    static final class Cookie {
        String name, value, domain, path;
        long expires = Long.MAX_VALUE;
        boolean secure, httpOnly;

        JSONObject toJson() throws Exception {
            return new JSONObject().put("name", name).put("value", value)
                .put("domain", domain).put("path", path).put("expires", expires)
                .put("secure", secure).put("httpOnly", httpOnly);
        }

        static Cookie fromJson(JSONObject o) {
            Cookie c = new Cookie();
            c.name = o.optString("name", "");
            c.value = o.optString("value", "");
            c.domain = o.optString("domain", "").toLowerCase(Locale.US);
            c.path = o.optString("path", "/");
            c.expires = o.optLong("expires", Long.MAX_VALUE);
            c.secure = o.optBoolean("secure", false);
            c.httpOnly = o.optBoolean("httpOnly", false);
            return c;
        }
    }

    synchronized void clear() { list.clear(); }

    synchronized String header(String urlStr) {
        try {
            URL u = new URL(urlStr);
            String host = u.getHost().toLowerCase(Locale.US);
            String path = u.getPath();
            if (path == null || path.length() == 0) path = "/";
            boolean https = "https".equalsIgnoreCase(u.getProtocol());
            long now = System.currentTimeMillis();
            StringBuilder sb = new StringBuilder();
            Iterator<Cookie> it = list.iterator();
            while (it.hasNext()) {
                Cookie c = it.next();
                if (c.name.length() == 0 || c.value.length() == 0) { it.remove(); continue; }
                if (c.expires > 0 && c.expires < now) { it.remove(); continue; }
                if (!domainMatch(c.domain, host)) continue;
                if (!pathMatch(c.path, path)) continue;
                if (c.secure && !https) continue;
                if (sb.length() > 0) sb.append("; ");
                sb.append(c.name).append('=').append(c.value);
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    synchronized void store(String urlStr, List<String> setCookieLines) {
        URL u;
        try { u = new URL(urlStr); } catch (Exception e) { return; }
        String host = u.getHost().toLowerCase(Locale.US);
        String reqPath = u.getPath();
        if (reqPath == null || reqPath.length() == 0) reqPath = "/";
        long now = System.currentTimeMillis();
        for (String line : setCookieLines) {
            if (line == null || line.length() == 0) continue;
            String[] parts = line.split(";");
            int eq = parts[0].indexOf('=');
            if (eq <= 0) continue;
            String name = parts[0].substring(0, eq).trim();
            String value = parts[0].substring(eq + 1).trim();
            if (name.length() == 0) continue;

            String domain = null;
            String path = null;
            long expires = Long.MAX_VALUE;
            boolean secure = false, httpOnly = false;
            for (int i = 1; i < parts.length; i++) {
                String attr = parts[i].trim();
                int aeq = attr.indexOf('=');
                String k = (aeq < 0 ? attr : attr.substring(0, aeq)).trim().toLowerCase(Locale.US);
                String v = aeq < 0 ? "" : attr.substring(aeq + 1).trim();
                if (k.equals("domain") && v.length() > 0) {
                    domain = v.toLowerCase(Locale.US);
                    if (domain.startsWith(".")) domain = domain.substring(1);
                } else if (k.equals("path") && v.length() > 0) {
                    path = v;
                } else if (k.equals("max-age")) {
                    try {
                        long sec = Long.parseLong(v);
                        expires = sec <= 0 ? 0 : now + sec * 1000L;
                    } catch (Exception ignored) {}
                } else if (k.equals("expires") && expires == Long.MAX_VALUE) {
                    long t = parseDate(v);
                    if (t > 0) expires = t;
                } else if (k.equals("secure")) {
                    secure = true;
                } else if (k.equals("httponly")) {
                    httpOnly = true;
                }
            }
            if (domain == null || domain.length() == 0) domain = host;
            else if (!domainMatch(domain, host)) continue;
            if (path == null || path.length() == 0) path = defaultPath(reqPath);
            if (!path.startsWith("/")) path = "/" + path;

            if (value.length() == 0 || value.equalsIgnoreCase("null") || (expires > 0 && expires < now)) {
                removeMatching(name, domain, path);
                continue;
            }
            removeMatching(name, domain, path);
            Cookie c = new Cookie();
            c.name = name; c.value = value; c.domain = domain; c.path = path;
            c.expires = expires; c.secure = secure; c.httpOnly = httpOnly;
            list.add(c);
        }
    }

    synchronized String dump() {
        try {
            JSONArray a = new JSONArray();
            for (Cookie c : list) a.put(c.toJson());
            return a.toString();
        } catch (Exception e) { return "[]"; }
    }

    synchronized void loadJson(String json) {
        list.clear();
        if (json == null || json.length() == 0) return;
        try {
            JSONArray a = new JSONArray(json);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null) list.add(Cookie.fromJson(o));
            }
        } catch (Exception ignored) {}
        prune();
    }

    /** 旧版是按 host 用 \u0001/\u0002/\u0003 拼的 name=value，只迁移一次。 */
    synchronized void loadLegacy(String legacy) {
        list.clear();
        if (legacy == null || legacy.length() == 0) return;
        for (String seg : legacy.split("\u0001")) {
            int p = seg.indexOf('\u0002');
            if (p < 0) continue;
            String host = seg.substring(0, p).toLowerCase(Locale.US);
            for (String kv : seg.substring(p + 1).split("\u0003")) {
                int q = kv.indexOf('=');
                if (q <= 0) continue;
                Cookie c = new Cookie();
                c.name = kv.substring(0, q);
                c.value = kv.substring(q + 1);
                c.domain = host; c.path = "/";
                list.add(c);
            }
        }
        prune();
    }

    private void prune() {
        long now = System.currentTimeMillis();
        Iterator<Cookie> it = list.iterator();
        while (it.hasNext()) {
            Cookie c = it.next();
            if (c.name.length() == 0 || c.value.length() == 0 || (c.expires > 0 && c.expires < now)) it.remove();
        }
    }

    private void removeMatching(String name, String domain, String path) {
        Iterator<Cookie> it = list.iterator();
        while (it.hasNext()) {
            Cookie c = it.next();
            if (c.name.equals(name) && c.domain.equals(domain) && c.path.equals(path)) it.remove();
        }
    }

    private static String defaultPath(String reqPath) {
        int slash = reqPath.lastIndexOf('/');
        if (slash <= 0) return "/";
        return reqPath.substring(0, slash);
    }

    private static boolean domainMatch(String domain, String host) {
        if (domain == null || domain.length() == 0) return false;
        String d = domain.startsWith(".") ? domain.substring(1) : domain;
        return host.equals(d) || host.endsWith("." + d);
    }

    private static boolean pathMatch(String cookiePath, String reqPath) {
        if (cookiePath == null || cookiePath.length() == 0) return true;
        if (reqPath.equals(cookiePath)) return true;
        if (!reqPath.startsWith(cookiePath)) return false;
        return cookiePath.endsWith("/") || reqPath.charAt(cookiePath.length()) == '/';
    }

    private static long parseDate(String v) {
        String[] patterns = {
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "EEE, dd-MMM-yyyy HH:mm:ss zzz",
            "EEE, dd MMM yyyy HH:mm:ss 'GMT'"
        };
        for (String p : patterns) {
            try {
                SimpleDateFormat f = new SimpleDateFormat(p, Locale.US);
                f.setTimeZone(TimeZone.getTimeZone("GMT"));
                Date d = f.parse(v);
                if (d != null) return d.getTime();
            } catch (Exception ignored) {}
        }
        return 0;
    }
}
