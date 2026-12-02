package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class UiStyledLayoutTest {
 private UiStyledWindow style(){var slice=new UiStyledWindow.Slice("demo:textures/panel.png",1402,1122,0,0,1402,1122,224,224,224,224,32);return new UiStyledWindow(List.of(new UiStyledWindow.Variable("w","min(430,W-16)"),new UiStyledWindow.Variable("left","round(fmul(w,0.34))")),List.of(new UiStyledWindow.Box("$panel","floor((W-w)/2)","12","w","286")),slice,slice,Map.of(),Map.of(),"",new UiStyledWindow.Palette(-1,-1,-1,-1,-1,-1,-1,-1));}
 @Test void arithmeticIsBoundedAndReferencesOnlyEarlierVariables(){assertEquals(146,UiStyledLayout.evaluate(style(),854,480).get("$panel").width()==430?UiStyledLayout.number("round(fmul(430,0.34))",Map.of()):0);for(String invalid:List.of("1/0","NaN","unknown","system(1)","(1+2","1000000*1000000"))assertThrows(IllegalArgumentException.class,()->UiStyledLayout.number(invalid,Map.of()),invalid);assertEquals(11,UiStyledLayout.number("floor((W-16)/2)",Map.of("W",38D)));}
 @Test void nineSliceMatchesSourceForAllNormalWindowSizes(){var panel=style().panel();var bar=new UiStyledWindow.Slice("demo:textures/bar.png",1983,793,110,245,1765,250,150,150,0,0,-1);
  for(int w=1;w<=640;w+=7)for(int h=1;h<=320;h+=11){var p=UiStyledLayout.slices(panel,new UiStyledLayout.Rect(13,17,w,h));int e=Math.min(32,Math.min(w,h)/2);long area=p.stream().mapToLong(b->(long)b.width()*b.height()).sum();assertEquals((long)w*h,area);assertTrue(p.size()<=9);if(e>0){assertEquals(224,p.getFirst().sourceWidth());assertEquals(e,p.getFirst().width());}
   var b=UiStyledLayout.slices(bar,new UiStyledLayout.Rect(13,17,w,h));int cap=Math.min(w/2,Math.max(1,Math.round(h*150F/250F)));assertEquals((long)w*h,b.stream().mapToLong(x->(long)x.width()*x.height()).sum());if(cap>0){assertEquals(new UiStyledLayout.Blit(13,17,cap,h,110,245,150,250),b.getFirst());assertEquals(1725,b.getLast().u());}}
 }
 @Test void styleWireRequiresSchema27AndRootOnly(){var root=UiNodes.node("root",UiDocument.Kind.PANEL).styledWindow(style()).add(UiNodes.node("apply",UiDocument.Kind.BUTTON).action(new ActionId("demo:apply")).build()).build();var doc=new UiDocument(new ActionId("demo:ui"),27,root);UiSupport.validate(doc);var snap=new UiWire.Snapshot(UUID.randomUUID(),1,1,doc);assertEquals(snap,UiWire.decode(UiWire.encode(snap)));assertEquals(27,doc.minimumSchema());assertThrows(IllegalArgumentException.class,()->new UiDocument(doc.template(),26,root));assertThrows(IllegalArgumentException.class,()->UiWire.encode(snap,26));}
}
