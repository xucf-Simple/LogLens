"""LogLens explicit HTTP/HTTPS debugging proxy and request client.

HTTP framing is delegated to h11. Payloads are streamed with bounded previews;
bandwidth budgets are shared between concurrent requests of the same client.
The JSON-lines control channel is stdin/stdout, never a public management port.
"""
from __future__ import annotations
import asyncio,base64,copy,datetime,fnmatch,gzip,hashlib,http,ipaddress,json,mimetypes,os,pathlib,re,secrets,shlex,ssl,sys,threading,time,urllib.parse
sys.path.insert(0,str(pathlib.Path(__file__).resolve().parent))
sys.path.insert(0,str(pathlib.Path(__file__).resolve().parent/'vendor'))
import h11
from cryptography import x509
from cryptography.hazmat.primitives import hashes,serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography.x509.oid import NameOID,ExtendedKeyUsageOID

PREVIEW=65536
BLOCK=16384
HOP={'connection','proxy-connection','keep-alive','transfer-encoding','te','trailer','upgrade','proxy-authorization','proxy-authenticate'}
SECRET={'authorization','proxy-authorization','cookie','set-cookie','x-api-key','api-key'}

def emit(kind,**data):
    print(json.dumps(dict(event=kind,**data),ensure_ascii=False),flush=True)

def pairs(headers):
    return [(k.decode('ascii'),v.decode('latin1')) for k,v in headers]

def clean(headers,host=None,close=True):
    connection=set()
    for k,v in headers:
        if k.lower()=='connection':connection.update(x.strip().lower() for x in v.split(','))
    out=[(k,v) for k,v in headers if k.lower() not in HOP|connection and (host is None or k.lower()!='host')]
    if host is not None:out.append(('Host',host))
    if close:out.append(('Connection','close'))
    return out

def header(headers,name,default=''):
    return next((v for k,v in headers if k.lower()==name.lower()),default)

def origin_key(parts):
    return (parts.scheme.lower(),parts.hostname.lower() if parts.hostname else '',parts.port or (443 if parts.scheme=='https' else 80))

def match_address(url,query=True):
    """Canonical authority only; do not decode paths, query values or escapes."""
    try:
        p=urllib.parse.urlsplit(url)
        if not p.hostname or p.username or p.password:return url
        host=p.hostname.lower();host='['+host+']' if ':' in host else host
        port=p.port
        if port and port!=(443 if p.scheme.lower()=='https' else 80):host+=':'+str(port)
        return urllib.parse.urlunsplit((p.scheme.lower(),host,p.path or '/',p.query if query else '', ''))
    except ValueError:return url

def redact(headers):
    return [(k,'<已隐藏>' if k.lower() in SECRET else v) for k,v in headers]

def public_url(url):
    try:
        p=urllib.parse.urlsplit(url)
        q=urllib.parse.parse_qsl(p.query,keep_blank_values=True)
        q=[(k,'<已隐藏>' if re.search(r'token|password|secret|api.?key|auth',k,re.I) else v) for k,v in q]
        host=p.netloc.split('@')[-1]
        return urllib.parse.urlunsplit((p.scheme,host,p.path,urllib.parse.urlencode(q),''))
    except Exception:return '<无效地址>'

def display_body(data,headers):
    raw=bytes(data)
    try:
        if header(headers,'content-encoding').lower()=='gzip':
            import zlib
            raw=zlib.decompressobj(16+zlib.MAX_WBITS).decompress(raw,PREVIEW)
        content=header(headers,'content-type').lower()
        if any(x in content for x in ['text/','json','xml','javascript','form-urlencoded']) or not content:
            charset=re.search(r'charset=([\w-]+)',content)
            return raw.decode(charset.group(1) if charset else 'utf-8',errors='replace')
    except Exception:pass
    return '[二进制或压缩内容，预览 Base64]\n'+base64.b64encode(raw[:4096]).decode()

def _restrict_private_file(path):
    try:
        if os.name=='nt':
            import getpass,subprocess
            user=os.environ.get('USERNAME') or getpass.getuser()
            if user:
                subprocess.run(['icacls',str(path),'/inheritance:r','/grant:r',f'{user}:(R,W)'],
                    stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL,timeout=5,
                    creationflags=getattr(subprocess,'CREATE_NO_WINDOW',0))
        else:
            os.chmod(path,0o600)
    except Exception:
        pass

class CertificateAuthority:
    def __init__(self,folder):
        self.folder=pathlib.Path(folder);self.folder.mkdir(parents=True,exist_ok=True)
        self.cert_path=self.folder/'loglens-ca.pem';key_path=self.folder/'loglens-ca-key.pem'
        if self.cert_path.exists() and key_path.exists():
            self.key=serialization.load_pem_private_key(key_path.read_bytes(),password=None)
            self.cert=x509.load_pem_x509_certificate(self.cert_path.read_bytes())
        else:
            self.key=rsa.generate_private_key(public_exponent=65537,key_size=2048)
            name=x509.Name([x509.NameAttribute(NameOID.COMMON_NAME,'LogLens Local Debug CA')])
            now=datetime.datetime.now(datetime.timezone.utc)
            self.cert=(x509.CertificateBuilder().subject_name(name).issuer_name(name).public_key(self.key.public_key()).serial_number(x509.random_serial_number()).not_valid_before(now-datetime.timedelta(days=1)).not_valid_after(now+datetime.timedelta(days=3650)).add_extension(x509.BasicConstraints(ca=True,path_length=0),critical=True).add_extension(x509.KeyUsage(digital_signature=True,key_encipherment=False,content_commitment=False,data_encipherment=False,key_agreement=False,key_cert_sign=True,crl_sign=True,encipher_only=None,decipher_only=None),critical=True).sign(self.key,hashes.SHA256()))
            key_path.write_bytes(self.key.private_bytes(serialization.Encoding.PEM,serialization.PrivateFormat.PKCS8,serialization.NoEncryption()))
            self.cert_path.write_bytes(self.cert.public_bytes(serialization.Encoding.PEM))
            _restrict_private_file(key_path)
        self.contexts={};self.context_lock=threading.RLock()
    def context(self,host):
        # Parallel first requests must not overwrite/remove the same temporary PEM.
        with self.context_lock:return self._context(host)
    def _context(self,host):
        host=host.strip('[]').lower()
        if host in self.contexts:return self.contexts[host]
        key=rsa.generate_private_key(public_exponent=65537,key_size=2048)
        try:san=x509.IPAddress(ipaddress.ip_address(host))
        except ValueError:san=x509.DNSName(host.encode('idna').decode('ascii'))
        now=datetime.datetime.now(datetime.timezone.utc)
        cert=(x509.CertificateBuilder()
            .subject_name(x509.Name([x509.NameAttribute(NameOID.COMMON_NAME,host[:64])]))
            .issuer_name(self.cert.subject).public_key(key.public_key()).serial_number(x509.random_serial_number())
            .not_valid_before(now-datetime.timedelta(days=1)).not_valid_after(now+datetime.timedelta(days=30))
            .add_extension(x509.SubjectAlternativeName([san]),False)
            .add_extension(x509.BasicConstraints(ca=False,path_length=None),True)
            .add_extension(x509.ExtendedKeyUsage([ExtendedKeyUsageOID.SERVER_AUTH]),False)
            .add_extension(x509.KeyUsage(digital_signature=True,key_encipherment=True,content_commitment=False,data_encipherment=False,key_agreement=False,key_cert_sign=False,crl_sign=False,encipher_only=None,decipher_only=None),True)
            .add_extension(x509.SubjectKeyIdentifier.from_public_key(key.public_key()),False)
            .add_extension(x509.AuthorityKeyIdentifier.from_issuer_public_key(self.key.public_key()),False)
            .sign(self.key,hashes.SHA256()))
        name=hashlib.sha256(host.encode()).hexdigest();leaf=self.folder/(name+'.pem')
        leaf.write_bytes(cert.public_bytes(serialization.Encoding.PEM)+key.private_bytes(serialization.Encoding.PEM,serialization.PrivateFormat.PKCS8,serialization.NoEncryption()))
        try:
            if os.name!='nt':
                try:os.chmod(leaf,0o600)
                except OSError:pass
            context=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER);context.minimum_version=ssl.TLSVersion.TLSv1_2;context.set_alpn_protocols(['h2','http/1.1']);context.load_cert_chain(leaf)
        finally:
            # SSLContext retains the key; do not leave hundreds of leaf private keys on disk.
            leaf.unlink(missing_ok=True)
        if len(self.contexts)>=128:self.contexts.pop(next(iter(self.contexts)))
        self.contexts[host]=context;return context
    def fingerprint(self):return self.cert.fingerprint(hashes.SHA256()).hex()

def validate_config(value):
    if not isinstance(value,dict):raise ValueError('网络配置必须是对象')
    value=copy.deepcopy(value);value.setdefault('rules',[]);value.setdefault('throttle',{})
    if len(value['rules'])>500:raise ValueError('规则数量超过 500')
    for rule in value['rules']:
        if rule.get('kind') not in ['local','remote']:raise ValueError('未知映射类型')
        pattern=rule.get('pattern','')
        if not isinstance(pattern,str) or len(pattern)>4096 or not pattern.startswith(('http://','https://')):raise ValueError('匹配地址必须包含 http:// 或 https://')
        if rule['kind']=='local':
            code=int(rule.get('status',200))
            if code<200 or code>599:raise ValueError('本地响应状态码须为 200–599')
        elif not str(rule.get('target','')).startswith(('http://','https://')):raise ValueError('远程目标必须是 HTTP / HTTPS 地址')
        for key,val in rule.get('headers',[]):
            if '\r' in key+val or '\n' in key+val:raise ValueError('响应头不能包含换行')
    points=value.setdefault('breakpoints',[])
    if len(points)>100:raise ValueError('断点最多 100 条')
    for point in points:
        if point.get('stage') not in ['request','response']:raise ValueError('断点阶段无效')
        if not str(point.get('pattern','')).startswith(('http://','https://')):raise ValueError('断点 URL 须包含协议')
    scenario=value.setdefault('scenario',{})
    if scenario.get('enabled'):
        if scenario.get('mode') not in ['response','timeout','disconnect','truncate']:raise ValueError('故障场景类型无效')
        if not str(scenario.get('pattern','')).startswith(('http://','https://')):raise ValueError('故障范围须是完整 URL')
        if not 1<=int(scenario.get('every',1))<=10000:raise ValueError('故障间隔须为 1–10000')
        if not 0<=int(scenario.get('delay',0))<=600000:raise ValueError('故障延迟须为 0–600000 ms')
        if not 200<=int(scenario.get('status',500))<=599:raise ValueError('故障响应状态码须为 200–599')
        if len(str(scenario.get('body','')).encode('utf8'))>1048576:raise ValueError('故障响应正文超过 1MiB')
    t=value['throttle']
    for key,maximum in [('download',10000000),('upload',10000000),('latency',60000),('jitter',30000)]:
        number=float(t.get(key,0))
        if not 0<=number<=maximum:raise ValueError('弱网参数范围无效：'+key)
        t[key]=number
    return value

def matches(rule,url,method,client):
    if not rule.get('enabled',True):return False
    if rule.get('client','*') not in ['', '*',client]:return False
    if rule.get('method','*').upper() not in ['*','全部',method.upper()]:return False
    query=rule.get('query',False);pattern=match_address(rule.get('pattern',''),query);url=match_address(url,query)
    return re.fullmatch(re.escape(pattern).replace(r'\*','.*'),url) is not None

def strip_json_comments(source):
    # Preserve strings, token boundaries and line/column offsets; never reserialize numbers.
    out=list(source);quoted=escaped=False;i=0
    while i<len(source):
        c=source[i]
        if quoted:
            if c=='"' and not escaped:quoted=False
            escaped=c=='\\' and not escaped;i+=1;continue
        if c=='"':quoted=True;escaped=False;i+=1;continue
        if c!='/' or i+1>=len(source) or source[i+1] not in '/*':i+=1;continue
        start=i;line=source[i+1]=='/';i+=2
        if line:
            while i<len(source) and source[i] not in '\r\n':i+=1
        else:
            end=source.find('*/',i)
            if end<0:raise ValueError('JSON 多行注释未闭合，缺少 */')
            i=end+2
        for at in range(start,i):
            if out[at] not in '\r\n':out[at]=' '
    return ''.join(out)

class Engine:
    def __init__(self,folder,events=emit):
        self.folder=pathlib.Path(folder);self.folder.mkdir(parents=True,exist_ok=True)
        from diagnostics import Diagnostics
        self.diagnostics=Diagnostics(self);self.diagnostic_run=''
        self.ca=None;self.server=None;self.listen={};self.events=events;self.tasks={};self.connections=set();self.config=validate_config({});self.config_version=0
        from lab import Lab
        self.lab=Lab(self)
        self.budgets={};self.throttle_changed=asyncio.Event();self.stopping=False;self.active_responses=set()
    def event(self,event,**values):self.events(event,**values)
    def configure(self,config):
        new=validate_config(config)
        if new['throttle']!=self.config['throttle']:
            self.throttle_changed.set();self.throttle_changed=asyncio.Event();self.budgets.clear()
        self.lab.configure(self.config,new);self.config=new;self.config_version+=1
    async def start(self,host='127.0.0.1',port=8899,tls=True,allowed=''):
        if self.server:raise ValueError('代理已经运行，请先停止')
        if not ipaddress.ip_address(host).is_loopback and not allowed.strip():raise ValueError('局域网监听需要指定允许的客户端 IP，多个地址使用逗号分隔')
        if tls and self.ca is None:self.ca=await asyncio.to_thread(CertificateAuthority,self.folder/'Certificates')
        self.listen=dict(host=host,port=int(port),tls=bool(tls),allowed=allowed)
        self.server=await asyncio.start_server(self.handle,host,int(port),limit=128*1024)
        self.listen['port']=self.server.sockets[0].getsockname()[1]
        self.recent_clients={};self.diagnostic_run=secrets.token_hex(8);self.diagnostics.last.clear()
        self.diagnostics.emit('PROXY_STARTED',host=host,port=self.listen['port'],tls=tls)
        return self.status()
    def status(self):return dict(running=self.server is not None,diagnosticRun=self.diagnostic_run,**self.listen,certificate=str(self.ca.cert_path) if self.ca else '',fingerprint=self.ca.fingerprint() if self.ca else '')
    async def stop(self):
        was_running=self.server is not None
        self.lab.cancel_pending()
        if self.server:self.server.close();await self.server.wait_closed();self.server=None
        for task in list(self.connections):task.cancel()
        if self.connections:await asyncio.gather(*list(self.connections),return_exceptions=True)
        self.budgets.clear()
        if was_running:self.diagnostics.emit('PROXY_STOPPED')
        return self.status()
    def throttle(self,url,client):
        t=self.config['throttle']
        p=urllib.parse.urlsplit(url)
        if not t.get('enabled') or t.get('client','*') not in ['', '*',client] or not fnmatch.fnmatchcase(p.hostname or '',t.get('host','*') or '*'):return {}
        return t
    async def pace(self,data,writer,url,client,direction,flow_id):
        position=0
        while position<len(data):
            t=self.throttle(url,client);rate=float(t.get(direction,0))*1000/8
            size=min(len(data)-position,min(BLOCK,max(512,int(rate/20))) if rate>0 else BLOCK)
            if rate>0:
                key=(client if t.get('shared',True) else flow_id,direction)
                now=time.monotonic();end=max(now,self.budgets.get(key,now))+size/rate;self.budgets[key]=end
                changed=self.throttle_changed
                try:
                    await asyncio.wait_for(changed.wait(),max(0,end-now))
                    continue # A changed/disabled preset cancels the old reservation immediately.
                except asyncio.TimeoutError:pass
            writer.write(data[position:position+size]);await writer.drain();position+=size
    async def delay(self,url,client):
        t=self.throttle(url,client)
        if t:
            import random
            seconds=max(0,t.get('latency',0)+random.uniform(-t.get('jitter',0),t.get('jitter',0)))/2000
            if seconds:
                try:await asyncio.wait_for(self.throttle_changed.wait(),seconds)
                except asyncio.TimeoutError:pass
    async def handle(self,reader,writer):
        from proxy import handle
        return await handle(self,reader,writer)
    async def tunnel(self,reader,writer,host,port,client,flow_id):
        upstream,up=await asyncio.wait_for(asyncio.open_connection(host,port),20);url='https://'+host+':'+str(port);started=time.monotonic()
        async def pipe(source,dest,direction):
            while data:=await source.read(BLOCK):await self.pace(data,dest,url,client,direction,flow_id)
        try:
            await self.delay(url,client);tasks=[asyncio.create_task(pipe(reader,up,'upload')),asyncio.create_task(pipe(upstream,writer,'download'))];done,pending=await asyncio.wait(tasks,return_when=asyncio.FIRST_COMPLETED)
            for t in pending:t.cancel()
            await asyncio.gather(*tasks,return_exceptions=True)
            self.event('flow',flow=dict(id=flow_id,time=time.time(),client=client,url=url,target=url,method='CONNECT',status=200,rule='加密隧道（未解密，映射不适用）',elapsedMs=round((time.monotonic()-started)*1000),requestHeaders=[],responseHeaders=[],requestBody='',responseBody='',uploadBytes=0,downloadBytes=0,requestId='',error=''))
        finally:up.close()

    async def request(self,request,request_id):
        response_path=self.folder/'Responses'/(secrets.token_hex(12)+'.bin');response_path.parent.mkdir(exist_ok=True)
        self.active_responses.add(response_path)
        try:return await self._request(request,request_id,response_path)
        except BaseException:
            try:response_path.unlink(missing_ok=True)
            except OSError:pass
            raise
        finally:self.active_responses.discard(response_path)
    async def _request(self,request,request_id,response_path):
        variables=request.get('variables',{})
        def substitute(text):
            def value(m):
                if m.group(1) not in variables:raise ValueError('未定义环境变量：'+m.group(1))
                return str(variables[m.group(1)])
            return re.sub(r'\{\{\s*([\w.-]+)\s*\}\}',value,str(text))
        url=substitute(request.get('url',''));method=request.get('method','GET').upper();headers=[(substitute(k),substitute(v)) for k,v in request.get('headers',[]) if k]
        query=request.get('queryPairs') or []
        if query:
            parts=urllib.parse.urlsplit(url)
            encoded=urllib.parse.urlencode([(substitute(k),substitute(v)) for k,v in query if k])
            url=urllib.parse.urlunsplit(parts._replace(query='&'.join(filter(None,(parts.query,encoded)))))
        source=str(request.get('body',''));file_path=request.get('file','');kind=request.get('bodyKind','raw')
        is_json=request.get('editorJson') is True and kind=='raw' and not file_path
        if is_json:source=strip_json_comments(source)
        if kind=='form':
            form_pairs=[]
            for line in source.splitlines():
                if not line.strip() or line.lstrip().startswith(('#','//')):continue
                key, separator, value=line.partition('=')
                if not separator or not key.strip():raise ValueError('表单参数须为 名称=值')
                form_pairs.append((substitute(key.strip()),substitute(value.strip())))
            raw=urllib.parse.urlencode(form_pairs)
        else:
            raw=substitute(source)
        if is_json and raw.strip():json.loads(raw)
        body=raw.encode('utf-8')
        if method in ['GET','HEAD']:body=b'';file_path=''
        prefix=suffix=b''
        if file_path:
            file_path=pathlib.Path(file_path)
            if not file_path.is_file():raise ValueError('请求文件不存在')
            if kind=='multipart':
                boundary='LogLens'+secrets.token_hex(12);name=file_path.name.replace('"','_').replace('\r','_').replace('\n','_')
                prefix=('Content-Disposition: form-data; name="file"; filename="'+name+'"\r\nContent-Type: application/octet-stream\r\n\r\n').encode('utf-8');prefix=('--'+boundary+'\r\n').encode()+prefix;suffix=('\r\n--'+boundary+'--\r\n').encode();headers=[(k,v) for k,v in headers if k.lower()!='content-type'];headers.append(('Content-Type','multipart/form-data; boundary='+boundary))
            length=file_path.stat().st_size+len(prefix)+len(suffix)
        else:length=len(body)
        visited=set();max_redirects=8 if request.get('redirect',True) else 0;history=[]
        # Trim generated completed files only; never delete active transfers.
        cached=[]
        for old in response_path.parent.glob('*.bin'):
            if not re.fullmatch(r'[0-9a-f]{24}\.bin',old.name) or old in self.active_responses:continue
            try:cached.append((old.stat().st_mtime,old.stat().st_size,old))
            except OSError:pass
        total=sum(size for _,size,_ in cached)
        for index,(modified,size,old) in enumerate(sorted(cached)):
            if modified<time.time()-86400 or len(cached)-index>100 or total>1024*1024*1024:
                try:old.unlink();total-=size
                except OSError:pass
        started=time.monotonic()
        for redirect in range(max_redirects+1):
            if url in visited:raise ValueError('重定向循环')
            visited.add(url);p=urllib.parse.urlsplit(url)
            if p.scheme not in ['http','https'] or not p.hostname or p.username or p.password:raise ValueError('请输入完整的 HTTP / HTTPS URL，不要在 URL 中放置用户信息')
            proxy=request.get('proxy',False)
            if proxy and not self.server:raise ValueError('代理未启动，请先启动代理或改用直连')
            context=None
            if p.scheme=='https':
                if proxy and self.listen.get('tls') and request.get('clientCertificate'):raise ValueError('mTLS 客户端证书请使用直连；HTTPS 解密代理不会把客户端私钥传给上游')
                context=ssl.create_default_context(cafile=request.get('ca') or None)
                if proxy and self.ca:context.load_verify_locations(cafile=str(self.ca.cert_path))
                context.set_alpn_protocols(['h2','http/1.1'])
                if request.get('clientCertificate'):context.load_cert_chain(request['clientCertificate'],request.get('clientKey') or None,password=request.get('clientKeyPassword') or '')
            writer=None
            try:
                if proxy:
                    address='127.0.0.1' if self.listen['host']=='0.0.0.0' else self.listen['host'];reader,writer=await asyncio.open_connection(address,self.listen['port'])
                    if context:
                        authority=('['+p.hostname+']' if ':' in p.hostname else p.hostname)+':'+str(p.port or 443);writer.write(('CONNECT '+authority+' HTTP/1.1\r\nHost: '+authority+'\r\n\r\n').encode());await writer.drain();reply=await reader.readuntil(b'\r\n\r\n')
                        if not reply.startswith(b'HTTP/1.1 200'):raise ValueError('代理拒绝 CONNECT')
                        await writer.start_tls(context,server_hostname=p.hostname)
                else:reader,writer=await asyncio.open_connection(p.hostname,p.port or (443 if context else 80),ssl=context,server_hostname=p.hostname if context else None)
                if context and writer.get_extra_info('ssl_object').selected_alpn_protocol()=='h2':
                    from h2transport import client as h2_client
                    reader,writer=await h2_client(reader,writer)
                protocol=writer.get_extra_info('loglens_protocol') or 'HTTP/1.1'
                conn=h11.Connection(h11.CLIENT,max_incomplete_event_size=65536);rh=clean(headers,p.netloc);rh=[(k,v) for k,v in rh if k.lower() not in ['content-length','expect']]
                if length or method in ['POST','PUT','PATCH']:rh.append(('Content-Length',str(length)))
                target=url if proxy and not context else urllib.parse.urlunsplit(('', '',p.path or '/',p.query,''))
                writer.write(conn.send(h11.Request(method=method,target=target,headers=rh)));await writer.drain()
                if file_path:
                    if prefix:writer.write(conn.send(h11.Data(data=prefix)))
                    with file_path.open('rb') as file:
                        while data:=await asyncio.to_thread(file.read,BLOCK):writer.write(conn.send(h11.Data(data=data)));await writer.drain()
                    if suffix:writer.write(conn.send(h11.Data(data=suffix)))
                elif body:writer.write(conn.send(h11.Data(data=body)))
                writer.write(conn.send(h11.EndOfMessage()));await writer.drain();preview=bytearray();total=0;status=0;response_headers=[]
                with response_path.open('wb') as file:
                    while True:
                        event=conn.next_event()
                        if event is h11.NEED_DATA:conn.receive_data(await reader.read(BLOCK));continue
                        if isinstance(event,h11.InformationalResponse):
                            if event.status_code==101:raise ValueError('接口客户端暂不支持 WebSocket 升级')
                            continue
                        if isinstance(event,h11.Response):status=event.status_code;response_headers=pairs(event.headers)
                        elif isinstance(event,h11.Data):
                            total+=len(event.data)
                            if total>512*1024*1024:raise ValueError('响应超过 512MiB，已停止接收')
                            file.write(event.data)
                            if len(preview)<PREVIEW:preview.extend(event.data[:PREVIEW-len(preview)])
                        elif isinstance(event,h11.EndOfMessage):break
                        else:raise ValueError('响应未完整结束')
                location=header(response_headers,'location')
                if status in [301,302,303,307,308] and location and redirect<max_redirects:
                    destination=urllib.parse.urljoin(url,location);history.append(dict(url=url,status=status,target=destination))
                    if origin_key(urllib.parse.urlsplit(destination))!=origin_key(p):headers=[(k,v) for k,v in headers if k.lower() not in ['authorization','cookie']]
                    if status==303 and method!='HEAD' or status in [301,302] and method=='POST':method='GET';body=b'';file_path='';length=0
                    url=destination;continue
                return dict(url=url,method=method,protocol=protocol,status=status,headers=response_headers,body=display_body(preview,response_headers),bytes=total,elapsedMs=round((time.monotonic()-started)*1000),bodyPath=str(response_path),previewLimit=PREVIEW,redirects=history,requestId=request_id)
            finally:
                if writer:writer.close()
        raise ValueError('重定向次数超过上限')

def import_curl(text):
    if len(text)>1048576:raise ValueError('cURL 内容超过 1MiB')
    args=shlex.split(text.replace('\\\n','').replace('^\n',''),posix=True)
    if not args or pathlib.PurePath(args.pop(0)).name.lower() not in ['curl','curl.exe']:raise ValueError('请输入以 curl 开头的命令')
    out=dict(method='GET',url='',headers=[],body='',bodyKind='raw');explicit=False;i=0
    while i<len(args):
        a=args[i];i+=1
        if a in ['-X','--request','-H','--header','-d','--data','--data-raw','--data-binary','--url','-u','--user','-F','--form']:
            if i>=len(args):raise ValueError('cURL 参数缺少值：'+a)
            v=args[i];i+=1
            if a in ['-X','--request']:out['method']=v.upper();explicit=True
            elif a in ['-H','--header']:
                if ':' not in v:raise ValueError('请求头缺少冒号')
                k,val=v.split(':',1);out['headers'].append([k.strip(),val.strip()])
            elif a in ['--url']:out['url']=v
            elif a in ['-u','--user']:out['headers'].append(['Authorization','Basic '+base64.b64encode(v.encode()).decode()])
            elif a in ['-F','--form']:
                if not v.startswith('file=@'):raise ValueError('首版 cURL multipart 仅支持 file=@文件路径')
                out['file']=v[6:];out['bodyKind']='multipart'
                if not explicit:out['method']='POST'
            else:
                if v.startswith('@') and a!='--data-raw':out['file']=v[1:];out['bodyKind']='file'
                else:out['body']=v
                if not explicit:out['method']='POST'
        elif a in ['-L','--location']:out['redirect']=True
        elif a in ['--compressed','-s','--silent','-S','--show-error']:pass
        elif a.startswith(('http://','https://')):out['url']=a
        else:raise ValueError('不支持的 cURL 参数（未执行命令）：'+a)
    if not out['url']:raise ValueError('cURL 缺少 URL')
    return out

async def run_control(folder):
    engine=Engine(folder);commands={};stopping=asyncio.Event()
    async def dispatch(message):
        ident=str(message.get('id',''));action=message.get('action')
        try:
            if action=='start':value=await engine.start(message.get('host','127.0.0.1'),message.get('port',8899),message.get('tls',True),message.get('allowed',''))
            elif action=='stop':value=await engine.stop()
            elif action=='configure':engine.configure(message.get('config',{}));value={'version':engine.config_version}
            elif action=='status':value=engine.status()
            elif action=='request':value=await asyncio.wait_for(engine.request(message.get('request',{}),ident),max(1,min(600,float(message.get('timeout',30)))))
            elif action=='cancel':
                task=commands.get(str(message.get('target')))
                if task:task.cancel()
                value={'cancelled':task is not None}
            elif action=='compare':
                from lab import compare
                value=compare(message.get('left',{}),message.get('right',{}),message.get('ignore',[]))
            elif action=='resolveBreakpoint':value=engine.lab.resolve(message.get('target',''),message.get('decision',{}))
            elif action=='batch':value=await engine.lab.batch(message.get('config',{}),ident)
            elif action=='probe':value={'running':engine.server is not None,'certificate':bool(engine.ca),'recentClients':getattr(engine,'recent_clients',{})}
            elif action in ['wsConnect','wsSend','wsClose']:
                from websocket_tools import control
                value=await asyncio.wait_for(control(engine,action,message),20)
            elif action=='importCurl':value=import_curl(message.get('text',''))
            elif action=='shutdown':await engine.stop();value={};stopping.set()
            else:raise ValueError('未知网络命令：'+str(action))
            emit('reply',id=ident,ok=True,result=value)
        except asyncio.CancelledError:emit('reply',id=ident,ok=False,error='请求已取消')
        except Exception as error:emit('reply',id=ident,ok=False,error=str(error) or type(error).__name__)
        finally:commands.pop(ident,None)
    while not stopping.is_set():
        line=await asyncio.to_thread(sys.stdin.readline)
        if not line:break
        try:
            if len(line)>4*1024*1024:raise ValueError('控制消息过大')
            message=json.loads(line);ident=str(message.get('id',''))
            if ident in commands:raise ValueError('重复控制编号')
            task=asyncio.create_task(dispatch(message));commands[ident]=task
            if message.get('action')=='shutdown':await task;break
        except Exception as error:emit('reply',id='',ok=False,error=str(error))
    await engine.stop()
    for task in list(commands.values()):task.cancel()
    if commands:await asyncio.gather(*list(commands.values()),return_exceptions=True)

if __name__=='__main__':
    import argparse
    parser=argparse.ArgumentParser();parser.add_argument('--state',required=True);args=parser.parse_args()
    if hasattr(sys.stdout,'reconfigure'):sys.stdout.reconfigure(encoding='utf-8',errors='replace');sys.stderr.reconfigure(encoding='utf-8',errors='replace');sys.stdin.reconfigure(encoding='utf-8')
    asyncio.run(run_control(args.state))
