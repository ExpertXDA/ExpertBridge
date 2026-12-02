package dev.expertbridge.client;
import dev.expertbridge.api.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PeerSyncPositionTest {
 @Test void selectsOnlyTheExactCurrentFollowerAndScene(){
  UUID scene=UUID.randomUUID(),first=UUID.randomUUID(),second=UUID.randomUUID();var a=new AvatarContacts.BindingRef(UUID.randomUUID(),first,"a".repeat(64),1);var b=new AvatarContacts.BindingRef(UUID.randomUUID(),second,"b".repeat(64),1);var point=new AvatarConstraints.Point(-.26,-60,.5);var state=new AvatarConstraints.State(10,30,1,.3f,point);var grant=new AvatarConstraints.Grant(UUID.randomUUID(),scene,new ActionId("test:sync"),a,b,AvatarConstraints.Kind.PROGRAMMABLE,new AvatarConstraints.Point(100,20,10),0,3,1000,state);
  assertSame(point,PeerSyncPosition.select(grant,second,scene));assertNull(PeerSyncPosition.select(grant,first,scene));assertNull(PeerSyncPosition.select(grant,second,UUID.randomUUID()));assertNull(PeerSyncPosition.select(null,second,scene));
 }
}
