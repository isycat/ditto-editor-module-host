# Makes a copy of a Selawik weight with Segoe UI's line metrics (hhea 2210/-514/0, which Selawik already carries as its
# Windows metrics) under another family name, as the OFL asks of a modified version (Selawik is a Reserved Font Name).
import struct, sys
src, dst, family, style = sys.argv[1:5]
b = open(src, 'rb').read()
n = struct.unpack('>H', b[4:6])[0]
tables = {}
for i in range(n):
    tag, _, off, ln = struct.unpack('>4sIII', b[12 + 16 * i:28 + 16 * i])
    tables[tag] = bytearray(b[off:off + ln])
tables.pop(b'DSIG', None)
h = tables[b'hhea']; h[4:10] = struct.pack('>hhh', 2210, -514, 0)
# name table: rewrite the family-facing names, keep copyright, trademark, licence
nm = bytes(tables[b'name']); fmt, count, so = struct.unpack('>HHH', nm[:6])
ps = (family.replace(' ', '') + '-' + style.replace(' ', ''))
new = {1: family, 2: style, 3: ps, 4: f'{family} {style}', 6: ps, 16: family, 17: style}
recs = []
for i in range(count):
    pid, eid, lid, nid, ln, off = struct.unpack('>HHHHHH', nm[6 + 12 * i:18 + 12 * i])
    raw = nm[so + off:so + off + ln]
    if nid in new:
        raw = new[nid].encode('utf-16-be' if pid in (0, 3) else 'mac_roman')
    elif nid not in (0, 5, 7, 8, 9, 11, 12, 13, 14):
        continue  # other names that would carry the reserved name: dropped
    recs.append((pid, eid, lid, nid, raw))
for nid in (16, 17):  # make sure typographic names exist for Windows
    if not any(r[3] == nid for r in recs):
        recs.append((3, 1, 0x409, nid, new[nid].encode('utf-16-be')))
recs.sort(key=lambda r: r[:4])
storage = b''; head = b''
for pid, eid, lid, nid, raw in recs:
    head += struct.pack('>HHHHHH', pid, eid, lid, nid, len(raw), len(storage)); storage += raw
tables[b'name'] = bytearray(struct.pack('>HHH', 0, len(recs), 6 + 12 * len(recs)) + head + storage)
for raw in recs:
    assert b'Selawik' not in raw[4] or raw[3] in (0, 7, 13, 14), raw
tables[b'head'][8:12] = b'\0\0\0\0'
def checksum(d):
    d = bytes(d) + b'\0' * (-len(d) % 4)
    return sum(struct.unpack('>%dI' % (len(d) // 4), d)) & 0xffffffff
tags = sorted(tables)
num = len(tags); es = max(k for k in range(16) if 2 ** k <= num)
out = bytearray(struct.pack('>IHHHH', 0x00010000, num, 16 * 2 ** es, es, num * 16 - 16 * 2 ** es))
off = 12 + 16 * num; body = b''
for t in tags:
    d = bytes(tables[t]); out += struct.pack('>4sIII', t, checksum(d), off + len(body), len(d))
    body += d + b'\0' * (-len(d) % 4)
out += body
adj = (0xB1B0AFBA - checksum(out)) & 0xffffffff
ho = struct.unpack('>I', out[12 + 16 * tags.index(b'head') + 8:12 + 16 * tags.index(b'head') + 12])[0]
out[ho + 8:ho + 12] = struct.pack('>I', adj)
open(dst, 'wb').write(out)
