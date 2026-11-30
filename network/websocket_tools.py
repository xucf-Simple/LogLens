"""RFC 6455 forwarding, bounded frame observation, and explicit WS/WSS client."""
import asyncio,base64,secrets,ssl,time,urllib.parse
from wsproto import WSConnection,ConnectionType
from wsproto.connection import Connection,ConnectionState
from wsproto.events import Request,AcceptConnection,RejectConnection,TextMessage,BytesMessage,Ping,Pong,CloseConnection

def publish(engine,ident,url,direction,event,source='客户端'):
    if isinstance(event,TextMessage):kind='文本';data=event.data;size=len(data.encode('utf8'));finished=event.message_finished
    elif isinstance(event,BytesMessage):kind='二进制 Base64';size=len(event.data);data=base64.b64encode(event.data[:3072]).decode();finished=event.message_finished
    elif isinstance(event,(Ping,Pong)):kind='Ping' if isinstance(event,Ping) else 'Pong';size=len(event.payload);data=base64.b64encode(event.payload).decode();finished=True
    elif isinstance(event,CloseConnection):kind='关闭';data=str(event.code)+' '+event.reason;size=0;finished=True
    else:return
    engine.event('websocket',frame=dict(connection=ident,time=time.time(),url=url,source=source,direction=direction,kind=kind,data=data[:8192],bytes=size,finished=finished,truncated=len(data)>8192 or kind=='二进制 Base64' and size>3072))

async def relay(engine,client_reader,client_writer,server_reader,server_writer,flow,server_initial=b'',client_initial=b''):
    async def pipe(reader,writer,direction,initial,observer):
        data=initial
        while True:
            if not data:data=await reader.read(16384)
            if not data:return
            observer.receive_data(data)
            for event in observer.events():publish(engine,flow['id'],flow['url'],direction,event,'代理')
            flow['uploadBytes' if direction=='发送' else 'downloadBytes']+=len(data)
            await engine.pace(data,writer,flow['url'],flow['client'],'upload' if direction=='发送' else 'download',flow['id']);data=b''
    tasks=[asyncio.create_task(pipe(client_reader,server_writer,'发送',client_initial,Connection(ConnectionType.SERVER))),asyncio.create_task(pipe(server_reader,client_writer,'接收',server_initial,Connection(ConnectionType.CLIENT)))]
    try:
        done,pending=await asyncio.wait(tasks,return_when=asyncio.FIRST_COMPLETED)
        for task in done:
            if task.exception():raise task.exception()
    finally:
        for task in tasks:task.cancel()
        await asyncio.gather(*tasks,return_exceptions=True)

async def control(engine,action,message):
    if not hasattr(engine,'websocket_clients'):engine.websocket_clients={}
    ident=message.get('connection','')
    if action!='wsConnect':
        client=engine.websocket_clients.get(ident)
        if not client:raise ValueError('WebSocket 连接已关闭')
        writer,connection,task,url=client
        if action=='wsClose':
            writer.write(connection.send(CloseConnection(code=1000,reason='LogLens 用户关闭')));await writer.drain();task.cancel();writer.close();return {'closed':True}
        text=str(message.get('text',''))
        if len(text.encode('utf8'))>1048576:raise ValueError('单次消息超过 1MiB')
        event=BytesMessage(data=base64.b64decode(text,validate=True)) if message.get('binary') else TextMessage(data=text)
        writer.write(connection.send(event));await writer.drain();publish(engine,ident,url,'发送',event);return {'sent':True}
    if len(engine.websocket_clients)>=8:raise ValueError('最多保留 8 条 WebSocket 客户端连接')
    url=message.get('url','');p=urllib.parse.urlsplit(url)
    if p.scheme not in ['ws','wss'] or not p.hostname or p.username or p.password:raise ValueError('请输入不含用户信息的 ws:// 或 wss:// 地址')
    context=ssl.create_default_context(cafile=message.get('ca') or None) if p.scheme=='wss' else None
    if context:
        context.set_alpn_protocols(['http/1.1'])
        if message.get('proxy') and engine.ca:context.load_verify_locations(cafile=str(engine.ca.cert_path))
    writer=None
    try:
        if message.get('proxy'):
            if not engine.server:raise ValueError('代理未启动')
            address='127.0.0.1' if engine.listen['host']=='0.0.0.0' else engine.listen['host'];reader,writer=await asyncio.open_connection(address,engine.listen['port'])
            if context:
                authority=p.netloc if p.port else p.netloc+':443';writer.write(('CONNECT '+authority+' HTTP/1.1\r\nHost: '+authority+'\r\n\r\n').encode());await writer.drain();head=await reader.readuntil(b'\r\n\r\n')
                if not head.startswith(b'HTTP/1.1 200'):raise ValueError('代理 CONNECT 失败')
                await writer.start_tls(context,server_hostname=p.hostname)
        else:reader,writer=await asyncio.open_connection(p.hostname,p.port or (443 if context else 80),ssl=context,server_hostname=p.hostname if context else None)
        connection=WSConnection(ConnectionType.CLIENT);path=urllib.parse.urlunsplit(('', '',p.path or '/',p.query,''))
        if message.get('proxy') and not context:path='http://'+p.netloc+path
        hs=[(str(k).encode('ascii'),str(v).encode('latin1')) for k,v in message.get('headers',[])]
        writer.write(connection.send(Request(host=p.netloc,target=path,extra_headers=hs,subprotocols=message.get('subprotocols',[]))));await writer.drain()
        while True:
            data=await asyncio.wait_for(reader.read(16384),15)
            if not data:raise ValueError('WebSocket 握手提前结束')
            connection.receive_data(data);events=list(connection.events())
            if any(isinstance(e,RejectConnection) for e in events):raise ValueError('服务器拒绝 WebSocket 握手')
            if any(isinstance(e,AcceptConnection) for e in events):break
        ident=secrets.token_hex(10)
        async def receive():
            task=asyncio.current_task();engine.connections.add(task)
            async def handle_events(events):
                for event in events:
                    publish(engine,ident,url,'接收',event)
                    if isinstance(event,Ping):writer.write(connection.send(event.response()));await writer.drain()
                    elif isinstance(event,CloseConnection):
                        if connection.state==ConnectionState.REMOTE_CLOSING:writer.write(connection.send(event.response()));await writer.drain()
                        return False
                return True
            try:
                if not await handle_events(events):return
                while data:=await reader.read(16384):
                    connection.receive_data(data)
                    if not await handle_events(connection.events()):return
            except asyncio.CancelledError:pass
            except Exception as error:engine.event('websocketState',connection=ident,state='error',error=str(error))
            finally:writer.close();engine.websocket_clients.pop(ident,None);engine.connections.discard(task);engine.event('websocketState',connection=ident,state='closed')
        task=asyncio.create_task(receive());engine.websocket_clients[ident]=(writer,connection,task,url);return {'connection':ident,'url':url,'connected':True}
    except BaseException:
        if writer:writer.close()
        raise
