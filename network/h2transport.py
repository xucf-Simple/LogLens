"""Streaming HTTP/2 adapters for the shared HTTP exchange pipeline.

HTTP/1 framing here is internal only. All real HTTP/2 connections use hyper-h2,
HPACK, stream resets, flow control, bounded windows, and independent stream tasks.
"""
import asyncio,collections,urllib.parse
import h11,h2.connection,h2.config,h2.events,h2.settings,h2.exceptions

HOP={b'connection',b'proxy-connection',b'keep-alive',b'transfer-encoding',b'upgrade'}

class QueueReader:
    def __init__(self,initial=b'',ack=None):self.buffer=bytearray(initial);self.items=asyncio.Queue();self.ack=ack;self.eof=False
    async def readuntil(self,separator):
        while separator not in self.buffer:
            data=await self._next()
            if not data:raise asyncio.IncompleteReadError(bytes(self.buffer),None)
            self.buffer.extend(data)
            if len(self.buffer)>65536:raise ValueError('HTTP/2 请求头过大')
        end=self.buffer.index(separator)+len(separator);result=bytes(self.buffer[:end]);del self.buffer[:end];return result
    async def _next(self):
        if self.eof:return b''
        data,credit=await self.items.get()
        if data is None:self.eof=True;return b''
        if credit and self.ack:await self.ack(credit)
        return data
    async def read(self,n=16384):
        if not self.buffer:self.buffer.extend(await self._next())
        result=bytes(self.buffer[:n]);del self.buffer[:n];return result
    def feed(self,data,credit=0):self.items.put_nowait((data,credit))
    def end(self):self.items.put_nowait((None,0))

class H2Wire:
    def __init__(self,reader,writer,client):
        self.reader=reader;self.writer=writer;self.conn=h2.connection.H2Connection(config=h2.config.H2Configuration(client_side=client,header_encoding=None));self.changed=asyncio.Event();self.closed=False
        self.conn.local_settings=h2.settings.Settings(client=client,initial_values={h2.settings.SettingCodes.MAX_CONCURRENT_STREAMS:32,h2.settings.SettingCodes.MAX_HEADER_LIST_SIZE:65536,h2.settings.SettingCodes.ENABLE_PUSH:0})
    async def flush(self):
        data=self.conn.data_to_send()
        if data:self.writer.write(data)
        await self.writer.drain()
    async def credit(self,stream,amount):
        if self.closed:return
        try:self.conn.acknowledge_received_data(amount,stream);await self.flush()
        except (h2.exceptions.H2Error,ConnectionError):pass
    async def data(self,stream,data,end=False):
        position=0
        while position<len(data):
            if self.closed:raise ConnectionError('HTTP/2 连接已关闭')
            size=min(self.conn.local_flow_control_window(stream),self.conn.max_outbound_frame_size,len(data)-position)
            if size<=0:
                self.changed.clear();await asyncio.wait_for(self.changed.wait(),60);continue
            self.conn.send_data(stream,data[position:position+size]);position+=size;await self.flush()
        if end:self.conn.end_stream(stream);await self.flush()
    def wake(self):self.changed.set()

class ServerWriter:
    def __init__(self,parent,stream,request,client,method):
        self.parent=parent;self.stream=stream;self.client=client;self.decoder=h11.Connection(h11.CLIENT,max_incomplete_event_size=65536);self.decoder.send(request);self.decoder.send(h11.EndOfMessage());self.pending=collections.deque();self.ended=False
    def get_extra_info(self,name,default=None):return (self.client,0) if name=='peername' else 'HTTP/2' if name=='loglens_protocol' else default
    def write(self,data):
        self.decoder.receive_data(data)
        while True:
            event=self.decoder.next_event()
            if event is h11.NEED_DATA:break
            if isinstance(event,(h11.Response,h11.InformationalResponse)):
                if event.status_code==101:raise ValueError('HTTP/2 不支持 HTTP/1 WebSocket Upgrade；请使用 HTTP/1.1 WebSocket')
                headers=[(b':status',str(event.status_code).encode())]+[(k,v) for k,v in event.headers if k.lower() not in HOP]
                self.pending.append(('headers',headers))
            elif isinstance(event,h11.Data):self.pending.append(('data',bytes(event.data)))
            elif isinstance(event,h11.EndOfMessage):self.pending.append(('end',b''));break
            else:break
    async def drain(self):
        while self.pending:
            kind,data=self.pending.popleft()
            if kind=='headers':self.parent.conn.send_headers(self.stream,data);await self.parent.flush()
            elif kind=='data':await self.parent.data(self.stream,data)
            elif not self.ended:await self.parent.data(self.stream,b'',True);self.ended=True
    def close(self):pass
    async def wait_closed(self):
        if not self.ended and not self.parent.closed:
            try:await self.drain()
            except (h2.exceptions.H2Error,ConnectionError):pass
            if not self.ended:
                try:self.parent.conn.reset_stream(self.stream);await self.parent.flush()
                except (h2.exceptions.H2Error,ConnectionError):pass

async def serve(engine,reader,writer,client,authority):
    wire=H2Wire(reader,writer,False);streams={};tasks={};wire.conn.initiate_connection();await wire.flush()
    try:
        while data:=await reader.read(16384):
            for event in wire.conn.receive_data(data):
                stream=getattr(event,'stream_id',0)
                if isinstance(event,h2.events.RequestReceived):
                    headers=dict(event.headers);method=headers.get(b':method',b'GET');path=headers.get(b':path',b'/');host=headers.get(b':authority',authority.encode('ascii'))
                    expected=urllib.parse.urlsplit('https://'+authority);actual=urllib.parse.urlsplit('https://'+host.decode('ascii'))
                    if method==b'CONNECT' or actual.hostname!=expected.hostname or (actual.port or 443)!=(expected.port or 443):wire.conn.reset_stream(stream,error_code=7);continue
                    regular=[(k,v) for k,v in event.headers if not k.startswith(b':') and k.lower() not in HOP|{b'host',b'content-length',b'expect'}]
                    regular += [(b'host',host),(b'transfer-encoding',b'chunked')]
                    request=h11.Request(method=method,target=b'https://'+host+path,headers=regular)
                    encoder=h11.Connection(h11.CLIENT);raw=encoder.send(request)
                    qr=QueueReader(raw,lambda n,s=stream:wire.credit(s,n));streams[stream]=qr
                    adapter=ServerWriter(wire,stream,request,client,method);task=asyncio.create_task(engine.handle(qr,adapter));tasks[stream]=task
                    task.add_done_callback(lambda t,s=stream:(tasks.pop(s,None),streams.pop(s,None)))
                elif isinstance(event,h2.events.DataReceived):
                    if stream in streams and event.data:streams[stream].feed(('%x\r\n'%len(event.data)).encode()+event.data+b'\r\n',event.flow_controlled_length)
                    else:await wire.credit(stream,event.flow_controlled_length)
                elif isinstance(event,h2.events.StreamEnded):
                    if stream in streams:streams[stream].feed(b'0\r\n\r\n');streams[stream].end()
                elif isinstance(event,h2.events.StreamReset):
                    if stream in tasks:tasks[stream].cancel()
                elif isinstance(event,h2.events.WindowUpdated):wire.wake()
                elif isinstance(event,h2.events.ConnectionTerminated):return
            await wire.flush()
    finally:
        wire.closed=True;wire.wake()
        for task in list(tasks.values()):task.cancel()
        if tasks:await asyncio.gather(*list(tasks.values()),return_exceptions=True)

class ClientWriter:
    def __init__(self,wire,result):
        self.wire=wire;self.result=result;self.decoder=h11.Connection(h11.SERVER,max_incomplete_event_size=65536);self.pending=collections.deque();self.closed=False;self.method=b'GET'
    def get_extra_info(self,name,default=None):return 'HTTP/2' if name=='loglens_protocol' else self.wire.writer.get_extra_info(name,default)
    def write(self,data):
        self.decoder.receive_data(data)
        while True:
            event=self.decoder.next_event()
            if event is h11.NEED_DATA:break
            if isinstance(event,h11.Request):
                self.method=event.method;headers=dict(event.headers);path=event.target
                if path.startswith((b'http://',b'https://')):
                    p=urllib.parse.urlsplit(path.decode('ascii'));path=urllib.parse.urlunsplit(('', '',p.path or '/',p.query,'')).encode('ascii')
                hs=[(b':method',event.method),(b':scheme',b'https'),(b':authority',headers[b'host']),(b':path',path)]+[(k,v) for k,v in event.headers if k.lower() not in HOP|{b'host'}]
                self.pending.append(('headers',hs))
            elif isinstance(event,h11.Data):self.pending.append(('data',bytes(event.data)))
            elif isinstance(event,h11.EndOfMessage):self.pending.append(('end',b''));break
            else:break
    async def drain(self):
        while self.pending:
            kind,data=self.pending.popleft()
            if kind=='headers':self.wire.conn.send_headers(1,data);await self.wire.flush()
            else:await self.wire.data(1,data,kind=='end')
    def close(self):
        if self.closed:return
        self.closed=True;self.wire.closed=True;self.wire.wake();self.task.cancel();self.wire.writer.close()
    async def wait_closed(self):
        try:await self.wire.writer.wait_closed()
        except (OSError,ssl_error()):pass

def ssl_error():
    import ssl
    return ssl.SSLError

async def client(reader,writer):
    wire=H2Wire(reader,writer,True);result=QueueReader(ack=lambda n:wire.credit(1,n));adapter=ClientWriter(wire,result);wire.conn.initiate_connection();await wire.flush()
    async def pump():
        body_allowed=True
        try:
            while data:=await reader.read(16384):
                for event in wire.conn.receive_data(data):
                    if isinstance(event,(h2.events.ResponseReceived,h2.events.InformationalResponseReceived)):
                        hs=dict(event.headers);code=int(hs[b':status']);body_allowed=adapter.method!=b'HEAD' and code not in [204,304] and code>=200
                        headers=[(k,v) for k,v in event.headers if not k.startswith(b':') and k.lower() not in HOP|{b'content-length'}]
                        if code>=200 and body_allowed:headers.append((b'transfer-encoding',b'chunked'))
                        result.feed(b'HTTP/1.1 '+str(code).encode()+b' Response\r\n'+b''.join(k+b': '+v+b'\r\n' for k,v in headers)+b'\r\n')
                    elif isinstance(event,h2.events.DataReceived):
                        if body_allowed and event.data:result.feed(('%x\r\n'%len(event.data)).encode()+event.data+b'\r\n',event.flow_controlled_length)
                        else:await wire.credit(event.stream_id,event.flow_controlled_length)
                    elif isinstance(event,h2.events.StreamEnded):
                        if body_allowed:result.feed(b'0\r\n\r\n')
                        result.end();return
                    elif isinstance(event,(h2.events.StreamReset,h2.events.ConnectionTerminated)):result.end();return
                    elif isinstance(event,h2.events.WindowUpdated):wire.wake()
                await wire.flush()
        except (ConnectionError,h2.exceptions.H2Error):pass
        finally:result.end();wire.closed=True;wire.wake()
    adapter.task=asyncio.create_task(pump());return result,adapter
