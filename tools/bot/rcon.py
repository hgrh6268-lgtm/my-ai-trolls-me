import socket, struct, sys

HOST, PORT, PASSWORD = '127.0.0.1', 25575, 'mcaitest'

def packet(req_id, ptype, body):
    data = struct.pack('<ii', req_id, ptype) + body.encode('utf-8') + b'\x00\x00'
    return struct.pack('<i', len(data)) + data

def read_packet(sock):
    raw = sock.recv(4)
    if len(raw) < 4:
        return None, None, None
    (length,) = struct.unpack('<i', raw)
    data = b''
    while len(data) < length:
        chunk = sock.recv(length - len(data))
        if not chunk:
            break
        data += chunk
    req_id, ptype = struct.unpack('<ii', data[:8])
    return req_id, ptype, data[8:-2].decode('utf-8', 'replace')

def main():
    commands = sys.argv[1:]
    with socket.create_connection((HOST, PORT), timeout=8) as sock:
        sock.sendall(packet(1, 3, PASSWORD))
        read_packet(sock)
        for i, cmd in enumerate(commands, start=2):
            sock.sendall(packet(i, 2, cmd))
            _, _, body = read_packet(sock)
            print(f'>>> {cmd}\n{body}')

if __name__ == '__main__':
    main()
