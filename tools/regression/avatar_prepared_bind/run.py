from pathlib import Path
import argparse,json,os,subprocess,hashlib,re
p=argparse.ArgumentParser(description="Pinned headless regression sources; caller supplies new candidate classpath, never downloads")
p.add_argument("--classpath-file",required=True);p.add_argument("--java-home",required=True);p.add_argument("--work-dir",required=True);a=p.parse_args()
D=Path(__file__).resolve().parent;W=Path(a.work_dir).resolve();W.mkdir(exist_ok=False);J=Path(a.java_home)/"bin"
raw=Path(a.classpath_file).read_text(encoding="utf-8-sig").strip();cp=os.pathsep.join(json.loads(raw)) if raw.startswith("[") else raw
sources=sorted(D.glob("*.java"));classes=W/"classes";classes.mkdir();results=[]
commands=[("compile",[str(J/"javac.exe"),"-J-XX:ActiveProcessorCount=2","-J-Xmx512m","-proc:none","-implicit:none","-encoding","UTF-8","-cp",cp,"-d",str(classes),*map(str,sources)])]
for source in sources:
 text=source.read_text(encoding="utf-8-sig");package=re.search(r"package\s+([\w.]+)\s*;",text).group(1);commands.append((source.stem,[str(J/"java.exe"),"-XX:ActiveProcessorCount=2","-Xmx512m","-cp",str(classes)+os.pathsep+cp,package+"."+source.stem]+(["true"] if source.stem=="PreparedBindChecks" else [])))
for name,cmd in commands:
 with (W/(name+".log")).open("xb") as log:r=subprocess.run(cmd,cwd=W,stdout=log,stderr=subprocess.STDOUT,timeout=120)
 results.append({"name":name,"exit":r.returncode,"command":cmd});(W/"RESULT.json").write_text(json.dumps({"runs":results,"sources":{s.name:hashlib.sha256(s.read_bytes()).hexdigest() for s in sources}},indent=2));print(name,r.returncode,flush=True)
 if r.returncode:raise SystemExit(r.returncode)
