from pathlib import Path
p=Path('forge/build.gradle');s=p.read_text(encoding='utf-8').replace("tasks.named('runServer') {standardInput=System.in}","tasks.matching {it.name=='runServer'}.configureEach {standardInput=System.in}");p.write_text(s,encoding='utf-8')
