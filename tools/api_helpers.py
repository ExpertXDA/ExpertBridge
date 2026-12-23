exec(open(__file__.replace('api_helpers.py','create_project.py'),encoding='utf-8-sig').read().split("put('api/build.gradle'")[0])
put('api/src/main/java/dev/expertbridge/api/Subscription.java',r'''
package dev.expertbridge.api;
@FunctionalInterface
public interface Subscription extends AutoCloseable { @Override void close(); }
''')
put('api/src/main/java/dev/expertbridge/api/ActionHandle.java',r'''
package dev.expertbridge.api;
import java.util.*;
import java.util.function.Consumer;
/** Convenient owner-scoped lifetime. Close on plugin disable, on the platform server thread. */
public final class ActionHandle implements AutoCloseable {
 private final ExpertBridgeApi api;private ActionDefinition definition;private boolean closed;private final List<Subscription> subscriptions=new ArrayList<>();
 ActionHandle(ExpertBridgeApi api,ActionDefinition definition){this.api=api;this.definition=definition;api.register(definition);}
 public ActionId id(){return definition.id();}
 private void open(){if(closed)throw new IllegalStateException("Action is closed: "+id());}
 public ActionHandle grant(UUID player){open();api.availability(player,id(),true);return this;}
 public ActionHandle revoke(UUID player){open();api.availability(player,id(),false);return this;}
 public ActionHandle update(ActionDefinition next){open();if(!next.id().equals(id()))throw new IllegalArgumentException("Stable action ID cannot change");api.update(next);definition=next;return this;}
 public Subscription onInput(Consumer<InputEvent> listener){open();var s=api.onInput(e->{if(e.action().equals(id()))listener.accept(e);});subscriptions.add(s);return ()->{s.close();subscriptions.remove(s);};}
 @Override public void close(){if(closed)return;for(var s:List.copyOf(subscriptions))s.close();subscriptions.clear();api.unregister(id());closed=true;}
}
''')
p=ROOT/'api/src/main/java/dev/expertbridge/api/ExpertBridgeApi.java';s=p.read_text().replace('AutoCloseable onInput','Subscription onInput').replace('AutoCloseable onSession','Subscription onSession').replace(' void register(ActionDefinition action);',' default ActionHandle action(ActionDefinition action){return new ActionHandle(this,action);}\n void register(ActionDefinition action);');p.write_text(s)
for file in ['core/src/main/java/dev/expertbridge/core/BridgeServer.java','core/src/main/java/dev/expertbridge/core/RemoteApi.java']:
 p=ROOT/file;p.write_text(p.read_text().replace('AutoCloseable onInput','Subscription onInput').replace('AutoCloseable onSession','Subscription onSession'))
p=ROOT/'api/src/main/java/dev/expertbridge/api/BridgeServices.java';s=p.read_text().replace(' public static Optional<ExpertBridgeApi> current()', ' public static ExpertBridgeApi require(){return current().orElseThrow(()->new IllegalStateException("ExpertBridge server service is not running"));}\n public static Optional<ExpertBridgeApi> current()');p.write_text(s)
