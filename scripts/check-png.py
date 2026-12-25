#!/usr/bin/env python3
"""Reject shell error text, invalid, duplicate, or tiny PNG screenshots from CI."""
import hashlib
import pathlib
import struct
import sys
import zlib

def verify(path):
    data = path.read_bytes()
    if len(data) < 2048 or data[:8] != b"\x89PNG\r\n\x1a\n":
        raise ValueError(f"{path.name}: not a real PNG")
    offset = 8
    kinds = []
    size = None
    while offset + 12 <= len(data):
        n = struct.unpack_from(">I", data, offset)[0]
        if n > len(data)-offset-12:
            raise ValueError(f"{path.name}: truncated PNG")
        kind = data[offset+4:offset+8]
        payload = data[offset+8:offset+8+n]
        stored = struct.unpack_from(">I", data, offset+8+n)[0]
        if zlib.crc32(kind + payload) != stored:
            raise ValueError(f"{path.name}: corrupt PNG CRC")
        kinds.append(kind)
        if kind == b"IHDR":
            size = struct.unpack_from(">II", payload)
        offset += n+12
        if kind == b"IEND":
            break
    if not size or min(size) < 320 or max(size) < 640 or b"IDAT" not in kinds or kinds[-1] != b"IEND" or offset != len(data):
        raise ValueError(f"{path.name}: invalid screenshot dimensions or incomplete data")
    return size, hashlib.sha256(data).hexdigest()

seen = set()
for arg in sys.argv[1:]:
    path = pathlib.Path(arg)
    size, digest = verify(path)
    if digest in seen:
        raise ValueError(f"{path.name}: duplicate screenshot")
    seen.add(digest)
    print(f"PNG OK {path.name} {size[0]}x{size[1]} {path.stat().st_size} bytes SHA256 {digest}")
