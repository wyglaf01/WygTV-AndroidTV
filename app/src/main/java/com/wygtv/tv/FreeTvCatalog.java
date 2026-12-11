package com.wygtv.tv;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The country and language playlists listed in iptv-org's published catalog. */
final class FreeTvCatalog {
    static final String INDEX = "https://raw.githubusercontent.com/iptv-org/iptv/master/PLAYLISTS.md";
    private static final String URL_BASE = "https://iptv-org.github.io/iptv/";
    private static final String COUNTRY_PATH = "countries/[a-z]{2}\\.m3u";
    private static final String LANGUAGE_PATH = "languages/[a-z]{3}\\.m3u";
    private static final String DOMAIN_PATH = "iptv-org\\.github\\.io/iptv/";
    private static final Pattern COUNTRY = Pattern.compile("^- (?:[\\x{1F1E6}-\\x{1F1FF}]{2} )?(.+?) <code>"
            + Pattern.quote(URL_BASE) + "(" + COUNTRY_PATH + ")</code>\\s*$");
    private static final Pattern LANGUAGE = Pattern.compile("<tr><td align=\"left\">([^<]+)</td>"
            + "<td align=\"right\">[^<]+</td><td[^>]*><code>" + Pattern.quote(URL_BASE)
            + "(" + LANGUAGE_PATH + ")</code></td></tr>");
    private static final Pattern PLAYLIST_URL = Pattern.compile("https?://" + DOMAIN_PATH + "("
            + COUNTRY_PATH + "|" + LANGUAGE_PATH + ")");

    private FreeTvCatalog() { }

    static final class Source {
        final String name;
        final String path;

        Source(String name, String path) {
            this.name = name;
            this.path = path;
        }

        String url() { return URL_BASE + path; }

        String title() {
            return "Free TV • " + name + (path.startsWith("languages/") ? " (language)" : "");
        }
    }

    static List<Source> parse(String markdown) {
        LinkedHashMap<String, Source> entries = new LinkedHashMap<>();
        for (String line : markdown.split("\\r?\\n")) {
            Matcher entry = COUNTRY.matcher(line);
            if (!entry.matches()) {
                entry = LANGUAGE.matcher(line);
                if (!entry.find()) continue;
            }
            String path = entry.group(2);
            entries.put(path, new Source(entry.group(1), path));
        }
        List<Source> sorted = new ArrayList<>(entries.values());
        Collections.sort(sorted, (left, right) -> String.CASE_INSENSITIVE_ORDER.compare(left.name, right.name));
        return sorted;
    }

    static String pathOf(String url) {
        Matcher match = PLAYLIST_URL.matcher(url.trim());
        return match.matches() ? match.group(1) : "";
    }
}
