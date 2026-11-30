"""Vendor pure-Python protocol packages from verified official PyPI wheels."""
import hashlib,json,pathlib,urllib.request,zipfile,io
ROOT=pathlib.Path(__file__).resolve().parents[1];target=ROOT/'network/vendor'
records=[]
for name,version in [('h2','4.4.0'),('hpack','4.1.0'),('hyperframe','6.1.0'),('wsproto','1.3.2')]:
    with urllib.request.urlopen(f'https://pypi.org/pypi/{name}/{version}/json',timeout=30) as response:meta=json.load(response)
    item=next(x for x in meta['urls'] if x['filename'].endswith('py3-none-any.whl'))
    with urllib.request.urlopen(item['url'],timeout=30) as response:data=response.read()
    assert hashlib.sha256(data).hexdigest()==item['digests']['sha256']
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        for entry in archive.infolist():
            if entry.is_dir():continue
            path=(target/entry.filename).resolve();assert path.is_relative_to(target.resolve())
            path.parent.mkdir(parents=True,exist_ok=True);path.write_bytes(archive.read(entry))
    records.append({'name':name,'version':version,'url':item['url'],'sha256':item['digests']['sha256']})
(target/'PROTOCOL_DEPENDENCIES.json').write_text(json.dumps(records,indent=2),'utf8')
print('Verified protocol wheels:',[(x['name'],x['version']) for x in records])
