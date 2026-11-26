"""把 16x16 纹理放大成带棋盘格背景的预览图：python tools/preview_texture.py <纹理名> [输出路径]"""
import struct, sys, zlib

def read_png(path):
    data = open(path, 'rb').read(); i = 8; idat = b''; w = h = 0
    while i < len(data):
        ln = struct.unpack('>I', data[i:i+4])[0]; tag = data[i+4:i+8]; ch = data[i+8:i+8+ln]
        if tag == b'IHDR': w, h = struct.unpack('>II', ch[:8])
        elif tag == b'IDAT': idat += ch
        i += 12 + ln
    raw = zlib.decompress(idat); rows = []; stride = w * 4
    for y in range(h):
        o = y * (stride + 1); line = raw[o+1:o+1+stride]
        rows.append([tuple(line[x*4:x*4+4]) for x in range(w)])
    return rows

def write_png(path, rows):
    h = len(rows); w = len(rows[0])
    raw = b''.join(b'\x00' + bytes([c for px in r for c in px]) for r in rows)
    def ch(t, d): return struct.pack('>I', len(d)) + t + d + struct.pack('>I', zlib.crc32(t+d) & 0xffffffff)
    open(path, 'wb').write(b'\x89PNG\r\n\x1a\n' + ch(b'IHDR', struct.pack('>IIBBBBB', w, h, 8, 6, 0, 0, 0))
                           + ch(b'IDAT', zlib.compress(raw, 9)) + ch(b'IEND', b''))

def preview(names, out, scale=16, pad=14):
    cell = 16 * scale
    W = (cell + pad) * len(names) + pad; H = cell + pad * 2
    sheet = [[(28, 26, 36, 255)] * W for _ in range(H)]
    for idx, name in enumerate(names):
        rows = read_png(f'src/main/resources/assets/mcai/textures/item/{name}.png')
        ox = pad + idx * (cell + pad)
        for y in range(H):
            for x in range(W):
                cx, cy = (x - ox) // scale, (y - pad) // scale
                if 0 <= cx < 16 and 0 <= cy < 16 and (cx + cy) % 2 == 0:
                    sheet[y][x] = (38, 35, 48, 255)
        for y in range(16):
            for x in range(16):
                r, g, b, a = rows[y][x]
                if a == 0: continue
                for dy in range(scale):
                    for dx in range(scale):
                        px, py = ox + x*scale + dx, pad + y*scale + dy
                        br, bg, bb, _ = sheet[py][px]; af = a / 255
                        sheet[py][px] = (int(r*af + br*(1-af)), int(g*af + bg*(1-af)), int(b*af + bb*(1-af)), 255)
    write_png(out, sheet)
    print('preview', out, W, H)

if __name__ == '__main__':
    names = sys.argv[1].split(',')
    out = sys.argv[2] if len(sys.argv) > 2 else '/tmp/texture_preview.png'
    preview(names, out)
