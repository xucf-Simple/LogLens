import asyncio,base64,json,pathlib,ssl,time,unittest
import test_engine as fixtures
from engine import CertificateAuthority
from lab import compare,assertions
import h2.connection,h2.config,h2.events
from wsproto import WSConnection,ConnectionType
from wsproto.events import Request,AcceptConnection,TextMessage,BytesMessage,Ping,CloseConnection

class LabTests(unittest.IsolatedAsyncioTestCase):
    handle=fixtures.NetworkTests.handle;call=fixtures.NetworkTests.call;asyncTearDown=fixtures.NetworkTests.asyncTearDown
    async def asyncSetUp(self):
        await fixtures.NetworkTests.asyncSetUp(self);self.events=[]
        def event(kind,**data):
            self.events.append((kind,data))
            if kind=='flow':self.flows.append(data['flow'])
        self.engine.events=event
    async def pending(self):
        async def wait():
            while not self.engine.lab.pending:await asyncio.sleep(.01)
            return next(iter(self.engine.lab.pending))
        return await asyncio.wait_for(wait(),3)
    async def test_request_and_response_breakpoint_edit(self):
        self.engine.configure({'breakpoints':[dict(id='request-rule',enabled=True,stage='request',pattern=self.url+'/*')]})
        task=asyncio.create_task(self.call('/echo',method='POST',body='{"old":true}'));ident=await self.pending()
        self.assertFalse(self.origin_calls)
        self.engine.lab.resolve(ident,{'action':'replace','url':self.url+'/edited','headers':[['Content-Type','application/json']],'body':'{"new":"中文"}'})
        result=await task;value=json.loads(result['body']);self.assertEqual(value['path'],'/edited');self.assertIn('中文',value['body'])
        self.engine.configure({'breakpoints':[dict(id='response-rule',enabled=True,stage='response',pattern=self.url+'/*')]})
        task=asyncio.create_task(self.call());ident=await self.pending();self.engine.lab.resolve(ident,{'action':'replace','status':202,'headers':[['Content-Type','application/json']],'body':'{"edited":true}'})
        result=await task;self.assertEqual(result['status'],202);self.assertEqual(json.loads(result['body']),{'edited':True})
    async def test_breakpoint_disable_release_and_large_stream_skip(self):
        self.engine.configure({'breakpoints':[dict(id='r',enabled=True,stage='request',pattern=self.url+'/*')]})
        task=asyncio.create_task(self.call());await self.pending();self.engine.configure({});self.assertEqual((await task)['status'],200);self.assertFalse(self.engine.lab.pending)
        self.engine.configure({'breakpoints':[dict(id='s',enabled=True,stage='response',pattern=self.url+'/*')]})
        result=await self.call('/bytes/2097152');self.assertEqual(result['bytes'],2097152);self.assertFalse(self.engine.lab.pending);self.assertIn('1MiB',self.flows[-1]['note'])
    async def test_fault_scope_every_and_live_restore(self):
        scenario=dict(enabled=True,mode='response',pattern=self.url+'/echo',every=2,status=503,body='{"fault":true}')
        self.engine.configure({'scenario':scenario});self.assertEqual((await self.call())['status'],200);self.assertEqual((await self.call())['status'],503);self.assertEqual((await self.call('/other'))['status'],200)
        self.engine.configure({'scenario':dict(scenario,mode='timeout',every=1,delay=200)})
        start=time.monotonic();await self.call();self.assertGreater(time.monotonic()-start,.18)
        self.engine.configure({'scenario':dict(scenario,mode='timeout',every=1,delay=10000)})
        task=asyncio.create_task(self.call());await asyncio.sleep(.08);start=time.monotonic();self.engine.configure({});await task;self.assertLess(time.monotonic()-start,.7)
        self.engine.configure({'scenario':dict(scenario,mode='timeout',every=1,delay=200)})
        await self.engine.stop();await self.engine.start(port=0,tls=True)
        start=time.monotonic();await self.call();self.assertGreater(time.monotonic()-start,.18)
    async def test_fault_disconnect_and_truncation(self):
        scenario=dict(enabled=True,mode='disconnect',pattern=self.url+'/*')
        self.engine.configure({'scenario':scenario})
        with self.assertRaises(Exception):await self.call()
        self.assertFalse(self.origin_calls)
        self.engine.configure({'scenario':dict(scenario,mode='truncate',afterBytes=1024)})
        with self.assertRaises(Exception):await self.call('/bytes/131072')
        await asyncio.sleep(.02);self.assertIn('中途',self.flows[-1]['error'])
    async def test_diff_assertions_and_ordered_batch(self):
        result=compare({'body':'{"a":1,"stamp":1,"old":true}'},{'body':'{"a":2,"stamp":9,"new":true}'},['$.stamp']);self.assertEqual({x['kind'] for x in result['changes']},{'值变化','新增','缺失'})
        self.assertTrue(all(x['passed'] for x in assertions({'body':'{"code":0,"data":[1]}','status':200,'elapsedMs':15},['status=200','duration<=100','exists:data.0','json:code=0'])))
        report=await self.engine.lab.batch({'requests':[{'name':'第一步','request':{'url':self.url+'/echo','method':'GET'}},{'name':'变量复用','request':{'url':self.url+'{{next}}','method':'GET'}}],'extract':{'next':'path'},'assertions':['status=200','exists:path'],'iterations':2},'batch-test')
        self.assertEqual(report['passed'],4);self.assertEqual([x['name'] for x in report['results']],['第一步','变量复用']*2)
        report=await self.engine.lab.batch({'requests':[{'url':self.url+'/echo'}]*3,'assertions':['status=500'],'stopOnFailure':True},'fail-fast');self.assertEqual(len(report['results']),1);self.assertTrue(report['stopped'])
    async def h2_origin(self,reader,writer):
        conn=h2.connection.H2Connection(config=h2.config.H2Configuration(client_side=False));conn.initiate_connection();writer.write(conn.data_to_send());await writer.drain();requests={};pending={}
        try:
            while data:=await reader.read(16384):
                for event in conn.receive_data(data):
                    if isinstance(event,h2.events.RequestReceived):requests[event.stream_id]={'headers':dict(event.headers),'body':bytearray()}
                    elif isinstance(event,h2.events.DataReceived):requests[event.stream_id]['body'].extend(event.data);conn.acknowledge_received_data(event.flow_controlled_length,event.stream_id)
                    elif isinstance(event,h2.events.StreamEnded):
                        r=requests[event.stream_id];path=r['headers'][b':path'].decode();payload=b'x'*262144 if path.startswith('/large') else json.dumps({'path':path,'body':bytes(r['body']).decode()}).encode()
                        conn.send_headers(event.stream_id,[(b':status',b'200'),(b'content-type',b'application/json'),(b'content-length',str(len(payload)).encode())]);pending[event.stream_id]=[payload,0]
                for stream,(payload,position) in list(pending.items()):
                    while position<len(payload):
                        size=min(conn.local_flow_control_window(stream),conn.max_outbound_frame_size,len(payload)-position)
                        if size<=0:break
                        conn.send_data(stream,payload[position:position+size],end_stream=position+size==len(payload));position+=size
                    if position==len(payload):pending.pop(stream)
                    else:pending[stream][1]=position
                writer.write(conn.data_to_send());await writer.drain()
        except (ConnectionError,asyncio.CancelledError):pass
        finally:writer.close()
    async def test_http2_upstream_and_proxy_large_flow_control(self):
        ca=CertificateAuthority(self.root/'h2-ca');context=ca.context('127.0.0.1');context.set_alpn_protocols(['h2']);server=await asyncio.start_server(self.h2_origin,'127.0.0.1',0,ssl=context);port=server.sockets[0].getsockname()[1]
        try:
            direct=await asyncio.wait_for(self.engine.request({'url':f'https://127.0.0.1:{port}/large','ca':str(ca.cert_path)},'h2-direct'),10);self.assertEqual(direct['bytes'],262144);self.assertEqual(direct['protocol'],'HTTP/2')
            self.engine.configure({'upstreamCA':str(ca.cert_path)})
            replies=await asyncio.wait_for(asyncio.gather(*(self.engine.request({'url':f'https://127.0.0.1:{port}/large','proxy':True},str(i)) for i in range(3))),10)
            self.assertEqual([r['bytes'] for r in replies],[262144]*3);self.assertEqual(self.flows[-1]['upstreamProtocol'],'HTTP/2');self.assertEqual(self.flows[-1]['protocol'],'HTTP/2')
        finally:server.close();await server.wait_closed()
    async def test_http2_multiple_streams_one_client(self):
        file=self.root/'h2-response.bin';file.write_bytes(b'a'*131072);self.engine.configure({'rules':[dict(kind='local',pattern='https://streams.example.test/*',file=str(file))]})
        reader,writer=await asyncio.open_connection('127.0.0.1',self.engine.listen['port']);writer.write(b'CONNECT streams.example.test:443 HTTP/1.1\r\nHost: streams.example.test:443\r\n\r\n');await writer.drain();await reader.readuntil(b'\r\n\r\n')
        context=ssl.create_default_context(cafile=str(self.engine.ca.cert_path));context.set_alpn_protocols(['h2']);await writer.start_tls(context,server_hostname='streams.example.test');conn=h2.connection.H2Connection();conn.initiate_connection();results={1:0,3:0,5:0};ended=set()
        for stream in results:conn.send_headers(stream,[(b':method',b'GET'),(b':scheme',b'https'),(b':authority',b'streams.example.test'),(b':path',b'/test')],end_stream=True)
        writer.write(conn.data_to_send());await writer.drain()
        try:
            async with asyncio.timeout(10):
                while len(ended)<3:
                    data=await reader.read(16384);self.assertTrue(data)
                    for event in conn.receive_data(data):
                        if isinstance(event,h2.events.DataReceived):results[event.stream_id]+=len(event.data);conn.acknowledge_received_data(event.flow_controlled_length,event.stream_id)
                        elif isinstance(event,h2.events.StreamEnded):ended.add(event.stream_id)
                    writer.write(conn.data_to_send());await writer.drain()
            self.assertEqual(list(results.values()),[131072]*3)
        finally:writer.close()
    async def ws_origin(self,reader,writer):
        ws=WSConnection(ConnectionType.SERVER)
        try:
            while data:=await reader.read(16384):
                ws.receive_data(data)
                for event in ws.events():
                    if isinstance(event,Request):writer.write(ws.send(AcceptConnection()))
                    elif isinstance(event,TextMessage):writer.write(ws.send(TextMessage(data=event.data,message_finished=event.message_finished)))
                    elif isinstance(event,BytesMessage):writer.write(ws.send(BytesMessage(data=event.data,message_finished=event.message_finished)))
                    elif isinstance(event,Ping):writer.write(ws.send(event.response()))
                    elif isinstance(event,CloseConnection):writer.write(ws.send(event.response()));await writer.drain();return
                await writer.drain()
        except (ConnectionError,asyncio.CancelledError):pass
        finally:writer.close()
    async def test_websocket_proxy_text_binary_and_close(self):
        from websocket_tools import control
        server=await asyncio.start_server(self.ws_origin,'127.0.0.1',0);port=server.sockets[0].getsockname()[1]
        try:
            result=await control(self.engine,'wsConnect',{'url':f'ws://127.0.0.1:{port}/socket','proxy':True});ident=result['connection']
            await control(self.engine,'wsSend',{'connection':ident,'text':'中文 WebSocket'})
            await control(self.engine,'wsSend',{'connection':ident,'binary':True,'text':base64.b64encode(bytes(range(255))).decode()})
            async with asyncio.timeout(3):
                while len([v for k,v in self.events if k=='websocket' and v['frame']['connection']==ident and v['frame']['direction']=='接收'])<2:await asyncio.sleep(.01)
            self.assertTrue(any(k=='websocket' and '中文' in v['frame']['data'] for k,v in self.events));self.assertTrue(any(k=='websocket' and '二进制' in v['frame']['kind'] for k,v in self.events))
            await control(self.engine,'wsClose',{'connection':ident});await asyncio.sleep(.05);self.assertTrue(any(x['status']==101 for x in self.flows))
        finally:server.close();await server.wait_closed()
    async def test_secure_websocket_proxy_with_explicit_test_ca(self):
        from websocket_tools import control
        ca=CertificateAuthority(self.root/'wss-ca');context=fixtures.http1_context(ca);server=await asyncio.start_server(self.ws_origin,'127.0.0.1',0,ssl=context);port=server.sockets[0].getsockname()[1]
        try:
            self.engine.configure({'upstreamCA':str(ca.cert_path)})
            value=await control(self.engine,'wsConnect',{'url':f'wss://127.0.0.1:{port}/secure','proxy':True});ident=value['connection']
            await control(self.engine,'wsSend',{'connection':ident,'text':'secure-fixture'})
            async with asyncio.timeout(3):
                while not any(k=='websocket' and v['frame']['connection']==ident and v['frame']['direction']=='接收' for k,v in self.events):await asyncio.sleep(.01)
            self.assertTrue(any(k=='websocket' and v['frame']['source']=='代理' for k,v in self.events))
            await control(self.engine,'wsClose',{'connection':ident})
        finally:server.close();await server.wait_closed()

if __name__=='__main__':unittest.main(verbosity=2)
