package ru.dm1sh.rechka.transcriber;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;

import java.io.File;
import java.io.FileInputStream;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.util.Arrays;

/** Runs against the Android framework and real software codecs on an emulator. */
public final class AudioCodecRegression {
    private static final long DECODE_TIMEOUT_NS = 20_000_000_000L;
    private static final String MP3_CODEC = "c2.android.mp3.decoder";

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static byte[] bytes(ByteBuffer buffer) {
        if (buffer == null) return null;
        ByteBuffer copy = buffer.duplicate();
        byte[] result = new byte[copy.remaining()];
        copy.get(result);
        return result;
    }

    private static MediaExtractor openExtractor(File file) throws Exception {
        MediaExtractor extractor = new MediaExtractor();
        try (FileInputStream input = new FileInputStream(file)) {
            // Match the app's file-descriptor based data source.
            extractor.setDataSource(input.getFD());
            return extractor;
        } catch (Throwable e) {
            extractor.release();
            throw e;
        }
    }

    private static int audioTrack(MediaExtractor extractor) {
        for (int i = 0; i < extractor.getTrackCount(); ++i) {
            String mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith("audio/")) return i;
        }
        throw new AssertionError("No audio track");
    }

    private static void testFormatPreparation() {
        MediaFormat mp3 = MediaFormat.createAudioFormat("AUDIO/MPEG", 44100, 2);
        mp3.setByteBuffer("csd-0", ByteBuffer.wrap(new byte[] {0x12, 0x10}));
        mp3.setByteBuffer("csd-1", ByteBuffer.wrap(new byte[] {7}));
        mp3.setByteBuffer("csd-2", ByteBuffer.wrap(new byte[] {8}));
        mp3.setInteger(MediaFormat.KEY_ENCODER_DELAY, 529);
        mp3.setInteger(MediaFormat.KEY_ENCODER_PADDING, 500);
        mp3.setInteger(MediaFormat.KEY_BIT_RATE, 44100);
        AudioCodecFormat.prepare(mp3);
        require(!mp3.containsKey("csd-0") && !mp3.containsKey("csd-1")
                && !mp3.containsKey("csd-2"), "MP3 CSD was not removed");
        require(mp3.getInteger(MediaFormat.KEY_ENCODER_DELAY) == 529, "MP3 delay changed");
        require(mp3.getInteger(MediaFormat.KEY_ENCODER_PADDING) == 500, "MP3 padding changed");
        require(mp3.getInteger(MediaFormat.KEY_BIT_RATE) == 44100, "MP3 bitrate changed");
        require(mp3.getInteger(MediaFormat.KEY_SAMPLE_RATE) == 44100, "MP3 sample rate changed");
        require(mp3.getInteger(MediaFormat.KEY_CHANNEL_COUNT) == 2, "MP3 channel count changed");

        for (String mime : new String[] {"audio/mp4a-latm", "audio/opus", "audio/mpeg-L2"}) {
            MediaFormat other = MediaFormat.createAudioFormat(mime, 44100, 2);
            byte[] csd = {0x12, 0x10};
            other.setByteBuffer("csd-0", ByteBuffer.wrap(csd));
            other.setByteBuffer("csd-1", ByteBuffer.wrap(new byte[] {42}));
            AudioCodecFormat.prepare(other);
            require(Arrays.equals(csd, bytes(other.getByteBuffer("csd-0"))),
                    mime + " CSD was changed");
            require(Arrays.equals(new byte[] {42}, bytes(other.getByteBuffer("csd-1"))),
                    mime + " secondary CSD was changed");
        }
        System.out.println("PASS: only MP3 codec-specific data is removed");
    }

    private static boolean inspectFixture(File file, boolean expectBadMp3Csd) throws Exception {
        MediaExtractor extractor = openExtractor(file);
        try {
            MediaFormat format = extractor.getTrackFormat(audioTrack(extractor));
            if (expectBadMp3Csd) {
                require("audio/mpeg".equals(format.getString(MediaFormat.KEY_MIME)),
                        "Synthetic MP4 was not identified as MP3: " + format);
                byte[] csd = bytes(format.getByteBuffer("csd-0"));
                // A future Android extractor may stop forwarding invalid MP3 CSD.
                require(csd == null || csd.length == 0 || Arrays.equals(new byte[] {0x12, 0x10}, csd),
                        "Unexpected MP3 codec-specific data: " + Arrays.toString(csd));
                return csd != null && csd.length > 0;
            }
            require("audio/mp4a-latm".equals(format.getString(MediaFormat.KEY_MIME)),
                    "Synthetic AAC file has the wrong MIME: " + format);
            byte[] before = bytes(format.getByteBuffer("csd-0"));
            require(before != null && before.length > 0, "AAC fixture has no CSD");
            AudioCodecFormat.prepare(format);
            require(Arrays.equals(before, bytes(format.getByteBuffer("csd-0"))),
                    "Real AAC extractor CSD was removed");
            return true;
        } finally {
            extractor.release();
        }
    }

    private static final class Decoded {
        final long byteCount;
        final boolean nonzero;
        final byte[] digest;
        final int sampleRate;
        final int channels;

        Decoded(long byteCount, boolean nonzero, byte[] digest, int sampleRate, int channels) {
            this.byteCount = byteCount;
            this.nonzero = nonzero;
            this.digest = digest;
            this.sampleRate = sampleRate;
            this.channels = channels;
        }
    }

    private static Decoded decode(File file, boolean prepare) throws Exception {
        MediaExtractor extractor = openExtractor(file);
        MediaCodec codec = null;
        boolean started = false;
        try {
            int track = audioTrack(extractor);
            MediaFormat format = extractor.getTrackFormat(track);
            String mime = format.getString(MediaFormat.KEY_MIME);
            extractor.selectTrack(track);
            if (prepare) AudioCodecFormat.prepare(format);
            // Use the same software MP3 component as the reported failure.
            codec = "audio/mpeg".equals(mime)
                    ? MediaCodec.createByCodecName(MP3_CODEC)
                    : MediaCodec.createDecoderByType(mime);
            codec.configure(format, null, null, 0);
            codec.start();
            started = true;

            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            boolean inputDone = false;
            boolean outputDone = false;
            boolean nonzero = false;
            long byteCount = 0;
            int rate = 0;
            int channels = 0;
            long deadline = System.nanoTime() + DECODE_TIMEOUT_NS;
            while (!outputDone) {
                require(System.nanoTime() < deadline, "Timed out decoding " + file.getName());
                if (!inputDone) {
                    int index = codec.dequeueInputBuffer(10_000);
                    if (index >= 0) {
                        ByteBuffer input = codec.getInputBuffer(index);
                        require(input != null, "Null codec input");
                        input.clear();
                        int size = extractor.readSampleData(input, 0);
                        if (size < 0) {
                            codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            codec.queueInputBuffer(index, 0, size, extractor.getSampleTime(), 0);
                            extractor.advance();
                        }
                    }
                }
                int outputIndex = codec.dequeueOutputBuffer(info, 10_000);
                if (outputIndex >= 0) {
                    try {
                        if (info.size > 0) {
                            MediaFormat decodedFormat = codec.getOutputFormat(outputIndex);
                            rate = decodedFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                            channels = decodedFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                            ByteBuffer output = codec.getOutputBuffer(outputIndex);
                            require(output != null, "Null codec output");
                            output.position(info.offset);
                            output.limit(info.offset + info.size);
                            ByteBuffer samples = output.slice();
                            for (int i = 0; i < samples.limit() && !nonzero; ++i) {
                                nonzero = samples.get(i) != 0;
                            }
                            byteCount += samples.remaining();
                            digest.update(samples);
                        }
                        outputDone = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    } finally {
                        codec.releaseOutputBuffer(outputIndex, false);
                    }
                }
            }
            return new Decoded(byteCount, nonzero, digest.digest(), rate, channels);
        } finally {
            if (codec != null) {
                if (started) {
                    try { codec.stop(); } catch (IllegalStateException ignored) { }
                }
                codec.release();
            }
            extractor.release();
        }
    }

    private static void checkAudio(Decoded decoded, String label, int rate, int channels, long minBytes) {
        require(decoded.byteCount >= minBytes, label + " produced too little PCM: " + decoded.byteCount);
        require(decoded.nonzero, label + " produced only silence");
        require(decoded.sampleRate == rate, label + " sample rate: " + decoded.sampleRate);
        require(decoded.channels == channels, label + " channels: " + decoded.channels);
        System.out.println("PASS: " + label + " decoded " + decoded.byteCount + " bytes of PCM");
    }

    public static void main(String[] args) throws Exception {
        require(args.length == 1, "Expected fixture directory");
        File directory = new File(args[0]);
        File bad = new File(directory, "mp3-aac-csd.mp4");
        File good = new File(directory, "mp3-good.mp4");
        File mp3 = new File(directory, "mp3.mp3");
        File aac = new File(directory, "aac.m4a");
        File wav = new File(directory, "pcm16.wav");

        testFormatPreparation();
        boolean extractorExposesCsd = inspectFixture(bad, true);
        inspectFixture(aac, false);
        System.out.println(extractorExposesCsd
                ? "OBSERVED: MP4 extractor exposes AAC bytes as MP3 csd-0"
                : "OBSERVED: MP4 extractor no longer exposes MP3 csd-0");

        Decoded withoutFix = null;
        try {
            withoutFix = decode(bad, false);
            System.out.println("OBSERVED: platform decoded the MP4 without the workaround");
        } catch (IllegalStateException expected) {
            require(extractorExposesCsd, "Decoder failed but extractor exposed no MP3 CSD");
            System.out.println("OBSERVED: MP3 decoder fails without the workaround: "
                    + expected.getClass().getSimpleName());
        }

        Decoded expected = decode(good, false);
        Decoded actual = decode(bad, true);
        checkAudio(expected, "normal MP3 in MP4", 44100, 2, 100_000);
        checkAudio(actual, "MP3 in MP4 with AAC CSD removed", 44100, 2, 100_000);
        require(actual.byteCount == expected.byteCount && Arrays.equals(actual.digest, expected.digest),
                "Fixed MP4 PCM differs from the same audio with normal metadata");
        if (withoutFix != null) {
            require(withoutFix.byteCount == expected.byteCount
                    && Arrays.equals(withoutFix.digest, expected.digest),
                    "Unprepared MP4 decoded differently from the clean reference");
        }
        System.out.println("PASS: fixed and clean MP4 decode to identical PCM");

        checkAudio(decode(mp3, true), "standalone MP3", 44100, 2, 100_000);
        checkAudio(decode(aac, true), "AAC in MP4", 44100, 2, 100_000);
        checkAudio(decode(wav, true), "16 kHz mono PCM WAV", 16000, 1, 30_000);
        System.out.println("All Android codec regression checks passed.");
    }
}
