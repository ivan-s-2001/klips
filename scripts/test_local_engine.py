#!/usr/bin/env python3
"""Use the exact official pinned executable on a one-second synthetic tone/color clip only."""
import hashlib
import http.server
import json
import pathlib
import subprocess
import sys
import tempfile
import threading
import functools
import struct
import shutil

engine = pathlib.Path(sys.argv[1]).resolve()
assert hashlib.sha256(engine.read_bytes()).hexdigest() == "64dc23fcd1838b1c085d20b4e60c63add7d8847f93348f58f28dc91ddf9a07cf"
fixture = pathlib.Path(__file__).resolve().parents[1] / "app/src/androidTest/assets"
with tempfile.TemporaryDirectory() as output:
    handler = functools.partial(http.server.SimpleHTTPRequestHandler, directory=str(fixture))
    server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), handler)
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    try:
        # CLI request matches application settings. The local fixture's URL is never accepted by the production parser.
        url = f"http://127.0.0.1:{server.server_port}/test-tone.mp4"
        out = pathlib.Path(output) / "video.%(ext)s"
        cmd = [sys.executable, str(engine), "--ignore-config", "--no-playlist", "--playlist-end", "1",
               "--match-filters", "!is_live & duration <=? 600", "--no-mtime", "--no-continue", "--no-overwrites",
               "--no-cache-dir", "--socket-timeout", "20", "--retries", "2", "--fragment-retries", "2",
               "--max-filesize", "500M", "--newline", "-f",
               "bv[ext=mp4]+ba[ext=m4a]/b[ext=mp4][acodec!=none]/bv+ba/b[acodec!=none]/best*[ext=mp4]",
               "--merge-output-format", "mp4", "--remux-video", "mp4", "--no-simulate", "--progress",
               "--print-to-file", "after_move:%(title)j", str(pathlib.Path(output) / "title.json"), "-o", str(out), url]
        subprocess.run(cmd, check=True, timeout=60)
        target = pathlib.Path(output) / "video.mp4"
        if shutil.which("ffprobe"):
            info = subprocess.check_output(["ffprobe", "-v", "error", "-show_entries", "stream=codec_type", "-of", "json", str(target)])
            kinds = {s["codec_type"] for s in json.loads(info)["streams"]}
        else:
            # MP4 handler types inside moov/trak/mdia are the actual track declarations,
            # not guessed from filename or yt-dlp's output. No ffprobe dependency on CI.
            def boxes(data):
                offset = 0
                while offset + 8 <= len(data):
                    size, kind = struct.unpack_from(">I4s", data, offset)
                    h = 8
                    if size == 1:
                        size = struct.unpack_from(">Q", data, offset+8)[0]; h = 16
                    elif size == 0: size = len(data)-offset
                    if size < h or offset + size > len(data): break
                    yield kind, data[offset+h:offset+size]
                    offset += size
            kinds = set()
            for typ, moov in boxes(target.read_bytes()):
                if typ != b"moov": continue
                for typ, trak in boxes(moov):
                    if typ != b"trak": continue
                    for typ, mdia in boxes(trak):
                        if typ != b"mdia": continue
                        for kind, hdlr in boxes(mdia):
                            if kind == b"hdlr" and len(hdlr) >= 12:
                                if hdlr[8:12] == b"vide": kinds.add("video")
                                if hdlr[8:12] == b"soun": kinds.add("audio")
        assert kinds == {"audio", "video"}, kinds
        assert isinstance(json.loads((pathlib.Path(output) / "title.json").read_text().splitlines()[0]), str)
        print("Local synthetic MP4 with video and audio passed")
    finally:
        server.shutdown()
