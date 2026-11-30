"""Fetch the pinned, unmodified ZXing core artifact used by the offline QR tool."""
from pathlib import Path
import hashlib, json, urllib.request

folder = Path(__file__).resolve().parent / 'zxing'
receipt = json.loads((folder / 'DEPENDENCY.json').read_text('utf8'))
target = folder / ('core-' + receipt['version'] + '.jar')
data = urllib.request.urlopen(receipt['url'], timeout=60).read()
if hashlib.sha256(data).hexdigest() != receipt['sha256']:
    raise SystemExit('QR dependency checksum mismatch')
target.write_bytes(data)
print('Verified ZXing core ' + receipt['version'])
