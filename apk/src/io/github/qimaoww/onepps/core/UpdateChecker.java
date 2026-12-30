package io.github.qimaoww.onepps.core;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class UpdateChecker {
    public static final String REPO = "qimaoww/OnePPS";
    public static final String RELEASES_PAGE = "https://github.com/" + REPO + "/releases";
    private static final String API_LATEST = "https://api.github.com/repos/" + REPO + "/releases/latest";
    private static final String WEB_LATEST = "https://github.com/" + REPO + "/releases/latest";
    private static final int CONNECT_TIMEOUT_MS = 6000;
    private static final int READ_TIMEOUT_MS = 8000;

    public static final class CheckResult {
        public final boolean ok;
        public final boolean hasUpdate;
        public final String currentVersion;
        public final String latestTag;
        public final String htmlUrl;
        public final String notes;
        public final String error;

        public CheckResult(boolean ok, boolean hasUpdate, String currentVersion,
                           String latestTag, String htmlUrl, String notes, String error) {
            this.ok = ok;
            this.hasUpdate = hasUpdate;
            this.currentVersion = currentVersion;
            this.latestTag = latestTag;
            this.htmlUrl = htmlUrl;
            this.notes = notes;
            this.error = error;
        }
    }

    private UpdateChecker() {}

    public static CheckResult checkLatest(String currentVersion) {
        String cur = normalizeDisplayTag(currentVersion);
        try {
            CheckResult apiRes = queryGitHubApi(cur);
            if (apiRes != null) return apiRes;
        } catch (Exception ignored) {
            // Fall back to redirect probe below (avoids unauthenticated REST API rate limits)
        }
        try {
            CheckResult webRes = queryWebRedirect(cur);
            if (webRes != null) return webRes;
        } catch (Exception e) {
            return new CheckResult(false, false, cur, "", RELEASES_PAGE, "", e.getMessage());
        }
        return new CheckResult(false, false, cur, "", RELEASES_PAGE, "", "network");
    }

    private static CheckResult queryGitHubApi(String currentTag) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(API_LATEST).openConnection();
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(READ_TIMEOUT_MS);
        conn.setRequestProperty("Accept", "application/vnd.github+json");
        conn.setRequestProperty("User-Agent", "OnePPS/" + stripLeadingV(currentTag));
        try {
            int code = conn.getResponseCode();
            if (code == 404) {
                return new CheckResult(true, false, currentTag, currentTag, RELEASES_PAGE, "", "");
            }
            if (code != 200) {
                return null;
            }
            String body = readStream(conn.getInputStream());
            JSONObject obj = new JSONObject(body);
            String tag = obj.optString("tag_name", "").trim();
            if (tag.isEmpty()) return null;
            String htmlUrl = sanitizeReleaseUrl(obj.optString("html_url", ""), tag);
            String notes = cleanNotes(obj.optString("body", ""));
            boolean hasUpdate = compareVersions(tag, currentTag) > 0;
            return new CheckResult(true, hasUpdate, currentTag, normalizeDisplayTag(tag), htmlUrl, notes, "");
        } finally {
            conn.disconnect();
        }
    }

    private static CheckResult queryWebRedirect(String currentTag) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(WEB_LATEST).openConnection();
        conn.setRequestMethod("GET");
        conn.setInstanceFollowRedirects(false);
        conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(READ_TIMEOUT_MS);
        conn.setRequestProperty("User-Agent", "OnePPS/" + stripLeadingV(currentTag));
        try {
            int code = conn.getResponseCode();
            if (code >= 300 && code < 400) {
                String loc = conn.getHeaderField("Location");
                if (loc != null) {
                    int idx = loc.indexOf("/releases/tag/");
                    if (idx >= 0) {
                        String tag = loc.substring(idx + "/releases/tag/".length()).trim();
                        int q = tag.indexOf('?');
                        if (q >= 0) tag = tag.substring(0, q);
                        int h = tag.indexOf('#');
                        if (h >= 0) tag = tag.substring(0, h);
                        if (!tag.isEmpty()) {
                            String url = sanitizeReleaseUrl(loc, tag);
                            boolean hasUpdate = compareVersions(tag, currentTag) > 0;
                            return new CheckResult(true, hasUpdate, currentTag, normalizeDisplayTag(tag), url, "", "");
                        }
                    }
                    if (loc.endsWith("/releases")) {
                        return new CheckResult(true, false, currentTag, currentTag, RELEASES_PAGE, "", "");
                    }
                }
            }
            return null;
        } finally {
            conn.disconnect();
        }
    }

    private static String readStream(InputStream is) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            char[] buf = new char[2048];
            int n;
            int total = 0;
            while ((n = br.read(buf)) >= 0 && total < 128 * 1024) {
                sb.append(buf, 0, n);
                total += n;
            }
        }
        return sb.toString();
    }

    public static String normalizeDisplayTag(String raw) {
        if (raw == null) return "v0.0.0";
        String s = raw.trim();
        if (s.isEmpty()) return "v0.0.0";
        return (s.startsWith("v") || s.startsWith("V")) ? ("v" + s.substring(1)) : ("v" + s);
    }

    public static String stripLeadingV(String raw) {
        if (raw == null) return "0.0.0";
        String s = raw.trim();
        if (s.startsWith("v") || s.startsWith("V")) return s.substring(1);
        return s;
    }

    public static String sanitizeReleaseUrl(String rawUrl, String tag) {
        String prefix = "https://github.com/" + REPO + "/releases";
        if (rawUrl != null && rawUrl.startsWith(prefix)) {
            return rawUrl;
        }
        if (tag != null && !tag.isEmpty()) {
            return prefix + "/tag/" + tag;
        }
        return RELEASES_PAGE;
    }

    public static String cleanNotes(String raw) {
        if (raw == null) return "";
        String[] lines = raw.replace("\r\n", "\n").replace('\r', '\n').split("\n");
        List<String> cleaned = new ArrayList<>();
        for (String line : lines) {
            String t = line.trim();
            if (t.isEmpty()) continue;
            boolean isHeading = t.startsWith("#");
            while (t.startsWith("#")) t = t.substring(1).trim();
            t = t.replace("**", "").replace("`", "");
            if (t.isEmpty()) continue;
            if (isHeading && t.toLowerCase(Locale.US).startsWith("onepps v")) continue;
            if (isHeading && (t.contains("签名") || t.contains("校验") || t.toLowerCase(Locale.US).contains("sha-256"))) break;
            if (t.startsWith("- ") || t.startsWith("* ")) {
                String body = t.substring(2).trim();
                // Merge dangling "小标题：" parent bullet with its immediate child bullet
                if (!cleaned.isEmpty()) {
                    String prev = cleaned.get(cleaned.size() - 1);
                    if (prev.startsWith("• ") && (prev.endsWith("：") || prev.endsWith(":"))) {
                        cleaned.set(cleaned.size() - 1, prev + body);
                        continue;
                    }
                }
                cleaned.add("• " + body);
            } else if (isHeading) {
                cleaned.add("【" + t + "】");
            } else {
                cleaned.add(t);
            }
            if (cleaned.size() >= 10) break;
        }
        StringBuilder out = new StringBuilder();
        for (String item : cleaned) {
            if (out.length() > 0) out.append('\n');
            out.append(item);
            if (out.length() >= 520) break;
        }
        String res = out.toString().trim();
        if (res.length() > 540) {
            res = res.substring(0, 537) + "…";
        }
        return res;
    }

    // SemVer + prerelease natural comparator: >0 if a > b, <0 if a < b, 0 if equal
    public static int compareVersions(String a, String b) {
        String sa = stripLeadingV(a);
        String sb = stripLeadingV(b);
        int pa = sa.indexOf('-');
        int pb = sb.indexOf('-');
        String coreA = pa >= 0 ? sa.substring(0, pa) : sa;
        String coreB = pb >= 0 ? sb.substring(0, pb) : sb;
        String preA = pa >= 0 ? sa.substring(pa + 1) : "";
        String preB = pb >= 0 ? sb.substring(pb + 1) : "";

        int[] numsA = parseCoreNumbers(coreA);
        int[] numsB = parseCoreNumbers(coreB);
        int len = Math.max(numsA.length, numsB.length);
        for (int i = 0; i < len; i++) {
            int va = i < numsA.length ? numsA[i] : 0;
            int vb = i < numsB.length ? numsB[i] : 0;
            if (va != vb) return Integer.compare(va, vb);
        }

        if (preA.isEmpty() && preB.isEmpty()) return 0;
        if (preA.isEmpty()) return 1;  // stable > prerelease
        if (preB.isEmpty()) return -1; // prerelease < stable
        return compareNatural(preA.toLowerCase(Locale.US), preB.toLowerCase(Locale.US));
    }

    private static int[] parseCoreNumbers(String core) {
        String[] parts = core.split("\\.");
        int[] out = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            String digits = parts[i].replaceAll("[^0-9].*$", "");
            try {
                out[i] = digits.isEmpty() ? 0 : Integer.parseInt(digits);
            } catch (NumberFormatException e) {
                out[i] = 0;
            }
        }
        return out;
    }

    private static int compareNatural(String a, String b) {
        List<String> ta = splitAlphaNum(a);
        List<String> tb = splitAlphaNum(b);
        int len = Math.max(ta.size(), tb.size());
        for (int i = 0; i < len; i++) {
            if (i >= ta.size()) return -1;
            if (i >= tb.size()) return 1;
            String sa = ta.get(i);
            String sb = tb.get(i);
            boolean na = Character.isDigit(sa.charAt(0));
            boolean nb = Character.isDigit(sb.charAt(0));
            if (na && nb) {
                int cmp = Integer.compare(Integer.parseInt(sa), Integer.parseInt(sb));
                if (cmp != 0) return cmp;
            } else {
                int cmp = sa.compareTo(sb);
                if (cmp != 0) return cmp;
            }
        }
        return 0;
    }

    private static List<String> splitAlphaNum(String s) {
        List<String> list = new ArrayList<>();
        int i = 0;
        int n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (c == '.' || c == '-' || c == '_') {
                i++;
                continue;
            }
            boolean digit = Character.isDigit(c);
            int j = i + 1;
            while (j < n) {
                char cj = s.charAt(j);
                if (cj == '.' || cj == '-' || cj == '_' || Character.isDigit(cj) != digit) break;
                j++;
            }
            list.add(s.substring(i, j));
            i = j;
        }
        return list;
    }
}
