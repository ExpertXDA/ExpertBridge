from pathlib import Path
p=Path('tools/protocol_load.cjs');s=p.read_text(encoding='utf-8').replace("client.on('playerJoin',()=>{command", "client.on('playerJoin',()=>{client.write('custom_payload',{channel:'minecraft:register',data:Buffer.from('expertbridge:main')});command");p.write_text(s,encoding='utf-8')
