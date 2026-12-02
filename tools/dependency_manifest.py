from pathlib import Path
import json,hashlib
root=Path.cwd();files=[]
for file in (root/'tools/lib').glob('*.jar'):
 if file.name.endswith('-sources.jar'):continue
 name=file.name
 if name.startswith('spigot-api-'):url='https://hub.spigotmc.org/nexus/content/repositories/snapshots/org/spigotmc/spigot-api/1.21.11-R0.1-SNAPSHOT/'+name
 elif name.startswith('velocity-api-'):url='https://repo.papermc.io/repository/maven-public/com/velocitypowered/velocity-api/3.4.0-SNAPSHOT/'+name
 else:
  records={'guice-7.0.0.jar':('com/google/inject','guice','7.0.0'),'slf4j-api-2.0.17.jar':('org/slf4j','slf4j-api','2.0.17'),'adventure-api-4.26.1.jar':('net/kyori','adventure-api','4.26.1'),'adventure-key-4.26.1.jar':('net/kyori','adventure-key','4.26.1'),'annotations-26.0.2.jar':('org/jetbrains','annotations','26.0.2'),'examination-api-1.3.0.jar':('net/kyori','examination-api','1.3.0'),'examination-string-1.3.0.jar':('net/kyori','examination-string','1.3.0')}
  if name not in records:continue
  group,artifact,version=records[name];url='https://repo.maven.apache.org/maven2/'+group+'/'+artifact+'/'+version+'/'+name
 files.append({'file':name,'url':url,'sha256':hashlib.sha256(file.read_bytes()).hexdigest()})
(root/'tools/dependencies.json').write_text(json.dumps(files,indent=2),encoding='utf-8')
p=root/'velocity/build.gradle';names=[r['file'] for r in files if not r['file'].startswith('spigot')];p.write_text("dependencies {implementation project(':core');compileOnly files("+','.join("'../tools/lib/"+n+"'" for n in names)+")}\nbase {archivesName='expertbridge-velocity'}\njar {from project(':api').sourceSets.main.output;from project(':core').sourceSets.main.output}\n",encoding='utf-8')
# Compile the complete API documentation snippet as an independent example.
api=(root/'docs/API.md').read_text(encoding='utf-8');source=api.split('```java\n',1)[1].split('```',1)[0]
p=root/'docs-example/src/main/java/example/MyBridgePlugin.java';p.parent.mkdir(parents=True,exist_ok=True);p.write_text(source,encoding='utf-8')
(root/'docs-example/build.gradle').write_text("dependencies {compileOnly project(':api');compileOnly files('../tools/lib/spigot-api-1.21.11-R0.1-20251231.154832-9-shaded.jar')}\nbase {archivesName='expertbridge-minimal-example'}\n",encoding='utf-8')
p=root/'docs-example/src/main/resources/plugin.yml';p.parent.mkdir(parents=True,exist_ok=True);p.write_text("name: MyBridgePlugin\nversion: 1.0.0-dev.1\nmain: example.MyBridgePlugin\napi-version: '1.21.11'\ndepend: [ExpertBridge]\n",encoding='utf-8')
p=root/'settings.gradle';s=p.read_text(encoding='utf-8');s+="\ninclude 'docs-example'\n";p.write_text(s,encoding='utf-8')
p=root/'tools/build.ps1';s=p.read_text(encoding='utf-8').replace("'lab-neoforge'","'lab-neoforge','docs-example'");p.write_text(s,encoding='utf-8')
