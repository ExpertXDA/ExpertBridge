import urllib.request,tarfile,io,pathlib,json,subprocess
root=pathlib.Path('C:/codex-work/expertbridge-protocol-load');url='https://registry.npmjs.org/npm/-/npm-11.6.2.tgz'
if not (root/'npm/package/bin/npm-cli.js').exists():
 data=urllib.request.urlopen(url,timeout=30).read();tarfile.open(fileobj=io.BytesIO(data),mode='r:gz').extractall(root/'npm',filter='data')
(root/'package.json').write_text(json.dumps({'name':'expertbridge-protocol-lab','version':'1.0.0','private':True}),encoding='utf-8')
subprocess.run(['node',str(root/'npm/package/bin/npm-cli.js'),'install','--ignore-scripts','--no-audit','--no-fund','minecraft-protocol@1.68.0'],cwd=root,check=True)
