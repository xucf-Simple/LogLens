"""Pinned open-source Maven build dependencies; never accepts an SDK agreement."""
from pathlib import Path
import urllib.request,zipfile,hashlib,json
root=Path(__file__).resolve().parent.parent;tools=root/'tools'
base='https://repo.maven.apache.org/maven2';google='https://dl.google.com/dl/android/maven2'
urls={'android-api.jar':base+'/org/robolectric/android-all/15-robolectric-12650502/android-all-15-robolectric-12650502.jar',
 'annotation.jar':google+'/androidx/annotation/annotation/1.3.0/annotation-1.3.0.jar',
 'aapt2.jar':google+'/com/android/tools/build/aapt2/8.8.2-12006047/aapt2-8.8.2-12006047-windows.jar',
 'apksig.jar':google+'/com/android/tools/build/apksig/8.8.2/apksig-8.8.2.jar',
 'flatlaf.jar':base+'/com/formdev/flatlaf/3.7/flatlaf-3.7.jar'}
for name in ['api','provider','aidl','shared']:urls['shizuku-'+name+'.aar']=base+'/dev/rikka/shizuku/'+name+'/13.1.5/'+name+'-13.1.5.aar'
receipts=[]
for name,url in urls.items():
    p=tools/name
    if not p.exists():urllib.request.urlretrieve(url,p)
    receipts.append({'file':name,'url':url,'sha256':hashlib.sha256(p.read_bytes()).hexdigest()})
    if p.suffix=='.aar':
        with zipfile.ZipFile(p) as z:(tools/(p.stem+'.jar')).write_bytes(z.read('classes.jar'))
with zipfile.ZipFile(tools/'aapt2.jar') as z:z.extractall(tools/'aapt2')
(tools/'DEPENDENCIES.json').write_text(json.dumps(receipts,indent=2),encoding='utf8')
print('Pinned build dependencies ready; hashes recorded in tools/DEPENDENCIES.json')
