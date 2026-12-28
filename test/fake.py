import socket,struct,threading,base64,subprocess,http.server
from cryptography.hazmat.primitives.asymmetric import rsa,padding,utils
from cryptography.hazmat.primitives import hashes
keys=[]
def rd(c,n):
    b=b''
    while len(b)<n:
        x=c.recv(n-len(b)); 
        if not x: raise EOFError
        b+=x
    return b
def srv(c):
    def send(m,a,b,d=b''): 
        v=struct.unpack('<I',m)[0]; c.sendall(struct.pack('<6I',v,a,b,len(d),sum(d)&0xffffffff,v^0xffffffff)+d)
    def get():
        m,a,b,l,s,g=struct.unpack('<6I',rd(c,24)); d=rd(c,l); assert s==sum(d)&0xffffffff and g==m^0xffffffff; return struct.pack('<I',m),a,b,d
    try:
        assert get()[0]==b'CNXN'; tok=b'T'*20; send(b'AUTH',1,0,tok)
        while 1:
            m,a,b,d=get()
            if a==2:
                ok=False
                for k in keys:
                    try:k.verify(d,tok,padding.PKCS1v15(),utils.Prehashed(hashes.SHA1()));ok=True
                    except Exception:pass
                if ok:break
                send(b'AUTH',1,0,tok)
            elif a==3:
                r=base64.b64decode(d.split(b' ')[0]); assert len(r)==524
                n0=struct.unpack('<I',r[4:8])[0]; n=int.from_bytes(r[8:264],'little'); rr=int.from_bytes(r[264:520],'little'); e=struct.unpack('<I',r[520:])[0]
                assert (n*n0+1)%2**32==0 and rr==2**4096%n and e==65537
                keys.append(rsa.RSAPublicNumbers(e,n).public_key());break
        send(b'CNXN',0x01000000,4096,b'device::ro.product.name=fake;\0')
        while 1:
            m,a,b,d=get()
            if m!=b'OPEN':continue
            cmd=d[6:-1].decode()
            if d[:5]==b'sync:':
                send(b'OKAY',7,a); buf=b''; fh=None
                while 1:
                    m,_,_,d=get(); assert m==b'WRTE' and len(d)<=4096; buf+=d; send(b'OKAY',7,a); fin=False
                    if buf[:4]==b'RECV':
                        try:
                            z=open(buf[8:].decode(),'rb').read(); o=b''.join(b'DATA'+struct.pack('<I',len(z[i:i+65536]))+z[i:i+65536] for i in range(0,len(z),65536))+b'DONE'+bytes(4)
                        except OSError: o=b'FAIL'+struct.pack('<I',25)+b'No such file or directory'
                        for i in range(0,len(o),4096):
                            send(b'WRTE',7,a,o[i:i+4096])
                            if get()[0]!=b'OKAY': raise EOFError
                        get(); fin=None; break
                    while len(buf)>=8:
                        c4,n=buf[:4],struct.unpack('<I',buf[4:8])[0]
                        if c4==b'DONE': fh.close(); fin=True; break
                        if len(buf)<8+n: break
                        if c4==b'SEND': fh=open(buf[8:8+n].decode().rsplit(',',1)[0],'wb')
                        else: assert c4==b'DATA'; fh.write(buf[8:8+n])
                        buf=buf[8+n:]
                    if fin: break
                if fin is None: continue
                send(b'WRTE',7,a,b'OKAY'+bytes(4)); assert get()[0]==b'OKAY'; get(); continue
            if cmd=='DROP':c.close();return
            send(b'OKAY',7,a); o=b'' if cmd.startswith('input') else subprocess.run(cmd,shell=True,capture_output=True).stdout
            for i in range(0,len(o),4096):
                send(b'WRTE',7,a,o[i:i+4096]); assert get()[0]==b'OKAY'
            send(b'CLSE',7,a); get()
    except (EOFError,OSError):pass
class H(http.server.BaseHTTPRequestHandler):
    def do_POST(s):
        s.rfile.read(int(s.headers['Content-Length'])); s.send_response(200 if s.path=='/5/input/key' else 404); s.send_header('Content-Length','0'); s.end_headers()
    def log_message(*a):pass
threading.Thread(target=http.server.ThreadingHTTPServer(('127.0.0.1',11925),H).serve_forever,daemon=True).start()
l=socket.socket();l.setsockopt(1,2,1);l.bind(('127.0.0.1',15555));l.listen()
while 1:threading.Thread(target=srv,args=(l.accept()[0],),daemon=True).start()
