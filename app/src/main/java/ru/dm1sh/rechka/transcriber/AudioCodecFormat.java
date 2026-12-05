package ru.dm1sh.rechka.transcriber;

import android.media.MediaFormat;

import java.util.ArrayList;

/** Prepares extractor metadata for use by an audio decoder. */
final class AudioCodecFormat {
    private AudioCodecFormat() {}

    static void prepare(MediaFormat format) {
        if (!MediaFormat.MIMETYPE_AUDIO_MPEG.equalsIgnoreCase(
                format.getString(MediaFormat.KEY_MIME))) {
            return;
        }

        // MP3 frames contain their own headers and do not require codec-specific
        // data. Some MP4 files incorrectly contain AAC config in their MP3 ESDS;
        // MediaExtractor exposes it as csd-0 and MediaCodec sends it before the
        // first MP3 frame, which can make the Android software decoder fail.
        // Keep all other metadata, including gapless delay/padding, unchanged.
        for (String key : new ArrayList<>(format.getKeys())) {
            if (key.startsWith("csd-")) {
                format.removeKey(key);
            }
        }
    }
}
