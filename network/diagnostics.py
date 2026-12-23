"""Bounded connection diagnostics with host:port target and structured TLS failure reasons.
Never emits URL paths, query strings, headers, bodies, tokens or raw error payloads."""
import asyncio,collections,ipaddress,re,ssl,time,urllib.parse

_HOST_RE=re.compile(r'^[A-Za-z0-9._-]{1,100}(:[0-9]{1,5})?$')
_IPV6_RE=re.compile(r'^\[[0-9A-Fa-f:.]{2,64}\](:[0-9]{1,5})?$')
_CODE_RE=re.compile(r'^[A-Z0-9_]{2,64}$')

def sanitize_target(value):
    if not value:return ''
    raw=str(value).strip()
    if not raw:return ''
    # If a full URL is passed accidentally, extract only netloc (never path/query/userinfo)
    if '://' in raw:
        parsed=urllib.parse.urlsplit(raw)
        host=parsed.hostname or ''
        if not host:return ''
        if ':' in host and not host.startswith('['):host='['+host+']'
        raw=f'{host}:{parsed.port}' if parsed.port else host
    elif '/' in raw or '?' in raw or '@' in raw:
        return ''
    if _HOST_RE.match(raw) or _IPV6_RE.match(raw):return raw[:120]
    return ''

def classify_tls_error(error):
    if error is None:return 'other','UNKNOWN'
    if isinstance(error,(asyncio.TimeoutError,TimeoutError)):return 'timeout','TIMEOUT'
    if isinstance(error,(EOFError,asyncio.IncompleteReadError)):return 'eof','EOF'
    if isinstance(error,(ConnectionResetError,ConnectionAbortedError,BrokenPipeError)):return 'eof','CONNECTION_RESET'
    reason=str(getattr(error,'reason','') or '').upper()
    msg=str(error).upper()
    combined=reason+' '+msg
    alert=re.sub(r'[^A-Z0-9_]+','_',reason).strip('_')[:64] if reason else ''
    if any(k in combined for k in ('UNKNOWN_CA','CERTIFICATE_UNKNOWN','BAD_CERTIFICATE','UNTRUSTED','CERT_VERIF','CERT_REVOKED','CERTIFICATE_EXPIRED','ACCESS_DENIED')):
        return 'cert_rejected',alert or 'CERTIFICATE_UNKNOWN'
    if any(k in combined for k in ('UNEXPECTED_EOF','EOF_OCCURRED','EOF WHILE READING','CONNECTION RESET','BROKEN PIPE','CLOSED')):
        return 'eof',alert or 'EOF'
    if any(k in combined for k in ('TIMED OUT','TIMEOUT')):
        return 'timeout',alert or 'TIMEOUT'
    if any(k in combined for k in ('WRONG_VERSION','NO_SHARED_CIPHER','PROTOCOL_VERSION','UNSUPPORTED_PROTOCOL','INAPPROPRIATE_FALLBACK','HTTP_REQUEST','PLAINTEXT')):
        return 'protocol',alert or 'PROTOCOL_MISMATCH'
    if isinstance(error,ssl.SSLError):
        return 'other',alert or 'SSL_HANDSHAKE_ERROR'
    fallback=re.sub(r'[^A-Z0-9_]+','_',type(error).__name__.upper()).strip('_')[:48]
    return 'other',fallback or 'ERROR'

class Diagnostics:
    def __init__(self,engine):self.engine=engine;self.last=collections.OrderedDict()
    def emit(self,code,client='',**values):
        try:
            target=sanitize_target(values.get('target'))
            now=time.monotonic();key=(code,client,target);previous=self.last.get(key,0)
            if client and now-previous<1:return
            self.last[key]=now;self.last.move_to_end(key)
            while len(self.last)>128:self.last.popitem(last=False)
            event={'code':code,'time':time.time(),'run':getattr(self.engine,'diagnostic_run','')}
            if client:
                address=ipaddress.ip_address(client);event.update(client=str(address),loopback=address.is_loopback)
            if 'allowed' in values:
                allowed=[]
                for entry in str(values['allowed']).split(',')[:32]:
                    try:allowed.append(str(ipaddress.ip_address(entry.strip())))
                    except ValueError:pass
                event['allowed']=','.join(allowed)
            if 'host' in values:event['host']=str(ipaddress.ip_address(values['host']))
            if 'port' in values:event['port']=int(values['port'])
            if 'tls' in values:event['tls']=bool(values['tls'])
            if 'status' in values:event['status']=int(values['status'])
            if values.get('protocol') in ('HTTP/1.1','HTTP/2','TLS'):event['protocol']=values['protocol']
            if values.get('alpn') in ('h2','http/1.1'):event['alpn']=values['alpn']
            if target:event['target']=target
            if values.get('tlsReason') in ('cert_rejected','eof','timeout','protocol','other'):event['tlsReason']=values['tlsReason']
            tls_alert=str(values.get('tlsAlert','') or '').upper()
            if _CODE_RE.match(tls_alert):event['tlsAlert']=tls_alert
            self.engine.event('proxyDiagnostic',**event)
        except Exception:
            # A diagnostic sink must never interrupt proxy forwarding or rejection.
            pass
