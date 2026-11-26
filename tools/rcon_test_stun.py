"""开发服冒烟测试：通过 RCON 验证遗忘之刃的失神效果。用法：python tools/rcon_test_stun.py"""
import re, socket, struct, time

PW = re.search(r'rcon\.password=(.*)', open('run/server.properties', encoding='utf-8').read()).group(1).strip()

def connect(timeout=90):
    end = time.time() + timeout
    while time.time() < end:
        try:
            return socket.create_connection(('127.0.0.1', 25575), 3)
        except OSError:
            time.sleep(2)
    raise SystemExit('RCON 连接超时')

def run(sock, cmds):
    def send(rid, typ, body):
        p = struct.pack('<ii', rid, typ) + body.encode() + b'\x00\x00'
        sock.sendall(struct.pack('<i', len(p)) + p)
    def recv():
        n = struct.unpack('<i', sock.recv(4))[0]; d = b''
        while len(d) < n: d += sock.recv(n - len(d))
        return d[8:-2].decode('utf-8', 'ignore')
    send(1, 3, PW); recv()
    out = []
    for i, c in enumerate(cmds):
        send(100 + i, 2, c); out.append((c, recv()))
    return out

s = connect()
SEL = '@e[type=minecraft:cow,limit=1]'
run(s, ['kill @e[type=minecraft:cow]', 'summon minecraft:cow ~ ~ ~'])
time.sleep(1)
print('--- 施加前 ---')
for c, r in run(s, [f'data get entity {SEL} Rotation', f'data get entity {SEL} NoAI']):
    print(f'{c}\n  -> {r.strip()}')
print('--- 施加 ---')
for c, r in run(s, ['mcai stun mob cow']):
    print(f'{c}\n  -> {r.strip()}')
for delay in (1.0, 1.0):
    time.sleep(delay)
    for c, r in run(s, [f'data get entity {SEL} Rotation', f'data get entity {SEL} NoAI']):
        print(f'  [{delay}s 后] {r.strip()}')
time.sleep(2.5)
print('--- 到期后（应恢复 NoAI=0b、俯仰=0）---')
for c, r in run(s, [f'data get entity {SEL} Rotation', f'data get entity {SEL} NoAI']):
    print(f'  {r.strip()}')
run(s, ['kill @e[type=minecraft:cow]'])
s.close()
