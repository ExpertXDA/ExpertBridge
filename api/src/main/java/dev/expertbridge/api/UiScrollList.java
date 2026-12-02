package dev.expertbridge.api;
import java.util.*;
/** Bounded local scroll/drag list. Selection emits the exact enabled item ID. */
public record UiScrollList(List<Item> items,int minimumRowHeight,int maximumRows,int scroll,long generation,long resetToken,boolean separators,Colors colors,ButtonRows buttonRows) implements UiDocument.Control {
 public record ButtonRows(UiStyledWindow.Slice background,int height,boolean wholeWindowWheel){public ButtonRows{Objects.requireNonNull(background);if(height<8||height>128)throw new IllegalArgumentException("Button row height");}}
 public UiScrollList(List<Item> items,int row,int rows,int scroll,long generation,long resetToken,boolean separators,Colors colors){this(items,row,rows,scroll,generation,resetToken,separators,colors,null);}
 public UiScrollList(List<Item> items,int row,int rows,int scroll,long generation,Colors colors){this(items,row,rows,scroll,generation,0,true,colors);}
 public record Item(String id,String label,String tooltip,boolean enabled,boolean selected){public Item{if(id==null||!id.matches("[a-zA-Z0-9_.:-]{1,96}")||label==null||label.length()>512||tooltip==null||tooltip.length()>1024)throw new IllegalArgumentException("List item");}}
 public record Colors(int text,int hover,int disabled,int selected,int hoverFill,int hoverBar,int separator,int track,int thumb){}
 public UiScrollList{items=List.copyOf(items);Objects.requireNonNull(colors);if(buttonRows!=null&&buttonRows.height()>minimumRowHeight)throw new IllegalArgumentException("Button exceeds row stride");if(items.size()>256||minimumRowHeight<8||minimumRowHeight>128||maximumRows<1||maximumRows>32||scroll<0||scroll>256||generation<0)throw new IllegalArgumentException("Scroll list bounds");var ids=new HashSet<String>();for(var item:items)if(!ids.add(item.id()))throw new IllegalArgumentException("Duplicate list item");}
 public boolean accepts(String value){return items.stream().anyMatch(i->i.enabled()&&i.id().equals(value));}
}
