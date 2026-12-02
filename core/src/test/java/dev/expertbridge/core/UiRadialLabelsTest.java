package dev.expertbridge.core;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class UiRadialLabelsTest {
    static int width(String text){int n=0;for(int cp:text.codePoints().toArray())n+=cp==' '?4:cp=='i'||cp=='l'?2:cp=='t'?4:6;return n;}
    @Test void nativeScreenshotWordsRemainWhole(){
        for(int d:new int[]{145,158,220}){
            var animations=UiRadialLabels.layout("Animations",d,0,5,.18,.49,UiRadialLabelsTest::width);
            var appearance=UiRadialLabels.layout("Appearance",d,3,5,.18,.49,UiRadialLabelsTest::width);
            assertEquals(List.of("Animations"),animations.lines());
            assertEquals(List.of("Appearance"),appearance.lines());
            assertTrue(animations.scale()>=.65);assertTrue(appearance.scale()>=.65);
        }
    }
    @Test void wordWrapUsesSpacesAndStaysInsideWedge(){
        for(int d:new int[]{64,96,145,158,220,320})for(int count=2;count<=12;count++)for(int sector=0;sector<count;sector++){
            var p=UiRadialLabels.layout("Hold Carry",d,sector,count,.18,.49,UiRadialLabelsTest::width);
            assertTrue(p.lines().size()<=2);
            assertTrue(UiRadialLabels.fits(p.lines(),Math.max(0,p.scale()-1e-6),d,sector,count,.18,.49,p.x(),p.y(),UiRadialLabelsTest::width));
            if(p.lines().stream().noneMatch(s->s.endsWith("…"))&&!p.lines().isEmpty())assertEquals("Hold Carry",String.join(" ",p.lines()));
        }
    }
    @Test void oversizedUnicodeLabelsAreExplicitlyClippedNotOrphanWrapped(){
        var p=UiRadialLabels.layout("ОченьДлинноеНеразрывноеНазвание😀".repeat(3),145,0,5,.18,.49,UiRadialLabelsTest::width);
        assertEquals(1,p.lines().size());assertTrue(p.lines().getFirst().endsWith("…"));
        assertFalse(p.lines().getFirst().matches(".*[\\uD800-\\uDBFF]…"));
        assertThrows(IllegalArgumentException.class,()->UiRadialLabels.layout("x",145,0,1,.18,.49,UiRadialLabelsTest::width));
    }
    @Test void labelsDoNotChangeSectorInputGeometry(){
        assertEquals(List.of(),UiRadialLabels.layout(" ",145,0,5,.18,.49,UiRadialLabelsTest::width).lines());
        for(int i=0;i<5;i++){var p=UiRadialLabels.layout("Touch",145,i,5,.18,.49,UiRadialLabelsTest::width);assertEquals(i,UiRadialHold.sector(p.x(),p.y(),0,0,145,5,.18,.49));}
    }
}