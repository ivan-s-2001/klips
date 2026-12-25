#!/usr/bin/env python3
"""Local synthetic Cobalt protocol fixture. No upstream network; no real media."""
import argparse,http.server,json,pathlib,ssl,time
p=argparse.ArgumentParser()
p.add_argument('--cert',required=True);p.add_argument('--key',required=True)
p.add_argument('--media',required=True);p.add_argument('--port',type=int,default=19276)
a=p.parse_args()
media=pathlib.Path(a.media).read_bytes()
assert 0<len(media)<10_000_000
normal='https://www.instagram.com/reel/CobaltFixture123/'
slow='https://www.instagram.com/reel/CobaltCancel123/'
class Handler(http.server.BaseHTTPRequestHandler):
 def log_message(self,fmt,*args):pass
 def send_bytes(self,status,mime,body):
  self.send_response(status);self.send_header('Content-Type',mime)
  self.send_header('Content-Length',str(len(body)));self.end_headers();self.wfile.write(body)
 def do_POST(self):
  if self.path!='/':return self.send_bytes(404,'text/plain',b'not found')
  try:
   n=int(self.headers.get('Content-Length','0'));assert 0<n<8192
   body=json.loads(self.rfile.read(n))
   assert body['url'] in {normal,slow}
   assert body['downloadMode']=='auto' and body['alwaysProxy'] is True and body['localProcessing']=='disabled'
   assert body['youtubeVideoContainer']=='mp4' and body['tiktokFullAudio'] is False
   assert not any(key in body for key in ('audioFormat','cookie','cookies','watermark'))
  except Exception:return self.send_bytes(400,'application/json',b'{"status":"error","error":{"code":"fixture.invalid"}}')
  fixture='slow' if body['url']==slow else 'normal'
  reply={"status":"tunnel","url":f"https://10.0.2.2:{a.port}/tunnel?fixture={fixture}","filename":"synthetic-fixture.mp4"}
  return self.send_bytes(200,'application/json',json.dumps(reply).encode())
 def do_GET(self):
  if self.path=='/health':return self.send_bytes(200,'text/plain',b'ok')
  if self.path in {'/direct-redirect','/direct-cross'}:
   self.send_response(302)
   self.send_header('Location','/tunnel?fixture=normal' if self.path=='/direct-redirect' else 'https://unapproved.invalid/never-request')
   self.send_header('Content-Length','0');self.end_headers();return
  if self.path=='/tunnel?fixture=normal':return self.send_bytes(200,'video/mp4',media)
  if self.path=='/tunnel?fixture=slow':
   total=8*1024*1024;block=(media*((65536//len(media))+1))[:65536]
   self.send_response(200);self.send_header('Content-Type','video/mp4')
   self.send_header('Content-Length',str(total));self.end_headers()
   try:
    for _ in range(total//len(block)):
     self.wfile.write(block);self.wfile.flush();time.sleep(.12)
   except (BrokenPipeError,ConnectionResetError,ssl.SSLError):pass
   return
  return self.send_bytes(404,'text/plain',b'not found')
server=http.server.ThreadingHTTPServer(('127.0.0.1',a.port),Handler)
context=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER);context.load_cert_chain(a.cert,a.key)
server.socket=context.wrap_socket(server.socket,server_side=True)
print('SYNTHETIC COBALT TLS fixture started on runner loopback',flush=True)
server.serve_forever()
