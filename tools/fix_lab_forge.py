from pathlib import Path
p=Path('lab-forge/build.gradle');s=p.read_text(encoding='utf-8').replace("srcDir '../api/src/main/java';",'').replace("dependencies { implementation", "dependencies { compileOnly files('../api/build/libs/expertbridge-api-1.0.0-dev.1.jar'); implementation");p.write_text(s,encoding='utf-8')
p=Path('lab-forge/src/main/resources/META-INF/mods.toml');p.write_text(p.read_text(encoding='utf-8')+'\n[[dependencies.expertbridge_lab]]\nmodId="expertbridge"\nmandatory=true\nversionRange="[1.0,)"\nordering="AFTER"\nside="SERVER"\n',encoding='utf-8')
