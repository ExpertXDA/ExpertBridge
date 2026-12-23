import pathlib,shutil
root=pathlib.Path.cwd();source=pathlib.Path('../ExpertResourcePacks/tools/launch-fabric-jar.py').resolve();s=source.read_text()
s=s.replace('erp-launcher-cache','erp-launcher-cache').replace("C:/codex-work/erp-standalone","C:/codex-work/expertbridge-clients").replace("expertresourcepacks-","expertbridge-").replace("ERP-offline-laboratory","ExpertBridge-offline-laboratory").replace("ERPLab","BridgeLab").replace("'-Derp.lab=true'","'-Dexpertbridge.lab=true'").replace('127.0.0.1:25596','127.0.0.1:25606').replace("str(ROOT/'build.gradle')","str(ROOT/'build.gradle')")
(root/'tools/launch-client.py').write_text(s)
s=pathlib.Path('../ExpertResourcePacks/tools/capture-client.py').read_text().replace("'t':84","'t':84,'f8':119,'g':71,'h':72,'shift':16")
(root/'tools/capture-client.py').write_text(s)
