package com.wifiauto;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * Detects a Wi-Fi captive portal and signs in to it.
 * Plain Java (no Android classes) so it can be tested on a computer.
 */
public class PortalLogin {

    public interface Opener { HttpURLConnection open(URL u) throws IOException; }
    public interface Log { void log(String s); }

    public static final int ONLINE = 0, SIGNED_IN = 1, FAILED = 2, NO_NETWORK = 3;

    public String checkUrl = "http://connectivitycheck.gstatic.com/generate_204";
    private final Opener opener;
    private final Log log;
    private final Map<String, Map<String, String>> cookies = new HashMap<>();
    public String lastMessage = "";

    private static final String UA =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36";

    public PortalLogin(Opener opener, Log log) {
        this.opener = opener != null ? opener : new Opener() {
            public HttpURLConnection open(URL u) throws IOException { return (HttpURLConnection) u.openConnection(); }
        };
        this.log = log != null ? log : new Log() { public void log(String s) { System.out.println(s); } };
    }

    static class Resp { int code; String location; String body = ""; URL url; }

    // ---------------------------------------------------------------- HTTP

    Resp fetch(URL u, String method, String data, String referer) throws IOException {
        HttpURLConnection c = opener.open(u);
        // This tool only ever talks to the connectivity check (plain http) or the captive
        // portal itself, which very often uses a self-signed certificate. Accept it.
        if (c instanceof HttpsURLConnection) trustAll((HttpsURLConnection) c);
        c.setInstanceFollowRedirects(false);
        c.setUseCaches(false);
        c.setConnectTimeout(8000);
        c.setReadTimeout(10000);
        c.setRequestMethod(method);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8");
        if (referer != null) c.setRequestProperty("Referer", referer);
        String ck = cookieHeader(u.getHost());
        if (ck != null) c.setRequestProperty("Cookie", ck);
        if (data != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            byte[] b = data.getBytes("UTF-8");
            c.setFixedLengthStreamingMode(b.length);
            OutputStream os = c.getOutputStream();
            os.write(b);
            os.close();
        }
        Resp r = new Resp();
        r.url = u;
        r.code = c.getResponseCode();
        r.location = c.getHeaderField("Location");
        List<String> sc = c.getHeaderFields().get("Set-Cookie");
        if (sc == null) sc = c.getHeaderFields().get("set-cookie");
        if (sc != null) for (String s : sc) storeCookie(u.getHost(), s);
        InputStream in = null;
        try { in = c.getInputStream(); } catch (IOException e) { in = c.getErrorStream(); }
        if (in != null) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n, total = 0;
            while ((n = in.read(buf)) > 0 && total < 2_000_000) { bo.write(buf, 0, n); total += n; }
            in.close();
            r.body = bo.toString("UTF-8");
        }
        c.disconnect();
        return r;
    }

    private void storeCookie(String host, String setCookie) {
        String kv = setCookie.split(";", 2)[0];
        int eq = kv.indexOf('=');
        if (eq <= 0) return;
        Map<String, String> m = cookies.get(host);
        if (m == null) { m = new LinkedHashMap<>(); cookies.put(host, m); }
        m.put(kv.substring(0, eq).trim(), kv.substring(eq + 1).trim());
    }

    private String cookieHeader(String host) {
        Map<String, String> m = cookies.get(host);
        if (m == null || m.isEmpty()) return null;
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : m.entrySet()) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    /** Campus login pages on a private IP often use self-signed certificates. */
    static boolean isPrivateHost(String host) {
        // Works for IPs and names like auth.college.ac.in that point to the campus firewall's internal address.
        try {
            for (InetAddress a : InetAddress.getAllByName(host))
                if (!(a.isSiteLocalAddress() || a.isLinkLocalAddress() || a.isLoopbackAddress())) return false;
            return true;
        } catch (Exception e) { return false; }
    }

    private static void trustAll(HttpsURLConnection c) {
        try {
            TrustManager[] tm = { new X509TrustManager() {
                public void checkClientTrusted(X509Certificate[] x, String s) {}
                public void checkServerTrusted(X509Certificate[] x, String s) {}
                public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            } };
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, tm, null);
            c.setSSLSocketFactory(ctx.getSocketFactory());
            c.setHostnameVerifier(new HostnameVerifier() {
                public boolean verify(String h, javax.net.ssl.SSLSession s) { return true; }
            });
        } catch (Exception ignored) {}
    }

    // ---------------------------------------------------------------- main flow

    /** Returns ONLINE, SIGNED_IN, FAILED or NO_NETWORK. */
    public int checkAndLogin(String user, String pass, String manualPortal) {
        Resp r;
        try {
            r = fetch(new URL(checkUrl), "GET", null, null);
        } catch (IOException e) {
            lastMessage = "No connection (" + e.getClass().getSimpleName() + ")";
            return NO_NETWORK;
        }
        if (r.code == 204) { lastMessage = "Online"; return ONLINE; }

        log.log("Signed out by Wi-Fi (check returned " + r.code + "). Signing in...");
        if (user == null || user.isEmpty() || pass == null || pass.isEmpty()) {
            lastMessage = "Signed out, but no username/password saved";
            log.log(lastMessage);
            return FAILED;
        }
        try {
            Resp page;
            if (manualPortal != null && !manualPortal.trim().isEmpty()) {
                page = follow(fetch(new URL(manualPortal.trim()), "GET", null, null));
            } else {
                page = follow(r);
            }
            log.log("Login page: " + page.url);
            boolean sent = doLogin(page, user, pass);
            if (!sent) {
                lastMessage = "Couldn't find a login form on " + page.url;
                log.log(lastMessage);
                return FAILED;
            }
            Thread.sleep(1500);
            Resp again = fetch(new URL(checkUrl), "GET", null, null);
            if (again.code == 204) {
                lastMessage = "Signed back in";
                log.log(lastMessage);
                return SIGNED_IN;
            }
            if (lastMessage.isEmpty() || lastMessage.startsWith("Sent")) lastMessage = "Login sent but still signed out";
            log.log("Still signed out after login: " + lastMessage);
            return FAILED;
        } catch (Exception e) {
            lastMessage = "Login error: " + e;
            log.log(lastMessage);
            return FAILED;
        }
    }

    private static final Pattern META_REFRESH = Pattern.compile(
        "<meta[^>]+http-equiv\\s*=\\s*[\"']?refresh[^>]*content\\s*=\\s*[\"'][^\"']*url\\s*=\\s*([^\"'>]+)",
        Pattern.CASE_INSENSITIVE);
    private static final Pattern JS_REDIRECT = Pattern.compile(
        "(?:window\\.|document\\.|top\\.|self\\.)?location(?:\\.href)?\\s*(?:=|\\.replace\\(|\\.assign\\()\\s*[\"']([^\"']+)[\"']",
        Pattern.CASE_INSENSITIVE);

    /** Follow HTTP, meta-refresh and simple JavaScript redirects until a page with a form. */
    Resp follow(Resp r) throws IOException {
        for (int hop = 0; hop < 6; hop++) {
            String next = null;
            if (r.code >= 300 && r.code < 400 && r.location != null) {
                next = r.location;
            } else if (!hasLoginForm(r.body)) {
                Matcher m = META_REFRESH.matcher(r.body);
                if (m.find()) next = m.group(1).trim();
                else {
                    m = JS_REDIRECT.matcher(r.body);
                    if (m.find()) next = m.group(1).trim();
                }
            }
            if (next == null) return r;
            URL nu = new URL(r.url, htmlDecode(next));
            r = fetch(nu, "GET", null, r.url.toString());
        }
        return r;
    }

    static boolean hasLoginForm(String body) {
        return Pattern.compile("type\\s*=\\s*[\"']?password", Pattern.CASE_INSENSITIVE).matcher(body).find()
            || body.contains("login.xml");
    }

    boolean doLogin(Resp page, String user, String pass) throws Exception {
        String url = page.url.toString().toLowerCase(Locale.ROOT);
        if (url.contains("httpclient.html") || page.body.contains("login.xml") || page.url.getPort() == 8090) {
            return sophosLogin(page, user, pass);
        }
        if (page.body.contains("hexMD5(") && page.body.toLowerCase(Locale.ROOT).contains("sendin")) {
            if (mikrotikLogin(page, user, pass)) return true;
        }
        return formLogin(page, user, pass);
    }

    // ---------------------------------------------------------------- Sophos / Cyberoam

    boolean sophosLogin(Resp page, String user, String pass) throws Exception {
        log.log("Looks like a Sophos/Cyberoam login page");
        URL base = new URL(page.url, "/");
        String data = "mode=191&username=" + enc(user) + "&password=" + enc(pass)
            + "&a=" + System.currentTimeMillis() + "&producttype=0";
        Resp r = fetch(new URL(base, "login.xml"), "POST", data, page.url.toString());
        Matcher m = Pattern.compile("<message>\\s*(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?\\s*</message>", Pattern.DOTALL).matcher(r.body);
        lastMessage = m.find() ? "Portal says: " + m.group(1).trim() : "Sent (HTTP " + r.code + ")";
        log.log(lastMessage);
        return true;
    }

    // ---------------------------------------------------------------- MikroTik CHAP

    boolean mikrotikLogin(Resp page, String user, String pass) throws Exception {
        Matcher m = Pattern.compile("hexMD5\\(\\s*'((?:\\\\[0-7]{1,3}|[^'])*)'\\s*\\+[^+]*\\+\\s*'((?:\\\\[0-7]{1,3}|[^'])*)'\\s*\\)").matcher(page.body);
        if (!m.find()) return false;
        log.log("Looks like a MikroTik hotspot page");
        byte[] id = octal(m.group(1)), ch = octal(m.group(2)), pw = pass.getBytes("ISO-8859-1");
        MessageDigest md = MessageDigest.getInstance("MD5");
        md.update(id); md.update(pw); md.update(ch);
        StringBuilder hex = new StringBuilder();
        for (byte b : md.digest()) hex.append(String.format("%02x", b & 0xff));

        Form f = null;
        for (Form x : parseForms(page.body)) if ("sendin".equalsIgnoreCase(x.name)) f = x;
        if (f == null) return false;
        Map<String, String> fields = new LinkedHashMap<>();
        for (Input in : f.inputs) if (in.name != null) fields.put(in.name, in.value == null ? "" : in.value);
        fields.put("username", user);
        fields.put("password", hex.toString());
        return submit(page, f, fields);
    }

    static byte[] octal(String s) {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length() && Character.isDigit(s.charAt(i + 1))) {
                int j = i + 1, v = 0;
                while (j < s.length() && j < i + 4 && s.charAt(j) >= '0' && s.charAt(j) <= '7') { v = v * 8 + (s.charAt(j) - '0'); j++; }
                bo.write(v);
                i = j - 1;
            } else bo.write((byte) c);
        }
        return bo.toByteArray();
    }

    // ---------------------------------------------------------------- generic HTML form

    static class Input { String tag, type, name, value; boolean checked; }
    static class Form { String name, action, method = "get"; List<Input> inputs = new ArrayList<>(); boolean hasPassword; }

    private static final Pattern FORM = Pattern.compile("<form\\b([^>]*)>(.*?)</form>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern FIELD = Pattern.compile("<(input|button|select|textarea)\\b([^>]*)>", Pattern.CASE_INSENSITIVE);
    private static final Pattern ATTR = Pattern.compile("([a-zA-Z_:][-\\w:.]*)(?:\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+)))?");

    static Map<String, String> attrs(String s) {
        Map<String, String> m = new HashMap<>();
        Matcher a = ATTR.matcher(s);
        while (a.find()) {
            String v = a.group(2) != null ? a.group(2) : a.group(3) != null ? a.group(3) : a.group(4);
            m.put(a.group(1).toLowerCase(Locale.ROOT), v == null ? "" : htmlDecode(v));
        }
        return m;
    }

    static List<Form> parseForms(String body) {
        List<Form> out = new ArrayList<>();
        Matcher fm = FORM.matcher(body);
        while (fm.find()) out.add(parseForm(fm.group(1), fm.group(2)));
        if (out.isEmpty() && hasLoginForm(body)) out.add(parseForm("", body)); // inputs without <form>
        return out;
    }

    static Form parseForm(String attrText, String inner) {
        Form f = new Form();
        Map<String, String> fa = attrs(attrText);
        f.name = fa.containsKey("name") ? fa.get("name") : fa.get("id");
        f.action = fa.get("action");
        if (fa.get("method") != null) f.method = fa.get("method").toLowerCase(Locale.ROOT);
        Matcher im = FIELD.matcher(inner);
        while (im.find()) {
            Map<String, String> a = attrs(im.group(2));
            Input in = new Input();
            in.tag = im.group(1).toLowerCase(Locale.ROOT);
            in.type = a.containsKey("type") ? a.get("type").toLowerCase(Locale.ROOT)
                : in.tag.equals("button") ? "submit" : in.tag.equals("input") ? "text" : in.tag;
            in.name = a.get("name");
            in.value = a.get("value");
            in.checked = a.containsKey("checked");
            if (in.tag.equals("select") && in.name != null) {
                int end = inner.toLowerCase(Locale.ROOT).indexOf("</select>", im.end());
                String opts = end > 0 ? inner.substring(im.end(), end) : "";
                Matcher om = Pattern.compile("<option\\b([^>]*)>", Pattern.CASE_INSENSITIVE).matcher(opts);
                String first = null, sel = null;
                while (om.find()) {
                    Map<String, String> oa = attrs(om.group(1));
                    String v = oa.containsKey("value") ? oa.get("value") : "";
                    if (first == null) first = v;
                    if (oa.containsKey("selected")) sel = v;
                }
                in.value = sel != null ? sel : first != null ? first : "";
            }
            if ("password".equals(in.type)) f.hasPassword = true;
            f.inputs.add(in);
        }
        return f;
    }

    boolean formLogin(Resp page, String user, String pass) throws Exception {
        Form f = null;
        for (Form x : parseForms(page.body)) if (x.hasPassword) { f = x; break; }
        if (f == null) return false;
        Map<String, String> fields = new LinkedHashMap<>();
        boolean userSet = false, submitSet = false;
        Map<String, Boolean> radioDone = new HashMap<>();
        for (Input in : f.inputs) {
            if (in.name == null || in.name.isEmpty()) continue;
            String t = in.type;
            if (t.equals("password")) fields.put(in.name, pass);
            else if (t.equals("hidden")) fields.put(in.name, in.value == null ? "" : in.value);
            else if (t.equals("checkbox")) fields.put(in.name, in.value == null || in.value.isEmpty() ? "on" : in.value);
            else if (t.equals("radio")) {
                if (!radioDone.containsKey(in.name) || in.checked) { fields.put(in.name, in.value == null ? "on" : in.value); radioDone.put(in.name, true); }
            } else if (t.equals("submit") || t.equals("image") || t.equals("button")) {
                if (!submitSet && !t.equals("button")) { fields.put(in.name, in.value == null ? "" : in.value); submitSet = true; }
            } else if (t.equals("reset") || t.equals("file")) {
                // skip
            } else if (!userSet && (t.equals("text") || t.equals("email") || t.equals("tel") || t.equals("number") || t.equals("textarea"))) {
                fields.put(in.name, user);
                userSet = true;
            } else fields.put(in.name, in.value == null ? "" : in.value);
        }
        // Many portals name the user field e.g. "username" but mark it hidden and fill it with JS.
        if (!userSet) for (String k : fields.keySet()) {
            String kl = k.toLowerCase(Locale.ROOT);
            if (kl.contains("user") || kl.contains("login") || kl.contains("email") || kl.equals("uid") || kl.equals("id")) {
                if (fields.get(k).isEmpty()) { fields.put(k, user); userSet = true; break; }
            }
        }
        log.log("Filling login form (" + fields.keySet() + ")");
        return submit(page, f, fields);
    }

    boolean submit(Resp page, Form f, Map<String, String> fields) throws Exception {
        URL action = (f.action == null || f.action.trim().isEmpty() || f.action.startsWith("javascript"))
            ? page.url : new URL(page.url, f.action.trim());
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : fields.entrySet()) {
            if (sb.length() > 0) sb.append('&');
            sb.append(enc(e.getKey())).append('=').append(enc(e.getValue()));
        }
        Resp r;
        if ("post".equals(f.method)) r = fetch(action, "POST", sb.toString(), page.url.toString());
        else {
            String q = action.toString();
            q = q.replaceAll("\\?.*$", "") + "?" + sb;
            r = fetch(new URL(q), "GET", null, page.url.toString());
        }
        // follow redirects after login (some portals finish the login on the next page)
        for (int i = 0; i < 4 && r.code >= 300 && r.code < 400 && r.location != null; i++)
            r = fetch(new URL(r.url, r.location), "GET", null, r.url.toString());
        String text = r.body.replaceAll("(?s)<script.*?</script>|<style.*?</style>", " ")
            .replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
        lastMessage = "Sent. Portal replied: " + (text.length() > 160 ? text.substring(0, 160) + "…" : text);
        log.log(lastMessage);
        return true;
    }

    // ---------------------------------------------------------------- utils

    static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8"); } catch (Exception e) { return s; }
    }

    static String htmlDecode(String s) {
        return s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&#x2F;", "/").replace("&#47;", "/");
    }

    /** Command-line test: java PortalLogin user pass [portalUrl] [checkUrl] */
    public static void main(String[] a) {
        PortalLogin p = new PortalLogin(null, null);
        if (a.length > 3) p.checkUrl = a[3];
        int res = p.checkAndLogin(a[0], a[1], a.length > 2 ? a[2] : null);
        System.out.println("RESULT=" + res + " " + p.lastMessage);
    }
}
