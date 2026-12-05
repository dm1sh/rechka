#!/usr/bin/env python3
"""Regenerate public, synthetic codec fixtures using a local FFmpeg build.

Requires FFmpeg with libx264, libmp3lame, the AAC encoder and lavfi. No user
recordings are used. The committed fixtures were made with FFmpeg 9.0.2.
"""

import argparse
from pathlib import Path
import struct
import subprocess


parser = argparse.ArgumentParser()
parser.add_argument("--ffmpeg", default="ffmpeg")
parser.add_argument("--output", type=Path, default=Path(__file__).parent / "fixtures")
args = parser.parse_args()
args.output.mkdir(parents=True, exist_ok=True)


def encode(name, *options):
    subprocess.run(
        [args.ffmpeg, "-hide_banner", "-loglevel", "error", "-y", *options, str(args.output / name)],
        check=True,
    )


sine = "sine=frequency=997:sample_rate=44100:duration=1.2"
encode(
    "mp3-good.mp4", "-f", "lavfi", "-i", "color=c=black:size=32x32:rate=5:duration=1.2",
    "-f", "lavfi", "-i", sine, "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p",
    "-c:a", "libmp3lame", "-b:a", "128k", "-ac", "2", "-shortest",
)
encode("mp3.mp3", "-f", "lavfi", "-i", sine, "-c:a", "libmp3lame", "-b:a", "128k", "-ac", "2")
encode("aac.m4a", "-f", "lavfi", "-i", sine, "-c:a", "aac", "-b:a", "96k", "-ac", "2")
encode(
    "pcm16.wav", "-f", "lavfi", "-i", "sine=frequency=997:sample_rate=16000:duration=1.2",
    "-c:a", "pcm_s16le", "-ac", "1",
)

# Replace the audio ESDS without changing the box length, mdat offsets, sample
# tables, or compressed packets. Its object type and two-byte decoder-specific
# information reproduce the problematic metadata pattern in a synthetic file.
clean = (args.output / "mp3-good.mp4").read_bytes()
offset = clean.find(b"esds")
if offset < 4 or clean.find(b"esds", offset + 4) != -1:
    raise ValueError("Expected one audio esds box")
box_size = struct.unpack(">I", clean[offset - 4:offset])[0]
start, end = offset + 4, offset - 4 + box_size
old = clean[start:end]
replacement = bytes.fromhex(
    "00000000"        # FullBox version/flags
    "038080801b"      # ES_Descriptor, 27 bytes
    "000200"          # ES id and flags
    "04808011"        # DecoderConfigDescriptor, 17 bytes
    "6915000600"      # MPEG-2 audio object type, stream type, buffer size
    "0001f4000000ac44"  # max bitrate 128000, average 44100
    "05021210"        # two-byte AAC-LC AudioSpecificConfig
    "060102"          # SLConfigDescriptor
)
if len(old) != len(replacement) or b"\x6b\x15" not in old:
    raise ValueError("Unexpected FFmpeg ESDS layout; refusing to alter the MP4")
(args.output / "mp3-aac-csd.mp4").write_bytes(clean[:start] + replacement + clean[end:])
print("Regenerated synthetic Android codec fixtures in", args.output)
