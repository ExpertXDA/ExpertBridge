package dev.expertbridge.core;
import dev.expertbridge.api.UiScrollList;
import java.util.*;
/** Pure bounded viewport/scroll lifecycle. No network action is emitted by scrolling. */
public final class UiScrollState {
 private UiScrollList spec;private int scroll,rows=1,height,rowHeight;private boolean dragging;
 public UiScrollState(UiScrollList spec){this.spec=spec;scroll=spec.scroll();}
 public void update(UiScrollList next){if(next.equals(spec))return;dragging=false;if(next.resetToken()!=spec.resetToken())scroll=next.scroll();spec=next;clamp();}
 public void layout(int height){this.height=Math.max(1,height);rowHeight=Math.max(spec.minimumRowHeight(),this.height/spec.maximumRows());rows=Math.max(1,Math.min(spec.maximumRows(),this.height/rowHeight));clamp();}
 private void clamp(){scroll=Math.clamp(scroll,0,Math.max(0,spec.items().size()-rows));}
 public record Row(UiScrollList.Item item,UiStyledLayout.Rect rect){}
 public List<Row> visibleRows(UiStyledLayout.Rect bounds){var out=new ArrayList<Row>();for(int row=0;row<rows;row++){int index=scroll+row;if(index>=spec.items().size())break;int x=bounds.x()+(spec.buttonRows()==null?4:0),width=bounds.width()-(spec.buttonRows()==null?18:0),height=spec.buttonRows()==null?rowHeight:spec.buttonRows().height();out.add(new Row(spec.items().get(index),new UiStyledLayout.Rect(x,bounds.y()+row*rowHeight,width,height)));}return List.copyOf(out);}
 public int scroll(){return scroll;}public int rows(){return rows;}public int rowHeight(){return rowHeight;}public int visibleHeight(){return rows*rowHeight;}
 public int thumbHeight(){return Math.min(visibleHeight(),Math.max(12,visibleHeight()*rows/Math.max(rows,spec.items().size())));}
 public int thumbTop(){return (visibleHeight()-thumbHeight())*scroll/Math.max(1,spec.items().size()-rows);}
 public boolean overflow(){return spec.items().size()>rows;}public boolean dragging(){return dragging;}
 public void wheel(double amount){if(Double.isFinite(amount)){scroll-=(int)Math.signum(amount);clamp();}}
 public void begin(double y){if(overflow()){dragging=true;drag(y);}}
 public void drag(double y){if(dragging&&Double.isFinite(y)){double f=(y-thumbHeight()/2D)/Math.max(1,visibleHeight()-thumbHeight());scroll=(int)Math.round(Math.clamp(f,0,1)*Math.max(0,spec.items().size()-rows));clamp();}}
 public void cancel(){dragging=false;}
}
