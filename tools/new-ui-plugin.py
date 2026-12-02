"""Generate a complete independent Paper UI plugin using the current local SDK, without network dependencies."""
from pathlib import Path
import argparse,hashlib,json,re,shutil,sys

p=argparse.ArgumentParser(description=__doc__)
p.add_argument('--name',required=True);p.add_argument('--namespace');p.add_argument('--package');p.add_argument('--command');p.add_argument('--out',type=Path,required=True);a=p.parse_args()
if not re.fullmatch(r'[A-Za-z][A-Za-z0-9_-]{2,40}',a.name):p.error('Name must contain 3..41 ASCII letters, digits, underscores or hyphens')
if a.name.lower()=='expertbridge':p.error('Addon name must differ from its ExpertBridge dependency')
if a.namespace is None:a.namespace=a.name.lower() if len(a.name)<=40 else a.name[:31].lower()+hashlib.sha256(a.name.encode()).hexdigest()[:8]
if a.command is None:a.command=a.namespace+'ui'
if not re.fullmatch(r'[a-z][a-z0-9_-]{1,47}',a.command):p.error('Invalid command name')
if not re.fullmatch(r'[a-z][a-z0-9_-]{1,39}',a.namespace):p.error('Namespace must contain 2..40 lowercase letters, digits, underscores or hyphens')
keywords=set('abstract assert boolean break byte case catch char class const continue default do double else enum extends final finally float for goto if implements import instanceof int interface long native new package private protected public return short static strictfp super switch synchronized this throw throws transient try void volatile while true false null record sealed permits var yield'.split())
if a.package is None:
 part=a.namespace.replace('-','_');a.package='dev.example.'+('addon_'+part if part in keywords else part)
if len(a.package)>160 or any(not re.fullmatch(r'[a-z][a-z0-9_]*',part) or part in keywords for part in a.package.split('.')):p.error('Invalid Java package')
root=Path(__file__).resolve().parents[1];target=a.out.resolve()
if target.exists() and (not target.is_dir() or any(target.iterdir())):p.error('Destination must be absent or an empty directory; existing work is never overwritten')
version=re.search(r"version\s*=\s*'([^']+)'",(root/'build.gradle').read_text(encoding='utf-8')).group(1)
api=root/'api/build/libs'/('expertbridge-api-'+version+'.jar');bukkit=root/'tools/lib/spigot-api-1.21.11-R0.1-20251231.154832-9-shaded.jar'
for source in (api,bukkit,root/'gradlew',root/'gradlew.bat',root/'gradle/wrapper/gradle-wrapper.jar',root/'gradle/wrapper/gradle-wrapper.properties'):
 if not source.is_file():p.error('Missing local build dependency: '+str(source))
source=r"""package @PACKAGE@;
import dev.expertbridge.api.*;
import org.bukkit.Bukkit;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import java.util.*;

/** Independent consumer: no Bridge classes are bundled in this plugin. */
public final class BridgeAddonPlugin extends JavaPlugin implements Listener {
 private static final String NAMESPACE="@NAMESPACE@",PERMISSION=NAMESPACE+".ui";
 private Uis ui;private Uis.Owner owner;
 private final Map<UUID,UUID> sessions=new HashMap<>();
 private final Map<UUID,Integer> counters=new HashMap<>();private final Map<UUID,String> values=new HashMap<>();
 @Override public void onEnable(){
  var api=Bukkit.getServicesManager().load(ExpertBridgeApi.class);
  if(api==null||!api.hasUis()){getLogger().severe("ExpertBridge UI service is unavailable");Bukkit.getPluginManager().disablePlugin(this);return;}
  ui=api.uis();owner=ui.register(NAMESPACE);owner.onAction(this::action);owner.onClose(event->sessions.remove(event.player(),event.session()));
  Bukkit.getPluginManager().registerEvents(this,this);Objects.requireNonNull(getCommand("@COMMAND@")).setExecutor(this);
 }
 private boolean ru(Player player){return player.getLocale().toLowerCase(Locale.ROOT).startsWith("ru");}
 private String text(Player player,String ru,String en){return ru(player)?ru:en;}
 private UiDocument document(Player player){
  var root=UiNodes.node("root",UiDocument.Kind.COLUMN).at(0,32).size(260,90).text("@NAME@").add(
   UiNodes.node("counter",UiDocument.Kind.TEXT).size(260,18).text(text(player,"Счётчик: ","Counter: ")+counters.getOrDefault(player.getUniqueId(),0)).build(),
   UiNodes.node("increment",UiDocument.Kind.BUTTON).size(130,18).text(text(player,"Увеличить","Increment")).action(new ActionId(NAMESPACE+":increment")).build(),
   UiNodes.node("input",UiDocument.Kind.TEXT_FIELD).size(260,18).text(values.getOrDefault(player.getUniqueId(),"")).tooltip(text(player,"Текст подтверждает сервер","Text is confirmed by the server")).action(new ActionId(NAMESPACE+":input")).build()).build();
  return new UiDocument(new ActionId(NAMESPACE+":window"),ui.capabilities(player.getUniqueId()).orElseThrow().schema(),root);
 }
 @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args){
  if(!(sender instanceof Player player)){sender.sendMessage("Use /@COMMAND@ in game");return true;}
  if(!player.hasPermission(PERMISSION)){player.sendMessage(text(player,"Нет доступа.","No permission."));return true;}
  var capabilities=ui.capabilities(player.getUniqueId());if(capabilities.isEmpty()){player.sendMessage(text(player,"Разреши ExpertBridge в меню F8 или установи мод.","Install the mod and allow ExpertBridge through F8."));return true;}
  var document=document(player);if(!capabilities.get().supports(document)){player.sendMessage(text(player,"Для этого окна обнови мод ExpertBridge.","Update the ExpertBridge mod to use this window."));return true;}
  UUID previous=sessions.get(player.getUniqueId());if(previous!=null){if(owner.update(player.getUniqueId(),previous,document))return true;owner.close(player.getUniqueId(),previous);}
  try{sessions.put(player.getUniqueId(),owner.open(player.getUniqueId(),document));}catch(IllegalStateException busy){player.sendMessage(text(player,"Закрой другое окно и повтори команду.","Close the other window and try again."));}
  return true;
 }
 private void action(Uis.Action event){
  var player=Bukkit.getPlayer(event.player());if(player==null||!player.hasPermission(PERMISSION)||!owner.current(event.player(),event.session(),event.revision())){owner.close(event.player(),event.session());return;}
  int oldCounter=counters.getOrDefault(event.player(),0);String oldValue=values.getOrDefault(event.player(),"");
  if(event.key().equals("increment"))counters.put(event.player(),oldCounter+1);else if(event.key().equals("input"))values.put(event.player(),event.value());else return;
  if(!owner.update(event.player(),event.session(),document(player))){counters.put(event.player(),oldCounter);values.put(event.player(),oldValue);}
 }
 @EventHandler public void quit(PlayerQuitEvent event){var id=event.getPlayer().getUniqueId();sessions.remove(id);counters.remove(id);values.remove(id);}
 @Override public void onDisable(){if(owner!=null)owner.close();sessions.clear();counters.clear();values.clear();}
}
"""
for key,value in {'@PACKAGE@':a.package,'@NAMESPACE@':a.namespace,'@NAME@':a.name,'@COMMAND@':a.command}.items():source=source.replace(key,value)
files={
 'settings.gradle':"rootProject.name = '"+a.name+"'\n",
 'build.gradle':"""plugins { id 'java' }
group = '@PACKAGE@'
version = '1.0.0'
java { toolchain.languageVersion = JavaLanguageVersion.of(21) }
dependencies { compileOnly files('libs/@API@', 'libs/@BUKKIT@') }
tasks.withType(JavaCompile).configureEach { options.encoding='UTF-8'; options.release=21 }
tasks.withType(AbstractArchiveTask).configureEach { preserveFileTimestamps=false; reproducibleFileOrder=true }
processResources { inputs.property('pluginVersion', project.version); filesMatching('plugin.yml') { expand(pluginVersion: project.version) } }
""".replace('@PACKAGE@',a.package).replace('@API@',api.name).replace('@BUKKIT@',bukkit.name),
 'gradle.properties':'org.gradle.java.installations.auto-download=false\n',
 '.gitignore':'.gradle/\nbuild/\n',
 'src/main/java/'+a.package.replace('.','/')+'/BridgeAddonPlugin.java':source,
 'src/main/resources/plugin.yml':"""name: @NAME@
version: ${pluginVersion}
main: @PACKAGE@.BridgeAddonPlugin
api-version: '1.21.11'
depend: [ExpertBridge]
commands:
  @COMMAND@:
    description: Open the addon interface
    permission: @NAMESPACE@.ui
permissions:
  @NAMESPACE@.ui:
    default: op
""".replace('@NAME@',a.name).replace('@PACKAGE@',a.package).replace('@NAMESPACE@',a.namespace).replace('@COMMAND@',a.command),
 'README.md':f"""# {a.name}

Самостоятельный Paper-плагин, Minecraft 1.21.11, Java 21. SDK: ExpertBridge {version}.

`gradlew.bat build --offline` (Windows) или `./gradlew build --offline` (Linux/macOS). Нужен установленный JDK 21; Gradle wrapper при первом запуске использует кеш или скачивает свой проверенный дистрибутив. Java-зависимости уже находятся в libs, сеть для них не требуется.

Поставь `build/libs/{a.name}-1.0.0.jar` и совместимый Paper ExpertBridge в plugins, клиентский мод ExpertBridge — в mods. `/{a.command}` открывает форму. Право `{a.namespace}.ui`, по умолчанию OP; назначай его своей системой прав. Подписи RU/EN выбираются по locale игрока.

Данные формы находятся в памяти до выхода игрока. В onAction повторно проверяются права; update с backpressure откатывает demo-изменение. onDisable освобождает Owner. Текст не логируется и не исполняется. Реальных предметных слотов в примере нет.

API и Bukkit — compileOnly: их классы не входят в JAR плагина. Не добавляй shading Bridge. Для обновления SDK повторно скопируй API из своего проекта Bridge в libs и обнови имя зависимости в build.gradle; хеши исходных зависимостей находятся в sdk-dependencies.json.

English: build with JDK 21 using the included wrapper, install the resulting JAR beside ExpertBridge, then use `/{a.command}`. Permission: `{a.namespace}.ui`. The standalone consumer uses RU/EN labels, checks permissions on every action, preserves per-player form state until quit and closes its namespace on disable. Bridge/Bukkit are compileOnly and are never shaded.
"""
}
target.mkdir(parents=True,exist_ok=True)
for name,text in files.items():
 file=target/name;file.parent.mkdir(parents=True,exist_ok=True);file.write_text(text,encoding='utf-8')
for name in ('gradlew','gradlew.bat','gradle/wrapper/gradle-wrapper.jar','gradle/wrapper/gradle-wrapper.properties'):
 file=target/name;file.parent.mkdir(parents=True,exist_ok=True);shutil.copy2(root/name,file)
(target/'gradlew').chmod(0o755);(target/'libs').mkdir()
records=[]
for dependency in (api,bukkit):
 shutil.copy2(dependency,target/'libs'/dependency.name);records.append({'file':dependency.name,'sha256':hashlib.sha256(dependency.read_bytes()).hexdigest()})
(target/'sdk-dependencies.json').write_text(json.dumps({'bridge_version':version,'minecraft':'1.21.11','java':21,'namespace':a.namespace,'command':a.command,'compile_only':records},indent=2)+'\n',encoding='utf-8')
print(json.dumps({'project':str(target),'namespace':a.namespace,'bridge_sdk':version,'command':a.command,'permission':a.namespace+'.ui'},ensure_ascii=False))
