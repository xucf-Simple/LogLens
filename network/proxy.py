"""Shared streamed exchange pipeline for HTTP/1.1 and HTTP/2 clients."""
import asyncio,base64,copy,contextlib,json,mimetypes,pathlib,secrets,ssl,time,urllib.parse
import engine as c
from lab import LIMIT

class AbortExchange(Exception):pass

def track_client(engine,client,https,protocol,tls_verified=False):
    engine.recent_clients=getattr(engine,'recent_clients',{});old=engine.recent_clients.get(client,{})
    engine.recent_clients[client]={'time':time.time(),'https':https or old.get('https',False),'protocol':protocol,'tlsVerified':tls_verified or old.get('tlsVerified',False)}

async def single(data):
    for i in range(0,len(data),c.BLOCK):yield data[i:i+c.BLOCK]

async def prefix_then(prefix,remaining):
    async for data in single(prefix):yield data
    async for data in remaining:yield data

async def bounded_body(chunks):
    content=bytearray()
    async for data in chunks:
        content.extend(data)
        if len(content)>LIMIT:return bytes(content),False
    return bytes(content),True

def edited_body(decision):
    if decision.get('format')=='Base64':return base64.b64decode(decision.get('body',''),validate=True)
    return str(decision.get('body','')).encode('utf8')

def body_headers(headers,body,keep_encoding=False):
    remove={'content-length','transfer-encoding','connection','expect'}
    if not keep_encoding:remove.add('content-encoding')
    return [(k,v) for k,v in headers if k.lower() not in remove]+[('Content-Length',str(len(body)))]

@contextlib.asynccontextmanager
async def source(engine,flow,headers,chunks,local,remote,scenario):
    url=flow['url'];method=flow['method'];client=flow['client'];p=urllib.parse.urlsplit(url);up=None
    preview=bytearray()
    async def observed():
        async for data in chunks:
            flow['uploadBytes']+=len(data)
            if len(preview)<c.PREVIEW:preview.extend(data[:c.PREVIEW-len(preview)])
            yield data
        flow['requestBody']=c.display_body(preview,headers)
    upload=observed();local_path=None
    if local:
        candidate=pathlib.Path(local.get('file',''))
        if candidate.is_dir():
            base=candidate.resolve();pattern=c.match_address(local['pattern'],False);suffix=p.path.lstrip('/')
            if pattern.endswith('*') and pattern.count('*')==1:suffix=c.match_address(url,False)[len(pattern)-1:]
            candidate=(base/urllib.parse.unquote(suffix).lstrip('/')).resolve()
            if not candidate.is_relative_to(base):raise ValueError('目录映射禁止访问选定目录之外的文件')
        if candidate.is_file():local_path=candidate;flow.update(rule=local.get('name','本地映射'),target=str(candidate))
        elif local.get('missing')=='error':raise ValueError('本地响应文件不存在：'+str(candidate))
        else:flow['rule']='本地文件缺失，已回源'
    try:
        if local_path or scenario.get('mode')=='response':
            class Sink:
                def write(self,data):pass
                async def drain(self):pass
            async for data in upload:await engine.pace(data,Sink(),url,client,'upload',flow['id'])
            if scenario.get('mode')=='response':
                body=str(scenario.get('body','')).encode('utf8');code=int(scenario.get('status',500));rh=[('Content-Type',scenario.get('contentType','application/json; charset=utf-8')),('Content-Length',str(len(body)))];response=single(body);flow['rule']='故障场景：自定义响应'
            else:
                code=int(local.get('status',200));rh=[(k,v) for k,v in local.get('headers',[]) if k.lower() not in ['content-length','transfer-encoding','connection']]
                if not c.header(rh,'content-type'):rh.append(('Content-Type',local.get('contentType') or mimetypes.guess_type(local_path)[0] or 'application/octet-stream'))
                if code not in [204,304]:rh.append(('Content-Length',str(local_path.stat().st_size)))
                async def file_chunks():
                    with local_path.open('rb') as file:
                        while data:=await asyncio.to_thread(file.read,c.BLOCK):yield data
                response=file_chunks()
            if method=='HEAD' or code in [204,304]:response=single(b'')
            yield dict(status=code,headers=rh,chunks=response);return
        destination=url
        if remote:
            pattern=c.match_address(remote['pattern'],remote.get('query',False));destination=remote['target']
            if pattern.count('*')==1 and pattern.endswith('*') and '*' in destination:destination=destination.replace('*',c.match_address(url,remote.get('query',False))[len(pattern)-1:])
            if remote.get('preserveQuery',True) and p.query and not urllib.parse.urlsplit(destination).query:destination+='?'+p.query
            flow.update(target=destination,rule=('本地文件缺失 → ' if local else '')+remote.get('name','远程映射'))
        dp=urllib.parse.urlsplit(destination)
        if dp.scheme not in ['http','https'] or not dp.hostname or dp.username or dp.password:raise ValueError('远程目标无效')
        websocket=c.header(headers,'upgrade').lower()=='websocket'
        rh=c.clean(headers,dp.netloc);rh=[(k,v) for k,v in rh if k.lower()!='expect']
        if websocket:
            rh=[(k,v) for k,v in rh if k.lower()!='sec-websocket-extensions'];rh += [('Connection','Upgrade'),('Upgrade','websocket')]
            rh=[(k,v) for k,v in rh if not(k.lower()=='connection' and v=='close')]
        if c.origin_key(dp)!=c.origin_key(p) and remote and not remote.get('credentials',False):rh=[(k,v) for k,v in rh if k.lower() not in ['authorization','cookie']]
        if not c.header(rh,'content-length') and (c.header(headers,'transfer-encoding') or method in ['POST','PUT','PATCH']):rh.append(('Transfer-Encoding','chunked'))
        context=ssl.create_default_context(cafile=engine.config.get('upstreamCA') or None) if dp.scheme=='https' else None
        if context:context.set_alpn_protocols(['http/1.1'] if websocket else ['h2','http/1.1'])
        reader,up=await asyncio.wait_for(asyncio.open_connection(dp.hostname,dp.port or (443 if context else 80),ssl=context,server_hostname=dp.hostname if context else None),20)
        if context and up.get_extra_info('ssl_object').selected_alpn_protocol()=='h2':
            from h2transport import client as h2_client
            reader,up=await h2_client(reader,up)
        flow['upstreamProtocol']=up.get_extra_info('loglens_protocol') or 'HTTP/1.1'
        uc=c.h11.Connection(c.h11.CLIENT,max_incomplete_event_size=65536);origin=urllib.parse.urlunsplit(('', '',dp.path or '/',dp.query,''));up.write(uc.send(c.h11.Request(method=method,target=origin,headers=rh)));await up.drain()
        async for data in upload:await engine.pace(uc.send(c.h11.Data(data=data)),up,url,client,'upload',flow['id'])
        up.write(uc.send(c.h11.EndOfMessage()));await up.drain()
        while True:
            event=uc.next_event()
            if event is c.h11.NEED_DATA:uc.receive_data(await asyncio.wait_for(reader.read(c.BLOCK),60));continue
            if isinstance(event,c.h11.InformationalResponse):
                if event.status_code==101:
                    yield dict(status=101,headers=c.pairs(event.headers),reader=reader,writer=up,initial=uc.trailing_data[0]);return
                continue
            if isinstance(event,c.h11.Response):break
            raise ValueError('上游未返回有效响应头')
        async def response_chunks():
            while True:
                event=uc.next_event()
                if event is c.h11.NEED_DATA:uc.receive_data(await asyncio.wait_for(reader.read(c.BLOCK),60));continue
                if isinstance(event,c.h11.Data):yield bytes(event.data)
                elif isinstance(event,c.h11.EndOfMessage):return
                else:raise ValueError('上游响应未完整返回')
        yield dict(status=event.status_code,headers=c.clean(c.pairs(event.headers)),chunks=response_chunks())
    finally:
        if up:up.close()

async def guide(engine,conn,writer,path,method):
    path=urllib.parse.urlsplit(path).path
    if path=='/ca.crt' and engine.ca:content=engine.ca.cert.public_bytes(c.serialization.Encoding.DER);kind='application/x-x509-ca-cert'
    elif path=='/':
        content=('<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>LogLens 连接引导</title><h1>日志镜 · LogLens</h1><p>已连通此电脑的代理监听。此页面不会自动安装证书。</p><p><a href="/ca.crt">下载本机公开调试 CA 证书</a></p><p>iPhone：设置 → 通用 → VPN与设备管理，安装描述文件；然后在通用 → 关于本机 → 证书信任设置中开启完全信任。返回浏览器，通过已配置的 Wi-Fi 代理访问你自己的 HTTPS 测试网站，再回到 LogLens 查看是否有 HTTPS 记录。</p><p>Android 自有测试 App 需信任调试 CA。证书固定的 App 不能保证接入。</p><p>证书 SHA-256：'+(engine.ca.fingerprint() if engine.ca else '尚未生成，请启用 HTTPS 解密')+'</p><p>退出调试后恢复 Wi-Fi 代理设置。</p>').encode('utf8');kind='text/html; charset=utf-8'
    else:raise ValueError('引导地址为 /，公开证书下载为 /ca.crt')
    writer.write(conn.send(c.h11.Response(status_code=200,headers=[('Content-Type',kind),('Content-Length',str(len(content))),('Connection','close')])));
    if method!='HEAD':writer.write(conn.send(c.h11.Data(data=content)))
    writer.write(conn.send(c.h11.EndOfMessage()));await writer.drain()

async def handle(engine,reader,writer):
    task=asyncio.current_task();engine.connections.add(task);client=writer.get_extra_info('peername')[0];flow=None;sent=False;started=time.monotonic();url='';target='';stage='headers';stream=writer.get_extra_info('loglens_protocol')=='HTTP/2'
    if not stream:engine.diagnostics.emit('CLIENT_CONNECTED',client)
    try:
        import ipaddress
        if not ipaddress.ip_address(client).is_loopback and client not in [x.strip() for x in engine.listen.get('allowed','').split(',')]:
            engine.diagnostics.emit('CLIENT_REJECTED',client,allowed=engine.listen.get('allowed',''))
            writer.write(b'HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n');await writer.drain();return
        if not stream:engine.diagnostics.emit('CLIENT_ALLOWED',client)
        raw=await asyncio.wait_for(reader.readuntil(b'\r\n\r\n'),30)
        if len(raw)>65536:raise ValueError('请求头超过 64KB')
        https=False
        if raw.startswith(b'CONNECT '):
            target=raw.split(b' ',2)[1].decode('ascii');authority=urllib.parse.urlsplit('//'+target)
            if not authority.hostname or not authority.port or authority.username or authority.password:raise ValueError('CONNECT 目标无效')
            stage='certificate'
            context=await asyncio.to_thread(engine.ca.context,authority.hostname) if engine.listen.get('tls') else None
            writer.write(b'HTTP/1.1 200 Connection established\r\n\r\n');await writer.drain();sent=True
            if not context:
                stage='upstream';engine.diagnostics.emit('TUNNEL_STARTED',client,target=target)
                await engine.tunnel(reader,writer,authority.hostname,authority.port,client,secrets.token_hex(8));return
            stage='client_tls';engine.diagnostics.emit('CLIENT_TLS_STARTED',client,target=target)
            await asyncio.wait_for(writer.start_tls(context,ssl_handshake_timeout=15),20)
            alpn=writer.get_extra_info('ssl_object').selected_alpn_protocol() or 'http/1.1'
            engine.diagnostics.emit('CLIENT_TLS_OK',client,protocol='TLS',target=target,alpn=alpn);stage='headers'
            if alpn=='h2':
                from h2transport import serve
                track_client(engine,client,True,'HTTP/2',tls_verified=True)
                await serve(engine,reader,writer,client,target);return
            raw=await asyncio.wait_for(reader.readuntil(b'\r\n\r\n'),30);https=True;sent=False
        conn=c.h11.Connection(c.h11.SERVER,max_incomplete_event_size=65536);conn.receive_data(raw);request=conn.next_event()
        if not isinstance(request,c.h11.Request):raise ValueError('不是有效 HTTP 请求')
        method=request.method.decode('ascii');path=request.target.decode('ascii');headers=c.pairs(request.headers);url=c.match_address('https://'+target+path) if https else path
        diag_target=target or urllib.parse.urlsplit(url).netloc or c.header(headers,'host')
        track_client(engine,client,https or url.startswith('https://'),writer.get_extra_info('loglens_protocol') or 'HTTP/1.1',tls_verified=https)
        engine.diagnostics.emit('HTTP_REQUEST',client,protocol=writer.get_extra_info('loglens_protocol') or 'HTTP/1.1',target=diag_target)
        if not https and (path.startswith('/') or urllib.parse.urlsplit(path).hostname=='loglens.local'):
            await guide(engine,conn,writer,path,method)
            engine.diagnostics.emit('CERTIFICATE_SERVED' if urllib.parse.urlsplit(path).path=='/ca.crt' else 'GUIDE_SERVED',client);return
        p=urllib.parse.urlsplit(url)
        if p.scheme not in ['http','https'] or not p.hostname or p.username or p.password:raise ValueError('代理仅接受不含用户信息的 HTTP / HTTPS URL')
        flow=dict(id=secrets.token_hex(8),time=time.time(),client=client,method=method,url=url,originalURL=url,target=url,status=0,rule='',ruleVersion=engine.config_version,requestHeaders=headers,responseHeaders=[],requestBody='',responseBody='',uploadBytes=0,downloadBytes=0,requestId=c.header(headers,'x-request-id') or c.header(headers,'traceparent'),error='',protocol=writer.get_extra_info('loglens_protocol') or 'HTTP/1.1')
        rules=copy.deepcopy(engine.config['rules'])
        if c.header(headers,'expect').lower()=='100-continue':writer.write(conn.send(c.h11.InformationalResponse(status_code=100,headers=[])));await writer.drain()
        async def raw_chunks():
            while True:
                event=conn.next_event()
                if event is c.h11.NEED_DATA:
                    data=await asyncio.wait_for(reader.read(c.BLOCK),60);conn.receive_data(data)
                    if not data and conn.their_state is not c.h11.DONE:raise ValueError('请求正文提前结束')
                elif isinstance(event,c.h11.Data):yield bytes(event.data)
                elif isinstance(event,c.h11.EndOfMessage):return
                else:raise ValueError('请求正文协议状态无效')
        chunks=raw_chunks();rule=engine.lab.matching_breakpoint('request',url,method,client)
        if rule:
            body,complete=await bounded_body(chunks)
            if complete:
                decision=await engine.lab.pause(rule,'request',flow,headers,body)
                if decision.get('action')=='reject':raise AbortExchange('用户拒绝了请求断点')
                if decision.get('action')=='replace':
                    url=decision.get('url') or url;flow.update(url=url,target=url);headers=decision.get('headers',headers);body=edited_body(decision);headers=body_headers(headers,body,decision.get('format')=='Base64');flow['requestHeaders']=headers;flow['breakpointEdited']=True
                chunks=single(body)
            else:flow['note']='请求正文超过 1MiB，断点自动跳过';chunks=prefix_then(body,chunks)
        local=next((r for r in rules if r['kind']=='local' and c.matches(r,url,method,client)),None);remote=next((r for r in rules if r['kind']=='remote' and c.matches(r,url,method,client)),None)
        scenario=engine.lab.scenario(url,method,client)
        if scenario:
            flow['scenario']=scenario.get('name',scenario['mode'])
            if scenario['mode']=='timeout':await engine.lab.scenario_delay(scenario)
            if scenario['mode']=='disconnect':raise AbortExchange('模拟连接中断')
        await engine.delay(url,client)
        stage='upstream'
        async with source(engine,flow,headers,chunks,local,remote,scenario) as response:
            code=response['status'];rh=response['headers'];flow.update(status=code,responseHeaders=rh)
            if code==101:
                if writer.get_extra_info('loglens_protocol')=='HTTP/2':raise ValueError('WebSocket Upgrade 需要 HTTP/1.1')
                import hashlib
                expected=base64.b64encode(hashlib.sha1((c.header(headers,'sec-websocket-key')+'258EAFA5-E914-47DA-95CA-C5AB0DC85B11').encode('ascii')).digest()).decode('ascii')
                if c.header(rh,'sec-websocket-accept')!=expected:raise ValueError('WebSocket 握手 Accept 校验失败')
                writer.write(conn.send(c.h11.InformationalResponse(status_code=101,headers=rh)));await writer.drain();sent=True;flow.update(active=True,elapsedMs=round((time.monotonic()-started)*1000));engine.event('flow',flow=dict(flow))
                from websocket_tools import relay
                await relay(engine,reader,writer,response['reader'],response['writer'],flow,response['initial'],conn.trailing_data[0]);return
            response_chunks=response['chunks'];rule=engine.lab.matching_breakpoint('response',url,method,client)
            if rule:
                body,complete=await bounded_body(response_chunks)
                if complete:
                    decision=await engine.lab.pause(rule,'response',flow,rh,body,code)
                    if decision.get('action')=='reject':raise AbortExchange('用户拒绝了响应断点')
                    if decision.get('action')=='replace':code=int(decision.get('status',code));rh=body_headers(decision.get('headers',rh),edited_body(decision),decision.get('format')=='Base64');body=edited_body(decision);flow['breakpointEdited']=True
                    response_chunks=single(body)
                else:flow['note']='响应正文超过 1MiB，断点自动跳过';response_chunks=prefix_then(body,response_chunks)
            rh=c.clean(rh)
            if not c.header(rh,'content-length') and method!='HEAD' and code not in [204,304]:rh.append(('Transfer-Encoding','chunked'))
            if code in [204,304]:rh=[(k,v) for k,v in rh if k.lower() not in ['transfer-encoding','content-length']]
            await engine.delay(url,client);writer.write(conn.send(c.h11.Response(status_code=code,headers=rh)));await writer.drain();sent=True;flow.update(status=code,responseHeaders=rh);preview=bytearray()
            if method!='HEAD' and code not in [204,304]:
                async for data in response_chunks:
                    if scenario.get('mode')=='truncate':data=data[:max(0,int(scenario.get('afterBytes',1024))-flow['downloadBytes'])]
                    flow['downloadBytes']+=len(data)
                    if len(preview)<c.PREVIEW:preview.extend(data[:c.PREVIEW-len(preview)])
                    if data:await engine.pace(conn.send(c.h11.Data(data=data)),writer,url,client,'download',flow['id'])
                    if scenario.get('mode')=='truncate' and flow['downloadBytes']>=int(scenario.get('afterBytes',1024)):raise AbortExchange('模拟响应中途断开')
            writer.write(conn.send(c.h11.EndOfMessage()));await writer.drain();flow['responseBody']=c.display_body(preview,rh)
        if not flow['requestId']:flow['requestId']=c.header(flow['responseHeaders'],'x-request-id') or c.header(flow['responseHeaders'],'traceparent')
        if not flow['requestId']:
            for key in ['requestBody','responseBody']:
                try:
                    data=json.loads(flow[key])
                    if isinstance(data,dict):flow['requestId']=str(data.get('request_id') or data.get('trace_id') or '')
                    if flow['requestId']:break
                except Exception:pass
    except asyncio.CancelledError:
        if flow:flow['error']='代理已停止或请求已取消'
        raise
    except AbortExchange as error:
        engine.diagnostics.emit('RULE_INTERRUPTED',client)
        if flow:flow['error']=str(error)
    except Exception as error:
        from diagnostics import classify_tls_error
        code={'client_tls':'CLIENT_TLS_FAILED','certificate':'CERTIFICATE_FAILED','upstream':'UPSTREAM_FAILED'}.get(stage,'REQUEST_FAILED')
        extra={'target':target or (urllib.parse.urlsplit(url).netloc if url else '')}
        if code in ('CLIENT_TLS_FAILED','UPSTREAM_FAILED','REQUEST_FAILED'):
            tls_reason,tls_alert=classify_tls_error(error)
            extra.update(tlsReason=tls_reason,tlsAlert=tls_alert)
        engine.diagnostics.emit(code,client,**extra)
        if flow:flow['error']=str(error)
        else:flow=dict(id=secrets.token_hex(8),time=time.time(),client=client,url=url or target,target='',method='CONNECT',status=0,rule='',error=str(error),requestHeaders=[],responseHeaders=[],requestBody='',responseBody='',uploadBytes=0,downloadBytes=0,requestId='')
        if not sent:
            message=('LogLens 代理失败：'+str(error)).encode('utf8')
            try:writer.write(b'HTTP/1.1 502 Bad Gateway\r\nContent-Type: text/plain; charset=utf-8\r\nConnection: close\r\nContent-Length: '+str(len(message)).encode()+b'\r\n\r\n'+message);await writer.drain()
            except Exception:pass
    finally:
        if flow and not flow.get('error') and flow.get('status'):
            resp_target=target or urllib.parse.urlsplit(str(flow.get('url',''))).netloc
            engine.diagnostics.emit('HTTP_RESPONSE',client,status=flow['status'],target=resp_target)
        if flow:flow['elapsedMs']=round((time.monotonic()-started)*1000);flow['previewLimit']=c.PREVIEW;flow['active']=False;engine.event('flow',flow=flow)
        writer.close()
        try:await writer.wait_closed()
        except Exception:pass
        engine.connections.discard(task)
