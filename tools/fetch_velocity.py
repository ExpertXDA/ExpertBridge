import urllib.request,pathlib,json
urls=[
'https://repo.papermc.io/repository/maven-public/com/velocitypowered/velocity-api/3.4.0-SNAPSHOT/maven-metadata.xml',
'https://artifactory.papermc.io/artifactory/universe/com/velocitypowered/velocity-api/3.4.0-SNAPSHOT/maven-metadata.xml',
'https://fill.papermc.io/v3/projects/velocity/versions/3.4.0-SNAPSHOT/builds/latest']
for i,url in enumerate(urls):
 try:
  r=urllib.request.urlopen(urllib.request.Request(url,headers={'User-Agent':'ExpertBridge-Compatibility-Audit/1.0 (local development)'}),timeout=15);data=r.read();pathlib.Path('evidence/velocity-audit-'+str(i)+'.txt').write_bytes(data);print(i,r.url,r.headers.get('Content-Type'),len(data),data[:180])
 except Exception as e:print(i,repr(e))
