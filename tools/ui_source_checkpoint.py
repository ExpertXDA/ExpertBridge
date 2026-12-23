"""Freeze source and the matching build manifest without reusing an existing checkpoint."""
from pathlib import Path
import argparse,datetime,hashlib,json,re,shutil,zipfile
p=argparse.ArgumentParser();p.add_argument('--tag',required=True);a=p.parse_args()
if not re.fullmatch(r'[a-z0-9-]{1,30}',a.tag):p.error('Invalid checkpoint tag')
root=Path(__file__).resolve().parents[1];base=root/'evidence/ui-1.2.0';manifest=base/'development-build-manifest.json';built=json.loads(manifest.read_text(encoding='utf-8'));version=re.search(r"version\s*=\s*'([^']+)'",(root/'build.gradle').read_text(encoding='utf-8')).group(1);schema=int(re.search(r'SCHEMA\s*=\s*(\d+)',(root/'api/src/main/java/dev/expertbridge/api/UiDocument.java').read_text(encoding='utf-8')).group(1));assert built['version']==version and built['schema']==schema,'Build current source first'
archive=base/(a.tag+'-source-checkpoint.zip');record=archive.with_suffix('.json');copy=base/(a.tag+'-build-manifest.json');assert not any(file.exists() for file in (archive,record,copy)),'Never overwrite a source checkpoint'
excluded={'build','.gradle','run','evidence','dist','.git','__pycache__'};files=[]
with zipfile.ZipFile(archive,'w',zipfile.ZIP_DEFLATED) as output:
 for file in sorted(root.rglob('*')):
  relative=file.relative_to(root)
  if not file.is_file() or any(part in excluded for part in relative.parts):continue
  entry=zipfile.ZipInfo(relative.as_posix(),(1980,1,1,0,0,0));entry.compress_type=zipfile.ZIP_DEFLATED;entry.external_attr=(0o100755 if file.name=='gradlew' else 0o100644)<<16;data=file.read_bytes();output.writestr(entry,data);files.append({'path':relative.as_posix(),'sha256':hashlib.sha256(data).hexdigest()})
shutil.copy2(manifest,copy)
report={'file':str(archive),'sha256':hashlib.sha256(archive.read_bytes()).hexdigest(),'version':version,'schema':schema,'generated_at':datetime.datetime.now(datetime.timezone.utc).isoformat(),'source_files':files,'build_manifest':str(copy),'build_manifest_sha256':hashlib.sha256(copy.read_bytes()).hexdigest(),'scope':'Source checkpoint and matching build metadata. Game acceptance is recorded independently; this is not a complete UI specification release.'};record.write_text(json.dumps(report,indent=2,ensure_ascii=False)+'\n',encoding='utf-8');print(json.dumps({'file':str(archive),'sha256':report['sha256'],'source_files':len(files),'version':version,'schema':schema}))
