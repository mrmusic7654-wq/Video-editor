#!/usr/bin/env python3
"""Pack a directory into a newc (070701) cpio archive, then gzip it.

Usage: mkcpio.py <rootdir> <out.cpio.gz>
"""
import gzip
import os
import stat
import sys


def field(value):
    return b"%08X" % (value & 0xFFFFFFFF)


def make_entry(name, mode, size, data, nlink=1, rdev=0, ino=0,
               uid=0, gid=0, mtime=0):
    nameb = name.encode("utf-8", "surrogateescape") + b"\0"
    hdr = (b"070701"
           + field(ino) + field(mode) + field(uid) + field(gid)
           + field(nlink) + field(mtime) + field(size)
           + field(0) + field(0) + field(rdev >> 8) + field(rdev & 0xFF)
           + field(len(nameb)) + field(0))
    out = hdr + nameb
    if len(out) % 4:
        out += b"\0" * (4 - len(out) % 4)
    if size:
        out += data
        if len(data) % 4:
            out += b"\0" * (4 - len(data) % 4)
    return out


def pack(root, out):
    buf = bytearray()
    ino = 1

    buf += make_entry(".", stat.S_IFDIR | 0o755, 0, b"", nlink=2, ino=ino)
    ino += 1

    for dirpath, dirnames, filenames in os.walk(root):
        dirnames.sort()
        filenames.sort()
        for d in dirnames:
            full = os.path.join(dirpath, d)
            rel = os.path.relpath(full, root)
            st = os.lstat(full)
            nlink = 2 + sum(1 for x in os.listdir(full)
                            if os.path.isdir(os.path.join(full, x)))
            buf += make_entry(rel, st.st_mode, 0, b"", nlink=nlink, ino=ino)
            ino += 1
        for f in filenames:
            full = os.path.join(dirpath, f)
            rel = os.path.relpath(full, root)
            st = os.lstat(full)
            if stat.S_ISLNK(st.st_mode):
                target = os.readlink(full).encode()
                buf += make_entry(rel, st.st_mode, len(target), target, ino=ino)
            elif stat.S_ISDIR(st.st_mode):
                continue
            elif stat.S_ISCHR(st.st_mode) or stat.S_ISBLK(st.st_mode):
                buf += make_entry(rel, st.st_mode, 0, b"", nlink=1,
                                  rdev=os.major(st.st_rdev) << 8 | os.minor(st.st_rdev),
                                  ino=ino)
            else:
                with open(full, "rb") as fh:
                    data = fh.read()
                buf += make_entry(rel, st.st_mode, len(data), data, ino=ino)
            ino += 1

    buf += make_entry("TRAILER!!!", 0, 0, b"", nlink=1, ino=ino)
    while len(buf) % 512:
        buf += b"\0"

    with open(out, "wb") as raw:
        with gzip.GzipFile(filename="", mode="wb", fileobj=raw,
                           compresslevel=9, mtime=0) as gz:
            gz.write(bytes(buf))
    print("wrote %s (%d bytes raw, %d bytes gzip)"
          % (out, len(buf), os.path.getsize(out)))


if __name__ == "__main__":
    pack(sys.argv[1], sys.argv[2])
