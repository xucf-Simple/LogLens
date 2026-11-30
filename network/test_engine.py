import asyncio,json,pathlib,tempfile,time,unittest,ssl,base64,sys,shutil,urllib.parse
from engine import Engine,CertificateAuthority,import_curl,matches,redact,public_url,h11
from cryptography import x509
from cryptography.hazmat.primitives import hashes,serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography.x509.oid import NameOID,ExtendedKeyUsageOID
import datetime

def http1_context(ca):
    context=ca.context('127.0.0.1');context.set_alpn_protocols(['http/1.1']);return context

class NetworkTests(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        self.temp=tempfile.TemporaryDirectory();self.root=pathlib.Path(self.temp.name);self.flows=[];self.origin_calls=[]
        self.engine=Engine(self.root/'state',lambda kind,**data:self.flows.append(data['flow']) if kind=='flow' else None)
        self.origin=await asyncio.start_server(self.handle,'127.0.0.1',0);self.port=self.origin.sockets[0].getsockname()[1];self.url=f'http://127.0.0.1:{self.port}'
        await self.engine.start(port=0,tls=True)
    async def asyncTearDown(self):
        await self.engine.stop();self.origin.close();await self.origin.wait_closed();await asyncio.sleep(.04)
        try:self.temp.cleanup()
        except PermissionError:pass
    async def handle(self,reader,writer):
        conn=h11.Connection(h11.SERVER);request=None;body=bytearray()
        try:
            while True:
                event=conn.next_event()
                if event is h11.NEED_DATA:conn.receive_data(await reader.read(16384));continue
                if isinstance(event,h11.Request):request=event
                elif isinstance(event,h11.Data):body.extend(event.data)
                elif isinstance(event,h11.EndOfMessage):break
                else:return
            target=request.target.decode();headers=[(k.decode(),v.decode()) for k,v in request.headers];self.origin_calls.append((target,headers,bytes(body)))
            if target.startswith('/bytes/'):
                size=int(target.split('/bytes/')[1].split('?')[0]);payload=b'x'*size;kind='application/octet-stream'
            elif target.startswith('/redirect'):
                location=urllib.parse.parse_qs(urllib.parse.urlsplit(target).query).get('to',['/echo?redirected=1'])[0]
                writer.write(conn.send(h11.Response(status_code=302,headers=[('Location',location),('Content-Length','0'),('Connection','close')])));writer.write(conn.send(h11.EndOfMessage()));await writer.drain();return
            else:payload=json.dumps({'path':target,'body':body.decode('utf8',errors='replace'),'headers':dict(headers)}).encode();kind='application/json'
            writer.write(conn.send(h11.Response(status_code=200,headers=[('Content-Type',kind),('Content-Length',str(len(payload))),('X-Request-Id','controlled-server-id'),('Connection','close')])));await writer.drain()
            for n in range(0,len(payload),16384):writer.write(conn.send(h11.Data(data=payload[n:n+16384])));await writer.drain()
            writer.write(conn.send(h11.EndOfMessage()));await writer.drain()
        except (ConnectionError,asyncio.CancelledError):pass
        finally:writer.close()
    async def call(self,path='/echo',**values):
        req=dict(url=self.url+path,method='GET',proxy=True,headers=[]);req.update(values)
        return await asyncio.wait_for(self.engine.request(req,'test'),15)
    async def test_proxy_stream_and_raw_preview(self):
        result=await self.call('/bytes/3145728');self.assertEqual(result['bytes'],3145728);self.assertEqual(pathlib.Path(result['bodyPath']).stat().st_size,3145728)
        await asyncio.sleep(.02);self.assertEqual(self.flows[-1]['downloadBytes'],3145728);self.assertLessEqual(len(self.flows[-1]['responseBody']),6000)
    async def test_local_missing_and_file_change(self):
        file=self.root/'本地响应.json';file.write_text('{"value":"中文"}','utf8')
        rule=dict(kind='local',name='local',enabled=True,pattern=self.url+'/echo',method='POST',file=str(file),status=201,headers=[['Content-Type','application/json']])
        self.engine.configure({'rules':[rule]});r=await self.call('/echo?q=1',method='POST',body='hello');self.assertEqual(r['status'],201);self.assertIn('中文',r['body']);self.assertFalse(self.origin_calls)
        file.write_text('{"changed":true}','utf8');r=await self.call('/echo',method='POST');self.assertIn('changed',r['body'])
        # CONNECT normally uses :443 even when an entered mapping URL omits it.
        secure=dict(rule,pattern='https://fixture.example.test/echo?copied=query')
        self.engine.configure({'rules':[secure]})
        r=await self.engine.request(dict(url='https://fixture.example.test/echo?runtime=query',method='POST',proxy=True),'tls-local')
        self.assertEqual(r['status'],201);self.assertIn('changed',r['body']);self.assertFalse(self.origin_calls)
        self.engine.configure({'rules':[rule]})
        # The client may receive its last byte before the server closes its file generator.
        # Windows disallows unlink during that short cleanup interval; a real leaked handle still fails.
        for attempt in range(50):
            try:file.unlink();break
            except PermissionError:
                if attempt==49:raise
                await asyncio.sleep(.02)
        r=await self.call('/echo',method='POST');self.assertEqual(r['status'],200);await asyncio.sleep(.02);self.assertIn('回源',self.flows[-1]['rule'])
    async def test_remote_path_query_and_credentials(self):
        rule=dict(kind='remote',enabled=True,pattern=f'http://localhost:{self.port}/old/*',target=self.url+'/new/*',preserveQuery=True)
        self.engine.configure({'rules':[rule]});r=await self.engine.request(dict(url=f'http://localhost:{self.port}/old/path?q=2',proxy=True,headers=[['Authorization','secret'],['Cookie','secret']],method='GET'),'r');body=json.loads(r['body']);self.assertEqual(body['path'],'/new/path?q=2');self.assertNotIn('authorization',body['headers']);self.assertEqual(body['headers']['host'],f'127.0.0.1:{self.port}')
    async def test_tls_mitm_and_upstream_verification(self):
        ca=CertificateAuthority(self.root/'origin-ca');server=await asyncio.start_server(self.handle,'127.0.0.1',0,ssl=http1_context(ca));port=server.sockets[0].getsockname()[1]
        try:
            self.engine.configure({'upstreamCA':str(ca.cert_path)})
            # The client sees the proxy's certificate; the upstream CA belongs only to the proxy.
            # Both independently generated fixture roots have the same subject and no root SKI;
            # loading both into the client trust store can select the wrong issuer in OpenSSL.
            client_ca=str(self.engine.ca.cert_path)
            r=await self.engine.request(dict(url=f'https://127.0.0.1:{port}/echo',method='GET',proxy=True,ca=client_ca),'tls');self.assertEqual(r['status'],200)
            self.engine.configure({});r=await self.engine.request(dict(url=f'https://127.0.0.1:{port}/echo',method='GET',proxy=True,ca=client_ca),'bad');self.assertEqual(r['status'],502);self.assertIn('CERTIFICATE_VERIFY_FAILED',r['body'])
        finally:server.close();await server.wait_closed()
    async def test_parallel_first_tls_and_external_curl(self):
        ca=CertificateAuthority(self.root/'parallel-origin-ca');server=await asyncio.start_server(self.handle,'127.0.0.1',0,ssl=http1_context(ca));port=server.sockets[0].getsockname()[1]
        try:
            self.engine.configure({'upstreamCA':str(ca.cert_path)})
            req=dict(url=f'https://127.0.0.1:{port}/echo',method='GET',proxy=True)
            replies=await asyncio.gather(*(self.engine.request(req,str(i)) for i in range(8)))
            self.assertEqual([r['status'] for r in replies],[200]*8)
            await asyncio.sleep(.02);self.assertEqual(self.flows[-1]['requestId'],'controlled-server-id')
            reader,writer=await asyncio.open_connection('127.0.0.1',self.engine.listen['port'])
            writer.write(f'CONNECT 127.0.0.1:{port} HTTP/1.1\r\nHost: 127.0.0.1:{port}\r\n\r\n'.encode());await writer.drain();await reader.readuntil(b'\r\n\r\n')
            await writer.start_tls(ssl.create_default_context(cafile=str(self.engine.ca.cert_path)),server_hostname='127.0.0.1')
            certificate=x509.load_der_x509_certificate(writer.get_extra_info('ssl_object').getpeercert(binary_form=True))
            self.assertIn(ExtendedKeyUsageOID.SERVER_AUTH,certificate.extensions.get_extension_for_class(x509.ExtendedKeyUsage).value)
            self.assertLess((certificate.not_valid_after_utc-certificate.not_valid_before_utc).days,398)
            writer.write(f'GET /echo HTTP/1.1\r\nHost: 127.0.0.1:{port}\r\nConnection: close\r\n\r\n'.encode());await writer.drain();await reader.read();writer.close();await writer.wait_closed()
            curl=shutil.which('curl.exe') or shutil.which('curl')
            if curl:
                # A local debug CA has no public CRL/OCSP endpoint. Schannel can
                # tolerate unavailable revocation data while still validating CA/name.
                flags=['--ssl-revoke-best-effort'] if sys.platform=='win32' else []
                process=await asyncio.create_subprocess_exec(curl,'--silent','--show-error','--http1.1','--max-time','8','--noproxy','','--proxy',f"http://127.0.0.1:{self.engine.listen['port']}",'--cacert',str(self.engine.ca.cert_path),*flags,req['url'],stdout=asyncio.subprocess.PIPE,stderr=asyncio.subprocess.PIPE)
                output,error=await asyncio.wait_for(process.communicate(),10)
                self.assertEqual(process.returncode,0,error.decode(errors='replace'));self.assertIn(b'"path": "/echo"',output)
                print('PASS external curl HTTPS proxy with explicit local CA',flush=True)
        finally:server.close();await server.wait_closed()
    async def test_same_host_cross_port_credentials_and_cache(self):
        other=await asyncio.start_server(self.handle,'127.0.0.1',0);port=other.sockets[0].getsockname()[1]
        try:
            target=f'http://127.0.0.1:{port}/echo'
            self.engine.configure({'rules':[dict(kind='remote',pattern=self.url+'/map',target=target)]})
            auth=[['Authorization','secret'],['Cookie','secret']]
            result=await self.call('/map',headers=auth);self.assertNotIn('authorization',json.loads(result['body'])['headers'])
            result=await self.call('/redirect?to='+urllib.parse.quote(target,safe=''),headers=auth)
            self.assertNotIn('cookie',json.loads(result['body'])['headers'])
            folder=self.engine.folder/'responses';ordinary=folder/'user-file.bin';ordinary.write_bytes(b'keep')
            for i in range(105):(folder/(f'{i:024x}'+'.bin')).write_bytes(b'test')
            await self.call();self.assertTrue(ordinary.exists());self.assertLessEqual(len(list(folder.glob('*.bin'))),102)
            self.engine.configure({'throttle':dict(enabled=True,download=16,host='*')})
            task=asyncio.create_task(self.call('/bytes/65536'))
            # Cancel an actual in-flight file, not a request still starting under CPU load.
            deadline=time.monotonic()+5
            while not any(path.exists() for path in self.engine.active_responses) and not task.done() and time.monotonic()<deadline:
                await asyncio.sleep(.01)
            self.assertTrue(any(path.exists() for path in self.engine.active_responses),'partial response fixture did not start')
            before=set(folder.glob('*.bin'));task.cancel()
            with self.assertRaises(asyncio.CancelledError):await task
            self.assertLess(len(set(folder.glob('*.bin'))),len(before));self.assertFalse(self.engine.active_responses)
        finally:other.close();await other.wait_closed()
    async def test_mutual_tls_direct_and_proxy_boundary(self):
        ca=CertificateAuthority(self.root/'mtls-origin-ca');context=http1_context(ca);context.load_verify_locations(cafile=str(ca.cert_path));context.verify_mode=ssl.CERT_REQUIRED
        server=await asyncio.start_server(self.handle,'127.0.0.1',0,ssl=context);port=server.sockets[0].getsockname()[1]
        key=rsa.generate_private_key(public_exponent=65537,key_size=2048);now=datetime.datetime.now(datetime.timezone.utc)
        cert=(x509.CertificateBuilder().subject_name(x509.Name([x509.NameAttribute(NameOID.COMMON_NAME,'controlled-client')])).issuer_name(ca.cert.subject).public_key(key.public_key()).serial_number(x509.random_serial_number()).not_valid_before(now-datetime.timedelta(days=1)).not_valid_after(now+datetime.timedelta(days=1)).add_extension(x509.BasicConstraints(ca=False,path_length=None),True).add_extension(x509.ExtendedKeyUsage([ExtendedKeyUsageOID.CLIENT_AUTH]),False).sign(ca.key,hashes.SHA256()))
        cert_file=self.root/'client.pem';key_file=self.root/'client-key.pem';cert_file.write_bytes(cert.public_bytes(serialization.Encoding.PEM));key_file.write_bytes(key.private_bytes(serialization.Encoding.PEM,serialization.PrivateFormat.PKCS8,serialization.BestAvailableEncryption(b'fixture-password')))
        req=dict(url=f'https://127.0.0.1:{port}/echo',method='GET',ca=str(ca.cert_path),clientCertificate=str(cert_file),clientKey=str(key_file),clientKeyPassword='fixture-password')
        try:
            result=await self.engine.request(req,'mtls');self.assertEqual(result['status'],200)
            with self.assertRaises(ValueError):await self.engine.request(dict(req,proxy=True),'mtls-proxy')
            with self.assertRaises((ValueError,ssl.SSLError)):await self.engine.request(dict(req,clientKeyPassword=''),'encrypted-key-without-password')
        finally:server.close();await server.wait_closed()
    async def test_shared_download_and_live_disable(self):
        self.engine.configure({'throttle':dict(enabled=True,download=1024,shared=True,client='*',host='127.0.0.1')})
        start=time.monotonic();a,b=await asyncio.gather(self.call('/bytes/131072'),self.call('/bytes/131072'));elapsed=time.monotonic()-start
        self.assertGreater(elapsed,1.8);self.assertLess(elapsed,3.7);self.assertEqual(a['bytes']+b['bytes'],262144)
        self.engine.configure({'throttle':dict(enabled=True,download=64,host='127.0.0.1')});task=asyncio.create_task(self.call('/bytes/131072'));await asyncio.sleep(.25);start=time.monotonic();self.engine.configure({});await task;self.assertLess(time.monotonic()-start,1)
        print('MEASURE shared 2x128KiB at 1024kbps:',round(elapsed,3),'seconds',flush=True)
    async def test_shared_upload_and_latency(self):
        self.engine.configure({'throttle':dict(enabled=True,upload=1024,latency=0,host='127.0.0.1',shared=True)})
        payload='a'*131072;start=time.monotonic();await asyncio.gather(self.call('/echo',method='POST',body=payload),self.call('/echo',method='POST',body=payload));elapsed=time.monotonic()-start;self.assertGreater(elapsed,1.8);self.assertLess(elapsed,3.7)
        self.engine.configure({'throttle':dict(enabled=True,latency=400,host='127.0.0.1')});start=time.monotonic();await self.call();delay=time.monotonic()-start;self.assertGreater(delay,.37);self.assertLess(delay,1)
        print('MEASURE shared upload:',round(elapsed,3),'seconds; extra RTT400:',round(delay,3),'seconds',flush=True)
    async def test_json_comments_wire_and_raw_preservation(self):
        source='// ignored {{unused}}\n{"url":"https://host.test/a//b",/* info */"value":{{count}},"large":9007199254740993123}'
        r=await self.call('/echo',method='POST',body=source,editorJson=True,variables={'count':3})
        wire=json.loads(r['body'])['body'];self.assertEqual(json.loads(wire),{'url':'https://host.test/a//b','value':3,'large':9007199254740993123})
        self.assertIn('9007199254740993123',wire);self.assertNotIn('/* info */',wire);self.assertTrue(source.startswith('// ignored'))
        r=await self.call('/echo',method='POST',body='// raw must remain',editorJson=False)
        self.assertEqual(json.loads(r['body'])['body'],'// raw must remain')
        before=len(self.origin_calls)
        for invalid in ['{"n":1/* no concatenation */2}','{/* unterminated','{"x":{{missing}}}']:
            with self.assertRaises(ValueError):await self.call('/echo',method='POST',body=invalid,editorJson=True)
        self.assertEqual(len(self.origin_calls),before)

    async def test_chunked_upload_redirect_and_file(self):
        r=await self.call('/redirect');self.assertEqual(r['status'],200);self.assertEqual(len(r['redirects']),1)
        file=self.root/'upload.txt';file.write_text('file-body-中文','utf8');r=await self.call(method='POST',file=str(file),bodyKind='multipart');body=json.loads(r['body']);self.assertIn('file-body-中文',body['body']);self.assertIn('multipart/form-data',body['headers']['content-type'])
    async def test_phone_certificate_guide_and_directory_boundary(self):
        port=self.engine.listen['port'];r=await self.engine.request(dict(url=f'http://127.0.0.1:{port}/',method='GET'),'guide');self.assertIn('下载本机公开',r['body'])
        r=await self.engine.request(dict(url=f'http://127.0.0.1:{port}/ca.crt',method='GET'),'ca');self.assertGreater(r['bytes'],500);self.assertNotIn('PRIVATE KEY',pathlib.Path(r['bodyPath']).read_bytes().decode('ascii',errors='ignore'))
        directory=self.root/'mock';directory.mkdir();(directory/'item.txt').write_text('directory replacement','utf8');self.engine.configure({'rules':[dict(kind='local',pattern=self.url+'/assets/*',file=str(directory))]})
        r=await self.call('/assets/item.txt');self.assertIn('directory replacement',r['body']);self.assertFalse(self.origin_calls)
        r=await self.call('/assets/%2e%2e/outside');self.assertEqual(r['status'],502);self.assertIn('目录',r['body'])
    async def test_bind_errors_and_invalid_configuration(self):
        with self.assertRaises(ValueError):await self.engine.start()
        with self.assertRaises(ValueError):self.engine.configure({'throttle':{'download':-1}})
        with self.assertRaises(ValueError):self.engine.configure({'rules':[{'kind':'unknown'}]})
        other=Engine(self.root/'other')
        with self.assertRaises(ValueError):await other.start(host='0.0.0.0',port=0,allowed='')
    async def test_scope_parser_privacy_and_cancellation(self):
        self.assertTrue(matches(dict(pattern='https://a.test/*',method='GET'), 'https://a.test/a?q=1','GET','127.0.0.1'))
        self.assertTrue(matches(dict(pattern='https://a.test/*'), 'https://A.TEST:443/a?q=1','GET','127.0.0.1'))
        self.assertTrue(matches(dict(pattern='http://a.test:80/a?old=value'), 'http://a.test/a?new=value','GET','127.0.0.1'))
        self.assertTrue(matches(dict(pattern='https://a.test/a?x=[1]',query=True), 'https://a.test/a?x=[1]','GET','127.0.0.1'))
        self.assertFalse(matches(dict(pattern='https://a.test/*',client='other'),'https://a.test/a','GET','127.0.0.1'))
        req=import_curl("curl -X POST 'https://example.com/test' -H 'X-Test: value' --data-raw '{\"a\":1}'");self.assertEqual(req['method'],'POST');self.assertEqual(req['body'],'{"a":1}')
        with self.assertRaises(ValueError):import_curl('curl https://example.com ; echo unsafe')
        self.assertIn('隐藏',redact([('Authorization','secret')])[0][1]);self.assertNotIn('secret',public_url('https://a.test/?token=secret'))
        self.engine.configure({'throttle':dict(enabled=True,download=16,host='*')});task=asyncio.create_task(self.call('/bytes/65536'));await asyncio.sleep(.1);task.cancel()
        with self.assertRaises(asyncio.CancelledError):await task

if __name__=='__main__':unittest.main(verbosity=2)
