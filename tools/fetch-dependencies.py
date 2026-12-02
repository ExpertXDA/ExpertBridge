"""Fetch pinned compile-only artifacts from their official repositories; verify SHA-256."""
import pathlib,json,hashlib,urllib.request
ROOT=pathlib.Path(__file__).resolve().parents[1]
for record in json.loads((ROOT/'tools/dependencies.json').read_text(encoding='utf-8')):
 target=ROOT/'tools/lib'/record['file'];target.parent.mkdir(parents=True,exist_ok=True)
 if target.exists() and hashlib.sha256(target.read_bytes()).hexdigest()==record['sha256']:continue
 request=urllib.request.Request(record['url'],headers={'User-Agent':'ExpertBridge/1.0 dependency bootstrap'})
 with urllib.request.urlopen(request,timeout=60) as response:data=response.read()
 if hashlib.sha256(data).hexdigest()!=record['sha256']:raise RuntimeError('Checksum mismatch: '+record['file'])
 temporary=target.with_suffix('.download');temporary.write_bytes(data);temporary.replace(target)
 print('Verified',record['file'])
