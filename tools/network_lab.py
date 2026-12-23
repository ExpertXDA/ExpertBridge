from pathlib import Path
root=Path.cwd()
def put(p,s):p=root/p;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(s.strip()+'\n',encoding='utf-8')
p=root/'settings.gradle';p.write_text(p.read_text(encoding='utf-8')+"\ninclude 'lab-paper','lab-velocity'\n",encoding='utf-8')
put('lab-paper/build.gradle',"dependencies {compileOnly project(':api');compileOnly files('../tools/lib/spigot-api-1.21.11-R0.1-20251231.154832-9-shaded.jar')}\nbase {archivesName='expertbridge-lab-paper'}")
put('lab-paper/src/main/resources/plugin.yml','name: ExpertBridgeNetworkLab\nversion: 1.0.0\nmain: dev.expertbridge.lab.NetworkProbe\napi-version: \'1.21.11\'\ndepend: [ExpertBridge]')
put('lab-paper/src/main/java/dev/expertbridge/lab/NetworkProbe.java',r'''
package dev.expertbridge.lab;
import dev.expertbridge.api.*;
import org.bukkit.Bukkit;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;
public final class NetworkProbe extends JavaPlugin implements Listener {
 private ActionHandle action;
 public void onEnable(){var api=java.util.Objects.requireNonNull(Bukkit.getServicesManager().load(ExpertBridgeApi.class));action=api.action(new ActionDefinition(new ActionId("lab:network/ping"),"Network","Network action","Network-scope acceptance test",java.util.Set.of(EventType.values()),java.util.List.of(74),Scope.NETWORK).localized("ru_ru","Сеть","Проверка сети","Интеграционный тест общего действия"));action.onInput(e->getLogger().info("NETWORK_INPUT type="+e.type()+" synthetic="+e.synthetic()+" epoch="+e.epoch()+" seq="+e.sequence()));Bukkit.getPluginManager().registerEvents(this,this);}
 @EventHandler public void join(PlayerJoinEvent e){if(e.getPlayer().getName().equals("BridgeLab"))action.grant(e.getPlayer().getUniqueId());}
 public void onDisable(){if(action!=null)action.close();}
}
''')
put('lab-velocity/build.gradle',(root/'velocity/build.gradle').read_text(encoding='utf-8').split("base {archivesName=")[0].replace("implementation project(':core');",'')+"\nbase {archivesName='expertbridge-lab-velocity'}")
put('lab-velocity/src/main/resources/velocity-plugin.json','{"id":"expertbridge_lab","name":"ExpertBridge network test harness","version":"1.0.0","main":"dev.expertbridge.lab.ProxyProbe","dependencies":[{"id":"expertbridge","optional":false}]}')
put('lab-velocity/src/main/java/dev/expertbridge/lab/ProxyProbe.java',r'''
package dev.expertbridge.lab;
import com.google.inject.Inject;
import com.velocitypowered.api.proxy.*;
import com.velocitypowered.api.event.*;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.command.*;
/** Isolated test-only console command; excluded from the distribution. */
public final class ProxyProbe {
 private final ProxyServer proxy;
 @Inject public ProxyProbe(ProxyServer proxy){this.proxy=proxy;}
 @Subscribe public void start(ProxyInitializeEvent e){proxy.getCommandManager().register(proxy.getCommandManager().metaBuilder("bridge-lab-switch").plugin(this).build(),new SimpleCommand(){
  public void execute(Invocation i){if(!(i.source() instanceof ConsoleCommandSource)||i.arguments().length!=2)return;var player=proxy.getPlayer(i.arguments()[0]);var server=proxy.getServer(i.arguments()[1]);if(player.isPresent()&&server.isPresent())player.get().createConnectionRequest(server.get()).connect();}
 });}
}
''')
p=root/'tools/build.ps1';s=p.read_text(encoding='utf-8').replace("'docs-example'","'docs-example','lab-paper','lab-velocity'");p.write_text(s,encoding='utf-8')
p=root/'velocity/src/main/java/dev/expertbridge/velocity/VelocityBridge.java';s=p.read_text(encoding='utf-8').replace('var peer=new Peer(backend);peers.put', 'var peer=new Peer(backend);if(previous!=null)for(var id:previous.ids){var definition=registry.get(id);if(definition!=null&&definition.scope()==Scope.NETWORK)peer.ids.add(id);}peers.put');p.write_text(s,encoding='utf-8')
# Extend the real proxy scenario with a network action and ten switches.
s=(root/'tools/proxy_test.py').read_text(encoding='utf-8')
s=s.replace("(folder/'plugins/ExpertBridge/config.yml').write_text", "shutil.copy2(next(p for p in (ROOT/'lab-paper/build/libs').glob('*.jar') if not p.name.endswith('-sources.jar')),folder/'plugins/network-lab.jar')\n  (folder/'plugins/ExpertBridge/config.yml').write_text")
s=s.replace("(BASE/'plugins/expertbridge/config.properties').write_text", "shutil.copy2(next(p for p in (ROOT/'lab-velocity/build/libs').glob('*.jar') if not p.name.endswith('-sources.jar')),BASE/'plugins/network-lab.jar')\n (BASE/'plugins/expertbridge/config.properties').write_text")
start=s.index(' # Switch by the real built-in');end=s.index(" key(119);capture('02-backend",start)
s=s[:start]+r'''
 # Assign a nondefault key to the network action, then keep it through backend changes.
 key(119);click(630,308);key(75);capture('network-key-k');key(27)
 baseline=read('one').count('NETWORK_INPUT type=HOLD_START');u.PostMessageW(hwnd,256,75,1);time.sleep(.6);wait(lambda:read('one').count('NETWORK_INPUT type=HOLD_START')>baseline,5)
 console('proxy','bridge-lab-switch BridgeLab two');wait(lambda:'BridgeLab joined the game' in read('two'),30);time.sleep(3);u.PostMessageW(hwnd,257,75,0xc0000001)
 wait(lambda:'NETWORK_INPUT type=HOLD_END synthetic=true' in read('one'),8);result['backend_switch_resets_hold']=True
 key(71);wait(lambda:'BRIDGE_INPUT' in read('two') and 'type=PRESS' in read('two'),15);result['backend_two_input']=True;result['once_consent_survives_same_network']=True
 current='two'
 for cycle in range(10):
  target='one' if current=='two' else 'two';before=read(target).count('BridgeLab joined the game');console('proxy','bridge-lab-switch BridgeLab '+target);wait(lambda:read(target).count('BridgeLab joined the game')>before,25);time.sleep(2)
  count=read(target).count('NETWORK_INPUT type=PRESS');key(75);wait(lambda:read(target).count('NETWORK_INPUT type=PRESS')>count,8);current=target
 result['network_binding_survives_switches']=True;result['repeated_backend_switches']=11
''' +s[end:]
s=s.replace("result={'scenario':'EB-PROXY-001'","result={'scenario':'EB-PROXY-NETWORK-001'")
(root/'tools/proxy_network_test.py').write_text(s,encoding='utf-8')
