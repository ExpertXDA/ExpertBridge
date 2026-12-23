from pathlib import Path
p=Path('neoforge/build.gradle');s=p.read_text(encoding='utf-8').replace("server(); gameDirectory=file('../run/neoforge-server')", "server(); programArguments.add('--nogui');gameDirectory=file('../run/neoforge-server')");p.write_text(s,encoding='utf-8')
p=Path('forge/build.gradle');s=p.read_text(encoding='utf-8').replace("register('server')", "register('server') {args '--nogui'}");p.write_text(s,encoding='utf-8')
p=Path('tools/native_test.py');s=p.read_text(encoding='utf-8').replace("cmd+=['--offline','--console=plain','--args=--nogui']", "cmd+=['--offline','--console=plain']\nif a.loader=='fabric':cmd+=['--args=--nogui']");p.write_text(s,encoding='utf-8')
