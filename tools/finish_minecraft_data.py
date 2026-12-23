import urllib.request,tarfile,io,pathlib,hashlib,json
url='https://registry.npmjs.org/minecraft-data/-/minecraft-data-3.119.0.tgz'
with urllib.request.urlopen(url,timeout=30) as response:
 print('download',response.status,response.headers.get('Content-Length'),flush=True);data=response.read()
print('bytes',len(data),flush=True)
folder=pathlib.Path('C:/codex-work/expertbridge-protocol-load/node_modules/minecraft-data')
with tarfile.open(fileobj=io.BytesIO(data),mode='r:gz') as tar:
 for member in tar.getmembers():
  if member.name.startswith('package/'):member.name=member.name[len('package/'):];tar.extract(member,folder,filter='data')
print('minecraft-data extracted',flush=True)
