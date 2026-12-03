# Makes Toolkit Symbols: the signs the interface writes that its letters' font lacks (arrows, a key's signs, a
# pointer, minus), cut from DejaVu Sans (Bitstream Vera licence, its changes public domain) and renamed, as the licence
# asks of a modified version.
#
#   python3 symbol-font.py DejaVuSans.ttf toolkit-symbols.ttf
import struct, sys

SIGNS = "←↑→↓↵⇥⇧⇪⌘⌥⌃⌫⌦⏎−▸▾▴◂▲▼◀▶●○✓✕"
src, dst = sys.argv[1:3]
b = open(src, 'rb').read()
n = struct.unpack('>H', b[4:6])[0]
tables = {}
for i in range(n):
    tag, _, off, ln = struct.unpack('>4sIII', b[12 + 16 * i:28 + 16 * i])
    tables[tag] = b[off:off + ln]
head = bytearray(tables[b'head']); hhea = bytearray(tables[b'hhea']); maxp = bytearray(tables[b'maxp'])
glyphs = struct.unpack('>H', maxp[4:6])[0]
long_loca = struct.unpack('>h', head[50:52])[0] == 1
loca_raw = tables[b'loca']
loca = struct.unpack('>%dI' % (glyphs + 1), loca_raw) if long_loca else [x * 2 for x in struct.unpack('>%dH' % (glyphs + 1), loca_raw)]
glyf = tables[b'glyf']
metrics_count = struct.unpack('>H', hhea[34:36])[0]
hmtx = tables[b'hmtx']
def metric(g):
    if g < metrics_count: return struct.unpack('>Hh', hmtx[4 * g:4 * g + 4])
    return struct.unpack('>H', hmtx[4 * (metrics_count - 1):4 * metrics_count - 2])[0], struct.unpack('>h', hmtx[4 * metrics_count + 2 * (g - metrics_count):4 * metrics_count + 2 * (g - metrics_count) + 2])[0]
# cmap: the format 4 subtable for Unicode BMP
cmap = tables[b'cmap']; ct = struct.unpack('>H', cmap[2:4])[0]; lookup = {}
for i in range(ct):
    pid, eid, off = struct.unpack('>HHI', cmap[4 + 8 * i:12 + 8 * i])
    if struct.unpack('>H', cmap[off:off + 2])[0] != 4: continue
    segx2 = struct.unpack('>H', cmap[off + 6:off + 8])[0]; seg = segx2 // 2
    ends = struct.unpack('>%dH' % seg, cmap[off + 14:off + 14 + segx2])
    starts = struct.unpack('>%dH' % seg, cmap[off + 16 + segx2:off + 16 + 2 * segx2])
    deltas = struct.unpack('>%dh' % seg, cmap[off + 16 + 2 * segx2:off + 16 + 3 * segx2])
    ro_at = off + 16 + 3 * segx2
    ranges = struct.unpack('>%dH' % seg, cmap[ro_at:ro_at + segx2])
    for k in range(seg):
        for cp in range(starts[k], ends[k] + 1):
            if cp == 0xFFFF: continue
            if ranges[k] == 0: g = (cp + deltas[k]) & 0xFFFF
            else:
                a = ro_at + 2 * k + ranges[k] + 2 * (cp - starts[k]); g = struct.unpack('>H', cmap[a:a + 2])[0]
                if g: g = (g + deltas[k]) & 0xFFFF
            lookup[cp] = g
    break
wanted = [ord(c) for c in SIGNS]
missing = [chr(c) for c in wanted if not lookup.get(c)]
if missing: sys.exit('the source font lacks: ' + ''.join(missing))
# glyphs kept: .notdef, each sign's, and the parts composite glyphs are made of
keep = [0]; order = {}
def add(g):
    if g in order: return
    order[g] = len(keep) if g else 0
    if g: keep.append(g)
    data = glyf[loca[g]:loca[g + 1]]
    if len(data) >= 10 and struct.unpack('>h', data[:2])[0] < 0:
        p = 10
        while True:
            flags, comp = struct.unpack('>HH', data[p:p + 4]); add(comp)
            p += 4 + (4 if flags & 1 else 2)
            p += 8 if flags & 0x80 else 4 if flags & 0x40 else 2 if flags & 8 else 0
            if not flags & 0x20: break
order[0] = 0
for cp in wanted: add(lookup[cp])
new_glyf = b''; new_loca = []
for g in keep:
    data = bytearray(glyf[loca[g]:loca[g + 1]])
    if len(data) >= 10 and struct.unpack('>h', data[:2])[0] < 0:
        p = 10
        while True:
            flags, comp = struct.unpack('>HH', data[p:p + 4]); data[p + 2:p + 4] = struct.pack('>H', order[comp])
            p += 4 + (4 if flags & 1 else 2)
            p += 8 if flags & 0x80 else 4 if flags & 0x40 else 2 if flags & 8 else 0
            if not flags & 0x20: break
    data += b'\0' * (-len(data) % 4)
    new_loca.append(len(new_glyf)); new_glyf += bytes(data)
new_loca.append(len(new_glyf))
head[50:52] = struct.pack('>h', 1); head[8:12] = b'\0\0\0\0'
new_hmtx = b''.join(struct.pack('>Hh', *metric(g)) for g in keep)
hhea[34:36] = struct.pack('>H', len(keep))
maxp[4:6] = struct.pack('>H', len(keep))
# cmap format 4: one segment per sign, sorted, then the closing segment
pairs = sorted((cp, order[lookup[cp]]) for cp in wanted)
segs = [(cp, cp, (g - cp) & 0xFFFF) for cp, g in pairs] + [(0xFFFF, 0xFFFF, 1)]
sc = len(segs); es = max(k for k in range(16) if 2 ** k <= sc); sr = 2 * 2 ** es
sub = struct.pack('>HHHHHHH', 4, 0, 0, 2 * sc, sr, es, 2 * sc - sr)
sub += b''.join(struct.pack('>H', e) for _, e, _ in segs) + b'\0\0'
sub += b''.join(struct.pack('>H', s) for s, _, _ in segs)
sub += b''.join(struct.pack('>H', d) for _, _, d in segs)
sub += b'\0\0' * sc
sub = sub[:2] + struct.pack('>H', len(sub)) + sub[4:]
new_cmap = struct.pack('>HH', 0, 2) + struct.pack('>HHI', 0, 3, 20) + struct.pack('>HHI', 3, 1, 20) + sub
family, style = 'Toolkit Symbols', 'Regular'
names = {0: 'Copyright (c) 2003 by Bitstream, Inc. All Rights Reserved. DejaVu changes are in public domain. Cut and renamed for the toolkit.',
         1: family, 2: style, 3: 'ToolkitSymbols-Regular', 4: family, 5: 'Version 1.0', 6: 'ToolkitSymbols-Regular',
         13: 'Bitstream Vera Fonts licence (see Toolkit-Symbols-LICENSE.txt); DejaVu changes in the public domain.'}
recs = []; storage = b''
for pid, eid, lid, enc in ((1, 0, 0, 'mac_roman'), (3, 1, 0x409, 'utf-16-be')):
    for nid in sorted(names):
        raw = names[nid].encode(enc, 'replace'); recs.append(struct.pack('>6H', pid, eid, lid, nid, len(raw), len(storage))); storage += raw
new_name = struct.pack('>HHH', 0, len(recs), 6 + 12 * len(recs)) + b''.join(recs) + storage
post = bytearray(tables[b'post'][:32]); post[0:4] = struct.pack('>I', 0x00030000)
out_tables = {b'head': bytes(head), b'hhea': bytes(hhea), b'maxp': bytes(maxp), b'OS/2': tables[b'OS/2'], b'hmtx': new_hmtx,
              b'cmap': new_cmap, b'loca': struct.pack('>%dI' % len(new_loca), *new_loca), b'glyf': new_glyf, b'name': new_name, b'post': bytes(post)}
def checksum(d):
    d = bytes(d) + b'\0' * (-len(d) % 4)
    return sum(struct.unpack('>%dI' % (len(d) // 4), d)) & 0xffffffff
tags = sorted(out_tables); num = len(tags); es = max(k for k in range(16) if 2 ** k <= num)
out = bytearray(struct.pack('>IHHHH', 0x00010000, num, 16 * 2 ** es, es, num * 16 - 16 * 2 ** es)); off = 12 + 16 * num; body = b''
for t in tags:
    d = out_tables[t]; out += struct.pack('>4sIII', t, checksum(d), off + len(body), len(d)); body += d + b'\0' * (-len(d) % 4)
out += body
ho = struct.unpack('>I', out[12 + 16 * tags.index(b'head') + 8:12 + 16 * tags.index(b'head') + 12])[0]
out[ho + 8:ho + 12] = struct.pack('>I', (0xB1B0AFBA - checksum(out)) & 0xffffffff)
open(dst, 'wb').write(out)
print(len(keep), 'glyphs,', len(out), 'bytes')
