package dev.expertbridge.core;
import dev.expertbridge.api.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class UiScrollButtonGeometryTest {
 private UiScrollList spec(boolean buttonRows){var items=new ArrayList<UiScrollList.Item>();for(int i=0;i<12;i++)items.add(new UiScrollList.Item("item"+i,"Name "+i,"",true,false));var slice=new UiStyledWindow.Slice("test:textures/panel.png",16,16,0,0,16,16,2,2,2,2,2);return new UiScrollList(items,24,4,0,1,0,!buttonRows,new UiScrollList.Colors(0,0,0,0,0,0,0,0,0),buttonRows?new UiScrollList.ButtonRows(slice,21,true):null);}
 @Test void nativeButtonsUseSourceFullWidthAndInertGap(){var s=new UiScrollState(spec(true));for(int rows=1;rows<=4;rows++){var bounds=new UiStyledLayout.Rect(23,61,254,rows*24);s.layout(bounds.height());assertEquals(rows,s.rows());var actual=s.visibleRows(bounds);assertEquals(rows,actual.size());for(int i=0;i<rows;i++){var r=actual.get(i).rect();assertEquals(new UiStyledLayout.Rect(23,61+i*24,254,21),r);assertTrue(r.hit(23,61+i*24));assertTrue(r.hit(276.99,81.99+i*24));assertFalse(r.hit(277,61+i*24));assertFalse(r.hit(23,82+i*24));}}}
 @Test void oldCatalogInsetsRemainExactAndLocalScrollRebuildsVisibleIds(){var s=new UiScrollState(spec(false));var bounds=new UiStyledLayout.Rect(22,62,256,96);s.layout(96);assertEquals(new UiStyledLayout.Rect(26,62,238,24),s.visibleRows(bounds).getFirst().rect());s.wheel(-1);assertEquals("item1",s.visibleRows(bounds).getFirst().item().id());s.wheel(-100);assertEquals("item2",s.visibleRows(bounds).getFirst().item().id());s.wheel(Double.NaN);assertEquals(2,s.scroll());for(int i=0;i<30;i++)s.wheel(-1);assertEquals(8,s.scroll());}
}
