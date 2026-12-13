package com.wygtv.tv;

import java.net.URI;

final class StreamFormat {
    private StreamFormat() {}

    // Plex live channels at this endpoint return HLS without a .m3u8 suffix.
    static boolean isPlexLiveHls(String url) {
        if (url == null) return false;
        try {
            URI uri = URI.create(url);
            String path = uri.getPath();
            return "https".equalsIgnoreCase(uri.getScheme())
                    && "epg.provider.plex.tv".equalsIgnoreCase(uri.getHost())
                    && path != null && path.startsWith("/library/parts/")
                    && !path.substring("/library/parts/".length()).replace("/", "").isEmpty();
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
