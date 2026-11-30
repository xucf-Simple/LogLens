"""Bounded, metadata-only observations. Never emits URLs, headers, bodies or raw errors."""
import collections,ipaddress,time

class Diagnostics:
    def __init__(self,engine):self.engine=engine;self.last=collections.OrderedDict()
    def emit(self,code,client='',**values):
        try:
            now=time.monotonic();key=(code,client);previous=self.last.get(key,0)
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
            self.engine.event('proxyDiagnostic',**event)
        except Exception:
            # A diagnostic sink must never interrupt proxy forwarding or rejection.
            pass
