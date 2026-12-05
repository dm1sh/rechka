# Android audio codec regression probe

The existing debug workflow runs `run-on-emulator.sh` on an API 35 x86_64
emulator. It compiles the actual production `AudioCodecFormat.java` together
with a small `app_process` test program. The probe uses Android's real
`MediaExtractor` and `MediaCodec`; it does **not** install or test the full
arm64-only APK, the native resampler, or speech recognition.

All fixtures are synthetic: a 997 Hz sine wave, plus a solid black video frame
where applicable. No user media is included.

- `mp3-good.mp4`: H.264 video with stereo 44.1 kHz MP3 audio.
- `mp3-aac-csd.mp4`: the same MP4 samples, with only its audio `esds` replaced.
  Its MPEG-audio descriptor includes `12 10`, an AAC AudioSpecificConfig.
- `mp3.mp3`, `aac.m4a`, `pcm16.wav`: ordinary MP3, AAC and 16 kHz mono WAV.

The probe reports whether Android exposes the two AAC bytes as MP3 `csd-0`
and whether `c2.android.mp3.decoder` fails without preparation. It requires the
fixed and normal MP4s to decode to identical PCM, and also checks ordinary MP3,
AAC and WAV decoding and that AAC/Opus metadata is left intact. If Android
itself changes to discard or accept the bad metadata, that improvement does
not fail the negative-control check.

To regenerate the fixtures (FFmpeg with lavfi, libx264, libmp3lame and AAC):

```sh
python3 tests/android-codec/generate-fixtures.py --ffmpeg /path/to/ffmpeg
```
