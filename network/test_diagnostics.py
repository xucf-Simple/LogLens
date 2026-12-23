import asyncio,json,pathlib,ssl,tempfile,unittest
from engine import Engine
from proxy import track_client

class DiagnosticTests(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        self.temp=tempfile.TemporaryDirectory();self.events=[]
        self.engine=Engine(pathlib.Path(self.temp.name),lambda kind,**v:self.events.append(dict(event=kind,**v)))
    async def asyncTearDown(self):
        await self.engine.stop();await asyncio.sleep(.03)
        try:self.temp.cleanup()
        except PermissionError:pass
    def diagnostics(self):return [e for e in self.events if e['event']=='proxyDiagnostic']
    async def wait_code(self,code):
        for _ in range(100):
            if any(e['code']==code for e in self.diagnostics()):return
            await asyncio.sleep(.02)
        self.fail('missing event '+code)
    async def test_metadata_redaction_and_bounded_coalescing(self):
        for _ in range(10):self.engine.diagnostics.emit('HTTP_REQUEST','192.0.2.1',url='https://secret.invalid/?token=PRIVATE',headers={'Authorization':'PRIVATE'},body='PRIVATE',error='PRIVATE')
        self.assertEqual(len(self.diagnostics()),1);self.assertNotIn('PRIVATE',json.dumps(self.diagnostics()));self.assertNotIn('secret.invalid',json.dumps(self.diagnostics()))
        for i in range(1,201):self.engine.diagnostics.emit('CLIENT_CONNECTED','192.0.2.'+str(i))
        self.assertLessEqual(len(self.engine.diagnostics.last),128)
    async def test_rejected_peer_gets_same_403_and_explicit_reason(self):
        class Writer:
            def __init__(self):self.data=bytearray()
            def get_extra_info(self,key):return ('192.0.2.163',1234) if key=='peername' else None
            def write(self,data):self.data.extend(data)
            async def drain(self):pass
            def close(self):pass
            async def wait_closed(self):pass
        self.engine.listen={'allowed':'192.0.2.139'};reader=asyncio.StreamReader();writer=Writer()
        await self.engine.handle(reader,writer)
        self.assertTrue(writer.data.startswith(b'HTTP/1.1 403 Forbidden'))
        event=next(e for e in self.diagnostics() if e['code']=='CLIENT_REJECTED');self.assertEqual(event['client'],'192.0.2.163');self.assertEqual(event['allowed'],'192.0.2.139');self.assertFalse(event['loopback'])
    async def test_real_loopback_guide_and_lifecycle(self):
        status=await self.engine.start(port=0,tls=False)
        reader,writer=await asyncio.open_connection('127.0.0.1',status['port']);writer.write(b'GET / HTTP/1.1\r\nHost: loglens.local\r\nAuthorization: PRIVATE\r\n\r\n');await writer.drain();data=await reader.read();writer.close();await writer.wait_closed()
        self.assertIn(b'200',data);await self.wait_code('GUIDE_SERVED')
        self.assertTrue(all(e.get('loopback') for e in self.diagnostics() if e.get('client')))
        self.assertNotIn('PRIVATE',json.dumps(self.diagnostics()));self.assertFalse(self.engine.recent_clients['127.0.0.1']['tlsVerified'])
        first=status['diagnosticRun'];await self.engine.stop();self.assertTrue(any(e['code']=='PROXY_STOPPED' for e in self.diagnostics()));second=await self.engine.start(port=0,tls=False);self.assertNotEqual(first,second['diagnosticRun'])
    async def test_https_url_is_not_client_tls_evidence(self):
        track_client(self.engine,'192.0.2.1',True,'HTTP/1.1')
        self.assertTrue(self.engine.recent_clients['192.0.2.1']['https']);self.assertFalse(self.engine.recent_clients['192.0.2.1']['tlsVerified'])
    async def handshake(self,trust):
        status=await self.engine.start(port=0,tls=True);reader,writer=await asyncio.open_connection('127.0.0.1',status['port'])
        writer.write(b'CONNECT diagnostic.invalid:443 HTTP/1.1\r\nHost: diagnostic.invalid:443\r\n\r\n');await writer.drain();self.assertIn(b'200',await reader.readuntil(b'\r\n\r\n'))
        context=ssl.create_default_context(cafile=str(self.engine.ca.cert_path)) if trust else ssl.create_default_context()
        try:
            if trust:await writer.start_tls(context,server_hostname='diagnostic.invalid')
            else:
                with self.assertRaises(ssl.SSLCertVerificationError):await writer.start_tls(context,server_hostname='diagnostic.invalid')
            await self.wait_code('CLIENT_TLS_OK' if trust else 'CLIENT_TLS_FAILED')
        finally:
            writer.close()
            try:await writer.wait_closed()
            except (ssl.SSLError,ConnectionError):pass
    async def test_real_trusted_tls_is_reported(self):await self.handshake(True)
    async def test_real_rejected_tls_is_reported_without_raw_error(self):
        await self.handshake(False)
        failed=[e for e in self.diagnostics() if e['code']=='CLIENT_TLS_FAILED']
        self.assertTrue(failed)
        self.assertEqual(failed[-1].get('target'),'diagnostic.invalid:443')
        self.assertIn(failed[-1].get('tlsReason'),('cert_rejected','eof','other'))
        self.assertTrue(failed[-1].get('tlsAlert'))
        self.assertFalse(any(e['code']=='CLIENT_TLS_OK' for e in self.diagnostics()))
    async def test_broken_diagnostic_sink_cannot_break_guide(self):
        self.engine.diagnostics.engine.events=lambda *a,**k:(_ for _ in ()).throw(RuntimeError('fixture sink failure'))
        status=await self.engine.start(port=0,tls=False);reader,writer=await asyncio.open_connection('127.0.0.1',status['port']);writer.write(b'GET / HTTP/1.1\r\nHost: loglens.local\r\n\r\n');await writer.drain();self.assertIn(b'200',await reader.read());writer.close();await writer.wait_closed()

if __name__=='__main__':unittest.main()
