package dev.expertbridge.core;
import dev.expertbridge.api.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class HudServiceTest {
 private UiDocument hud(String owner,String text){return new UiDocument(new ActionId(owner+":hud"),UiDocument.SCHEMA,UiDocument.Node.leaf("text",UiDocument.Kind.TEXT,new UiDocument.Bounds(10,10,100,10),text),UiDocument.Surface.HUD);}
 @Test void ownersCoexistAndCleanupRestoresOnlyOwnLayers(){var sent=new ArrayList<Wire.Packet>();var player=UUID.randomUUID();var service=new ServerUis(p->true,(p,b)->sent.add(Wire.decode(b)),()->0L,e->{throw e;});service.negotiate(player,1);var one=service.register("one");var two=service.register("two");assertTrue(one.hud(player,hud("one","A")));assertTrue(two.hud(player,hud("two","B")));int before=sent.size();assertTrue(one.hud(player,hud("one","A")));assertEquals(before,sent.size());one.close();assertInstanceOf(Wire.UiClose.class,sent.getLast());assertTrue(two.hud(player,hud("two","C")));assertThrows(IllegalStateException.class,()->one.hud(player,hud("one","D")));two.close();}
 @Test void hudCannotCaptureInputOrSmuggleInvalidProgress(){var player=UUID.randomUUID();var service=new ServerUis(p->true,(p,b)->{},()->0L,e->{throw e;});service.negotiate(player,1);var owner=service.register("one");var button=new UiDocument.Node("button",UiDocument.Kind.BUTTON,new UiDocument.Bounds(0,0,10,10),"button",new ActionId("one:click"),true,List.of());assertThrows(IllegalArgumentException.class,()->owner.hud(player,new UiDocument(new ActionId("one:hud"),UiDocument.SCHEMA,button,UiDocument.Surface.HUD)));assertThrows(IllegalArgumentException.class,()->UiDocument.Node.leaf("progress",UiDocument.Kind.PROGRESS,new UiDocument.Bounds(0,0,10,10),"NaN"));}
}
