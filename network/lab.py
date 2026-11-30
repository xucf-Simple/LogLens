"""Deterministic debugging operations, with no shell or script evaluation."""
import asyncio,base64,copy,fnmatch,json,pathlib,secrets,time,urllib.parse

LIMIT=1024*1024
def json_path(value,path):
    path=str(path).removeprefix('$.').replace('[','.').replace(']','')
    for part in path.split('.'):
        if not part or part=='$':continue
        if isinstance(value,list):value=value[int(part)]
        elif isinstance(value,dict):value=value[part]
        else:raise KeyError(path)
    return value

def compare(left,right,ignore=()):
    changes=[]
    def visit(a,b,path,depth=0):
        if len(changes)>=2000 or depth>64:return
        if any(fnmatch.fnmatchcase(path,x.strip()) for x in ignore if x.strip()):return
        if type(a)!=type(b):changes.append(dict(path=path,kind='类型变化',before=a,after=b));return
        if isinstance(a,dict):
            for k in sorted(a.keys()|b.keys()):
                at=path+'.'+str(k)
                if any(fnmatch.fnmatchcase(at,x.strip()) for x in ignore if x.strip()):continue
                if k not in a:changes.append(dict(path=at,kind='新增',after=b[k]))
                elif k not in b:changes.append(dict(path=at,kind='缺失',before=a[k]))
                else:visit(a[k],b[k],at,depth+1)
                if len(changes)>=2000:break
        elif isinstance(a,list):
            for i in range(max(len(a),len(b))):
                at=path+'.'+str(i)
                if i>=len(a):changes.append(dict(path=at,kind='新增',after=b[i]))
                elif i>=len(b):changes.append(dict(path=at,kind='缺失',before=a[i]))
                else:visit(a[i],b[i],at,depth+1)
                if len(changes)>=2000:break
        elif a!=b:changes.append(dict(path=path,kind='值变化',before=a,after=b))
    def body(v):
        text=str(v.get('body',v.get('responseBody','')))
        if len(text)>LIMIT:raise ValueError('对比正文超过 1MiB，请选择较小的内容')
        try:return json.loads(text),'JSON'
        except (ValueError,TypeError):return text,'文本'
    a,ak=body(left);b,bk=body(right);visit(a,b,'$')
    return dict(kind=ak+' / '+bk,changes=changes,truncated=len(changes)>=2000,statusBefore=left.get('status'),statusAfter=right.get('status'),elapsedBefore=left.get('elapsedMs'),elapsedAfter=right.get('elapsedMs'))

def assertions(result,lines):
    out=[];document=None
    for line in lines:
        line=line.strip()
        if not line or line.startswith('#'):continue
        try:
            if line.startswith('status='):actual=result['status'];expected=int(line[7:]);ok=actual==expected
            elif line.startswith('duration<='):actual=result['elapsedMs'];expected=float(line[10:]);ok=actual<=expected
            elif line.startswith('exists:'):
                if document is None:document=json.loads(result['body'])
                actual=json_path(document,line[7:]);expected='字段存在';ok=True
            elif line.startswith('json:') and '=' in line:
                path,value=line[5:].split('=',1)
                if document is None:document=json.loads(result['body'])
                actual=json_path(document,path)
                try:expected=json.loads(value)
                except ValueError:expected=value
                ok=actual==expected
            else:raise ValueError('不支持的断言语法')
            out.append(dict(rule=line,passed=ok,actual=actual,expected=expected))
        except Exception as error:out.append(dict(rule=line,passed=False,error=str(error)))
    return out

class Lab:
    def __init__(self,engine):self.engine=engine;self.pending={};self.scenario_count=0;self.scenario_changed=asyncio.Event();self.batch_results={}
    def configure(self,old,new):
        if old.get('scenario')!=new.get('scenario'):self.scenario_count=0;self.scenario_changed.set();self.scenario_changed=asyncio.Event()
        active={r.get('id') for r in new.get('breakpoints',[]) if r.get('enabled')}
        for ident,entry in list(self.pending.items()):
            if entry['rule'].get('id') not in active and not entry['future'].done():entry['future'].set_result({'action':'pass','reason':'规则已关闭'})
    def matching_breakpoint(self,stage,url,method,client):
        from engine import matches
        return next((r for r in self.engine.config.get('breakpoints',[]) if r.get('stage')==stage and matches(r,url,method,client)),None)
    async def pause(self,rule,stage,flow,headers,body,status=200):
        if len(self.pending)>=32:return {'action':'pass','reason':'等待断点已达 32 条，已自动放行'}
        ident=secrets.token_hex(12);future=asyncio.get_running_loop().create_future();timeout=max(5,min(600,int(rule.get('timeout',60))))
        self.pending[ident]={'future':future,'rule':rule}
        event=dict(id=ident,flowId=flow['id'],stage=stage,url=flow['url'],method=flow['method'],status=status,headers=headers,body=body.decode('utf8',errors='replace'),bodyBase64=base64.b64encode(body).decode(),bytes=len(body),expires=time.time()+timeout)
        self.engine.event('breakpoint',point=event,state='waiting')
        started=time.monotonic()
        try:return await asyncio.wait_for(future,timeout)
        except asyncio.TimeoutError:return {'action':'pass','reason':'断点超时，已原样放行'}
        finally:flow['breakpointWaitMs']=flow.get('breakpointWaitMs',0)+round((time.monotonic()-started)*1000);self.pending.pop(ident,None);self.engine.event('breakpoint',point={'id':ident},state='resolved')
    def resolve(self,ident,decision):
        entry=self.pending.get(ident)
        if not entry or entry['future'].done():raise ValueError('该断点已结束')
        action=decision.get('action','pass')
        if action not in ['pass','replace','reject']:raise ValueError('未知断点操作')
        if action=='replace':
            for k,v in decision.get('headers',[]):
                if '\r' in k+v or '\n' in k+v:raise ValueError('请求头不能包含换行')
            if decision.get('format')=='Base64':
                if len(base64.b64decode(decision.get('body',''),validate=True))>LIMIT:raise ValueError('二进制正文超过 1MiB')
            elif len(str(decision.get('body','')).encode('utf8'))>LIMIT:raise ValueError('编辑正文超过 1MiB')
            if 'status' in decision and not 200<=int(decision['status'])<=599:raise ValueError('响应状态码须为 200–599')
            if decision.get('url'):
                p=urllib.parse.urlsplit(decision['url'])
                if p.scheme not in ['http','https'] or not p.hostname or p.username or p.password:raise ValueError('修改地址必须是有效 HTTP / HTTPS URL')
        entry['future'].set_result(decision);return {'resolved':True}
    def scenario(self,url,method,client):
        from engine import matches
        config=self.engine.config.get('scenario',{})
        if not config.get('enabled') or not matches(dict(config,kind='scenario'),url,method,client):return {}
        self.scenario_count+=1
        if self.scenario_count%max(1,int(config.get('every',1))):return {}
        return copy.deepcopy(config)
    async def scenario_delay(self,config):
        delay=max(0,min(600000,int(config.get('delay',0))))/1000
        if delay:
            try:await asyncio.wait_for(self.scenario_changed.wait(),delay)
            except asyncio.TimeoutError:pass
    def cancel_pending(self):
        for entry in list(self.pending.values()):
            if not entry['future'].done():entry['future'].cancel()
        self.scenario_changed.set();self.scenario_changed=asyncio.Event()
    async def batch(self,config,run_id):
        from engine import public_url
        requests=config.get('requests',[]);iterations=int(config.get('iterations',1));interval=float(config.get('interval',0));rules=config.get('assertions',['status=200'])
        if not isinstance(requests,list) or not requests or len(requests)*iterations>1000 or not 1<=iterations<=100 or not 0<=interval<=60:raise ValueError('选择请求后运行，总量最多 1000 次，轮数 1–100，间隔 0–60 秒')
        if not any(str(rule).strip() and not str(rule).strip().startswith('#') for rule in rules):raise ValueError('请至少配置一条有效断言，不能将未校验的请求标记为通过')
        variables=dict(config.get('variables',{}));results=[];started=time.time()
        for iteration in range(iterations):
            for item in requests:
                request=copy.deepcopy(item.get('request',item));request['variables']={**request.get('variables',{}),**variables};name=item.get('name') or request.get('name') or request.get('url','请求')
                row=dict(index=len(results)+1,iteration=iteration+1,name=name,url=public_url(request.get('url','')),passed=False)
                try:
                    reply=await asyncio.wait_for(self.engine.request(request,run_id),max(1,min(600,int(config.get('timeout',30)))))
                    row.update(status=reply['status'],elapsedMs=reply['elapsedMs'],assertions=assertions(reply,rules));row['passed']=all(x['passed'] for x in row['assertions'])
                    extracts=config.get('extract',{})
                    if extracts:
                        value=json.loads(reply['body'])
                        for key,path in extracts.items():
                            try:variables[key]=json_path(value,path)
                            except (KeyError,IndexError,ValueError,TypeError):pass
                    row['previewLimited']=reply['bytes']>reply['previewLimit']
                except Exception as error:row['error']=str(error)
                results.append(row);self.engine.event('batch',runId=run_id,row=row,total=len(requests)*iterations)
                if not row['passed'] and config.get('stopOnFailure',False):return dict(results=results,started=started,stopped=True)
                if interval:await asyncio.sleep(interval)
        return dict(results=results,started=started,passed=sum(r['passed'] for r in results),stopped=False)
