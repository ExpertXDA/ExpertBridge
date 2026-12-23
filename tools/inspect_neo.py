import zipfile,pathlib
p=next((pathlib.Path.home()/'.gradle/caches/modules-2/files-2.1/net.neoforged/neoforge/21.11.48').rglob('*sources.jar'))
with zipfile.ZipFile(p) as z:
 for name in ['net/neoforged/neoforge/network/event/RegisterPayloadHandlersEvent.java','net/neoforged/neoforge/network/registration/PayloadRegistrar.java','net/neoforged/neoforge/network/handling/IPayloadContext.java']:
  s=z.read(name).decode();print('\n###',name);print(s[:8000])
