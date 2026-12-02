package dev.expertbridge.client;
import dev.expertbridge.api.*;
import dev.expertbridge.core.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import java.util.*;
/** Local scrolled viewport; server validates selected IDs against immutable document revision. */
final class RemoteScrollList {
 private UiScrollList spec;private final UiScrollState state;private UiStyledLayout.Rect bounds;
 RemoteScrollList(UiScrollList spec){this.spec=spec;state=new UiScrollState(spec);}
 void update(UiScrollList value){state.update(value);spec=value;}
 String range(){return spec.items().isEmpty()?"0 / 0":(state.scroll()+1)+"–"+Math.min(spec.items().size(),state.scroll()+state.rows())+" / "+spec.items().size();}
 void cancel(){state.cancel();}boolean dragging(){return state.dragging();}
 void layout(UiStyledLayout.Rect r){bounds=r;state.layout(r.height());}
 List<UiScrollState.Row> rows(){return bounds==null?List.of():state.visibleRows(bounds);}

 boolean accepts(String id){return spec.accepts(id)&&rows().stream().anyMatch(r->r.item().id().equals(id));}
 void render(GuiGraphics g,UiStyledLayout.Rect r,int mx,int my,boolean enabled,Set<String> focused){layout(r);var font=Minecraft.getInstance().font;var c=spec.colors();
  for(int row=0;row<state.rows();row++){int y=r.y()+row*state.rowHeight();if(spec.buttonRows()==null&&spec.separators())g.fill(r.x()+6,y+state.rowHeight()-1,r.x()+r.width()-18,y+state.rowHeight(),c.separator());int index=state.scroll()+row;if(index>=spec.items().size())continue;var item=spec.items().get(index);boolean hover=(spec.buttonRows()==null?mx>=r.x()+4&&mx<r.x()+r.width()-14&&my>=y&&my<y+state.rowHeight():mx>=r.x()&&mx<r.x()+r.width()&&my>=y&&my<y+spec.buttonRows().height())||focused.contains(item.id());
   if(spec.buttonRows()!=null){var slice=spec.buttonRows().background();var id=net.minecraft.resources.Identifier.parse(slice.texture());for(var b:UiStyledLayout.slices(slice,new UiStyledLayout.Rect(r.x(),y,r.width(),spec.buttonRows().height())))g.blit(id,b.x(),b.y(),b.x()+b.width(),b.y()+b.height(),(float)b.u()/slice.textureWidth(),(float)(b.u()+b.sourceWidth())/slice.textureWidth(),(float)b.v()/slice.textureHeight(),(float)(b.v()+b.sourceHeight())/slice.textureHeight());}
   if(hover&&spec.buttonRows()==null){g.fill(r.x()+4,y,r.x()+r.width()-14,y+state.rowHeight()-1,c.hoverFill());g.fill(r.x()+4,y+2,r.x()+6,y+state.rowHeight()-3,c.hoverBar());if(!item.tooltip().isEmpty())g.setTooltipForNextFrame(font,Component.literal(item.tooltip()),mx,my);}
   String label=item.label();int available=r.width()-32;if(spec.buttonRows()==null&&font.width(label)>available)label=font.plainSubstrByWidth(label,Math.max(0,available-10))+"…";
   int color=!enabled||!item.enabled()?c.disabled():item.selected()?c.selected():hover?c.hover():c.text();g.drawCenteredString(font,Component.literal(label),spec.buttonRows()==null?r.x()+4+(r.width()-18)/2:r.x()+r.width()/2,y+((spec.buttonRows()==null?state.rowHeight():spec.buttonRows().height())-8)/2,color);
  }
  if(spec.buttonRows()==null&&state.overflow()){int x=r.x()+r.width()-7;g.fill(x,r.y(),x+3,r.y()+state.visibleHeight(),c.track());g.fill(x,r.y()+state.thumbTop(),x+3,r.y()+state.thumbTop()+state.thumbHeight(),c.thumb());}
 }
 Optional<String> click(double x,double y,int button){if(bounds!=null&&button==0&&bounds.hit(x,y)&&spec.buttonRows()==null&&state.overflow()&&x>=bounds.x()+bounds.width()-12)state.begin(y-bounds.y());return Optional.empty();}
 void drag(double y,int button){if(button==0&&bounds!=null)state.drag(y-bounds.y());}
 void release(int button){if(button==0)state.cancel();}
 boolean wheel(double x,double y,double amount){if(bounds==null||!bounds.hit(x,y)&&(spec.buttonRows()==null||!spec.buttonRows().wholeWindowWheel()))return false;state.wheel(amount);return true;}
}
