"""Remove MethodParameters attributes from class files (build-tools 30 d8 cannot read the JDK 21 format)."""
import struct, sys
def strip(path):
    d = open(path,'rb').read(); p = 10
    cnt = struct.unpack('>H', d[8:10])[0]; names = {}; i = 1
    while i < cnt:
        t = d[p]
        if t == 1:
            l = struct.unpack('>H', d[p+1:p+3])[0]; names[i] = d[p+3:p+3+l]; p += 3+l
        elif t in (3,4,9,10,11,12,17,18): p += 5
        elif t in (5,6): p += 9; i += 1
        elif t in (7,8,16,19,20): p += 3
        elif t == 15: p += 4
        else: raise Exception('tag %d' % t)
        i += 1
    out = bytearray(d[:p]); p0 = p
    p += 6; ic = struct.unpack('>H', d[p:p+2])[0]; p += 2 + 2*ic
    out += d[p0:p]
    def members(p, out, strip_mp):
        n = struct.unpack('>H', d[p:p+2])[0]; out += d[p:p+2]; p += 2
        for _ in range(n):
            out += d[p:p+6]; p += 6
            ac = struct.unpack('>H', d[p:p+2])[0]; p += 2
            attrs = []
            for _ in range(ac):
                ni, ln = struct.unpack('>HI', d[p:p+6]); a = d[p:p+6+ln]; p += 6+ln
                if strip_mp and names.get(ni) == b'MethodParameters': continue
                attrs.append(a)
            out += struct.pack('>H', len(attrs)) + b''.join(attrs)
        return p
    p = members(p, out, False)
    p = members(p, out, True)
    out += d[p:]
    open(path,'wb').write(out)
for f in sys.argv[1:]: strip(f)
