package com.wygtv.tv;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;

final class PlaybackMedia {
    private PlaybackMedia() {}

    static MediaItem fromUri(String url) {
        if (!StreamFormat.isPlexLiveHls(url)) return MediaItem.fromUri(url);
        return new MediaItem.Builder().setUri(url)
                .setMimeType(MimeTypes.APPLICATION_M3U8).build();
    }
}
