package dev.expertbridge.client;
import dev.expertbridge.api.*;
import dev.expertbridge.core.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.input.*;
import net.minecraft.network.chat.*;
import net.minecraft.resources.Identifier;
import java.util.*;
import java.util.function.*;

/** Generic arithmetic layout/sliced asset presentation. No consumer-specific game rules. */
final class StyledUiController {
    private final UUID session;private final BiConsumer<UiDocument.Node,String> submit;private final Predicate<String> enabled;
    private UiDocument document;private UiStyledWindow style;private Map<String,UiStyledLayout.Rect> boxes=Map.of();
    private final Map<String,RemotePreviewEditor> previews=new HashMap<>();private final Map<String,Double> values=new HashMap<>();
    private final Map<String,RemoteScrollList> lists=new HashMap<>();
    private final Map<String,AbstractWidget> nativeControls=new LinkedHashMap<>();
    AbstractWidget shortcutButton(String key) { return nativeControls.get(key); }
    private String dragging,focused;private boolean ready,layoutValid=true;private int width,height;
    StyledUiController(UUID session,UiDocument doc,BiConsumer<UiDocument.Node,String> submit,Predicate<String> enabled){this.session=session;this.submit=submit;this.enabled=enabled;update(doc);}
    void update(UiDocument doc){cancel();document=doc;style=(UiStyledWindow)doc.root().control();values.clear();
        for(var n:doc.root().children())if(n.control() instanceof UiDocument.Numeric numeric)values.put(n.key(),numeric.value());
        for(var key:List.copyOf(previews.keySet())){var n=doc.index().get(key);if(n==null||!(n.control() instanceof UiPreviewEditor))previews.remove(key).clear();
            else previews.get(key).acceptDocument((UiPreviewEditor)n.control());}
        if(lists.size()>64){lists.clear();}
        if(width>0)layout();
    }
    private void layout(){try{boxes=UiStyledLayout.evaluate(style,width,height);layoutValid=true;}catch(RuntimeException invalid){boxes=Map.of();layoutValid=false;}}
    void cancel(){lists.values().forEach(RemoteScrollList::cancel);dragging=null;previews.values().forEach(RemotePreviewEditor::cancel);nativeControls.values().forEach(w->{if(w instanceof NativeSlider slider)slider.cancelPointer();else if(w instanceof RemoteMap map)map.cancelPointer();});}
    void clear(){cancel();previews.values().forEach(RemotePreviewEditor::clear);previews.clear();lists.clear();nativeControls.clear();}
    void rejected(){update(document);}
    private boolean assets(){for(String text:document.surface()==UiDocument.Surface.HUD?List.<String>of():List.of(style.panel().texture(),style.button().texture())){var id=Identifier.parse(text);if(!ClientResourcePacks.ready(id.getNamespace())||!ClientResourcePacks.contains(id))return false;}
        for(var node:document.root().children())if(node.control() instanceof UiScrollList list&&list.buttonRows()!=null){var id=Identifier.parse(list.buttonRows().background().texture());if(!ClientResourcePacks.ready(id.getNamespace())||!ClientResourcePacks.contains(id))return false;}
        if(!style.font().isEmpty()){var id=Identifier.parse(style.font());if(!ClientResourcePacks.ready(id.getNamespace())||!ClientResourcePacks.contains(Identifier.fromNamespaceAndPath(id.getNamespace(),"font/"+id.getPath()+".json")))return false;}return true;}
    private Component text(String value){value=ClientUiKeyLabels.resolve(value,style.presentation().keyBindings());return style.font().isEmpty()?Component.literal(value):Component.literal(value).withStyle(Style.EMPTY.withFont(new FontDescription.Resource(Identifier.parse(style.font()))));}
    private void slice(GuiGraphics g,UiStyledWindow.Slice s,UiStyledLayout.Rect r){if(r==null)return;var id=Identifier.parse(s.texture());for(var b:UiStyledLayout.slices(s,r))g.blit(id,b.x(),b.y(),b.x()+b.width(),b.y()+b.height(),(float)b.u()/s.textureWidth(),(float)(b.u()+b.sourceWidth())/s.textureWidth(),(float)b.v()/s.textureHeight(),(float)(b.v()+b.sourceHeight())/s.textureHeight());}
    private UiPreviewEditor.Rect normalized(UiStyledLayout.Rect r,UiStyledLayout.Rect base,UiPreviewEditor.Rect fallback){if(r==null)return fallback;return new UiPreviewEditor.Rect((r.x()-base.x())/(double)base.width(),(r.y()-base.y())/(double)base.height(),r.width()/(double)base.width(),r.height()/(double)base.height());}
    private UiPreviewEditor resolved(String key,UiPreviewEditor e,UiStyledLayout.Rect base){
        var viewport=normalized(boxes.get(key+".viewport"),base,e.viewport());var canvas=e.canvas();
        if(canvas!=null)canvas=new UiPreviewEditor.Canvas(normalized(boxes.get(key+".canvas"),base,canvas.area()),canvas.u(),canvas.v(),canvas.width(),canvas.height(),canvas.divisions());
        var handles=new ArrayList<UiPreviewEditor.Handle>();for(var h:e.handles())handles.add(new UiPreviewEditor.Handle(h.parameter(),normalized(boxes.get(key+".handle."+h.parameter()),base,h.area()),h.axis(),h.minimum(),h.maximum(),h.step(),h.button()));
        return new UiPreviewEditor(e.actor(),e.profileHash(),e.parameters(),handles,viewport,canvas,e.rotateButton(),e.facingYaw(),e.viewRevision(),e.bodyView());
    }
    List<AbstractWidget> controls(int width,int height){
        if(this.width!=width||this.height!=height){cancel();this.width=width;this.height=height;layout();}
        var ordered=new ArrayList<AbstractWidget>();var wanted=new HashSet<String>();
        for(var n:document.root().children()){var r=boxes.get(n.key());if(r==null||r.width()<1||r.height()<1)continue;
            if (n.control() instanceof UiMap.Scene scene) {
                String key = n.key();
                var widget = nativeControls.get(key);
                if (!(widget instanceof RemoteMap)) {
                    widget = new RemoteMap(Minecraft.getInstance().font, value -> {
                        var current = document.index().get(key);
                        if (ready && current != null && enabled.test(key)) submit.accept(current, value);
                    });
                    nativeControls.put(key, widget);
                }
                ((RemoteMap) widget).update(scene, n.text(), n.action() != null, System.nanoTime() / 1_000_000);
                place(widget, r);
                widget.active = ready && enabled.test(key);
                wanted.add(key);
                ordered.add(widget);
                continue;
            }
            if (n.control() instanceof UiScrollList spec) {
                String nodeKey = n.key();
                var list = lists.computeIfAbsent(nodeKey, key -> new RemoteScrollList(key, spec));
                list.update(spec);
                list.layout(r);
                boolean active = ready && enabled.test(nodeKey);
                boolean plainLabel = style.font().isEmpty() && style.presentation().keyBindings().isEmpty();
                for (var row : list.rows()) {
                    String key = row.widgetKey();
                    String itemId = row.item().id();
                    var label = plainLabel ? row.label() : text(row.item().label());
                    var button = (Button) nativeControls.get(key);
                    if (button == null) {
                        button = Button.builder(label, clicked -> {
                            var current = document.index().get(nodeKey);
                            var view = lists.get(nodeKey);
                            if (ready && current != null && enabled.test(nodeKey) && view != null && view.accepts(itemId))
                                submit.accept(current, itemId);
                        }).bounds(0, 0, 1, 1).build();
                        nativeControls.put(key, button);
                    } else if (button.getMessage() != label) {
                        button.setMessage(label);
                    }
                    place(button, row.rect());
                    button.active = active && row.item().enabled();
                    wanted.add(key);
                    ordered.add(button);
                }
                continue;
            }
            if(n.kind()!=UiDocument.Kind.BUTTON&&!(n.control() instanceof UiDocument.Numeric))continue;
            String key=n.key();var widget=nativeControls.get(key);if(n.control() instanceof UiDocument.Numeric numeric){if(!(widget instanceof NativeSlider)){widget=new NativeSlider(key,numeric);nativeControls.put(key,widget);}((NativeSlider)widget).refresh(numeric);}else {if(!(widget instanceof Button)){widget=Button.builder(text(n.text()),b->{var current=document.index().get(key);if(ready&&current!=null&&enabled.test(key))activate(current);}).bounds(0,0,1,1).build();nativeControls.put(key,widget);}widget.setMessage(text(n.text()));}
            place(widget,r);widget.active=ready&&enabled.test(key);wanted.add(key);ordered.add(widget);
        }
        nativeControls.keySet().retainAll(wanted);return List.copyOf(ordered);
    }
    private static void place(AbstractWidget widget,UiStyledLayout.Rect r){widget.setX(r.x());widget.setY(r.y());widget.setWidth(Math.max(1,r.width()));widget.setHeight(Math.max(1,r.height()));}
    private final class NativeSlider extends AbstractSliderButton {
        private final String key;
        private UiDocument.Numeric range;
        private boolean pointer;
        private double pointerStart;

        NativeSlider(String key, UiDocument.Numeric range) {
            super(0, 0, 1, 1, Component.empty(),
                    (range.value() - range.minimum()) / (range.maximum() - range.minimum()));
            this.key = key;
            this.range = range;
            updateMessage();
        }

        void cancelPointer() {
            if (!pointer) return;
            pointer = false;
            if (key.equals(StyledUiController.this.dragging)) StyledUiController.this.dragging = null;
            value = pointerStart;
            applyValue();
            updateMessage();
        }

        void refresh(UiDocument.Numeric next) {
            if (range.minimum() != next.minimum() || range.maximum() != next.maximum()
                    || range.step() != next.step()) cancelPointer();
            range = next;
            if (!pointer)
                value = (values.getOrDefault(key, next.value()) - next.minimum()) / (next.maximum() - next.minimum());
            updateMessage();
        }
        protected void updateMessage(){if(key==null||range==null)return;var n=document.index().get(key);if(n!=null)setMessage(text(n.text().replace("%s",String.format(Locale.ROOT,"%."+style.digits().getOrDefault(key,2)+"f",selected()))));}
        private double selected(){return range.snap(range.minimum()+value*(range.maximum()-range.minimum()));}
        protected void applyValue(){if(range==null)return;double selected=selected();values.put(key,selected);String link=style.previewLinks().get(key);if(link!=null){String[] t=link.split(":",2);var p=previews.get(t[0]);if(p!=null)p.draft(t[1],selected);}}
        private void commit(){var n=document.index().get(key);if(ready&&n!=null&&enabled.test(key))submit.accept(n,Double.toString(selected()));}
        @Override public void onClick(MouseButtonEvent event, boolean twice) {
            pointerStart = value;
            pointer = true;
            StyledUiController.this.dragging = key;
            super.onClick(event, twice);
        }

        @Override public void setFocused(boolean focused) {
            if (!focused) cancelPointer();
            super.setFocused(focused);
        }

        @Override protected void onDrag(MouseButtonEvent event, double dx, double dy) {
            if (pointer && ready && active) super.onDrag(event, dx, dy);
        }

        @Override public void onRelease(MouseButtonEvent event) {
            super.onRelease(event);
            if (!pointer || !ready || !active || !enabled.test(key)) {
                cancelPointer();
                return;
            }
            pointer = false;
            StyledUiController.this.dragging = null;
            commit();
        }
        public boolean keyPressed(KeyEvent event){double before=value;boolean handled=super.keyPressed(event);if(value!=before)commit();return handled;}
    }
    void render(GuiGraphics g,int width,int height,int mx,int my,long now){
        if(this.width!=width||this.height!=height){cancel();this.width=width;this.height=height;layout();}
        ready=layoutValid&&assets();var font=Minecraft.getInstance().font;if(!ready){cancel();g.drawCenteredString(font,Component.literal("Required UI assets unavailable"),width/2,height/2,0xffffa6a6);return;}
        if(style.presentation().backdrop()!=0)g.fill(0,0,width,height,style.presentation().backdrop());
        slice(g,style.panel(),boxes.get("$panel"));var title=boxes.get("$title");if(title!=null)g.drawCenteredString(font,text(document.root().text()),title.x()+title.width()/2,title.y(),style.palette().title());
        // Preview first, so ordinary widgets and their hover state remain above it.
        for(var n:document.root().children())if(n.control() instanceof UiPreviewEditor e){var r=boxes.get(n.key());if(r==null||r.width()<1||r.height()<1)continue;
            UiPreviewEditor resolved;try{resolved=resolved(n.key(),e,r);}catch(RuntimeException invalid){ready=false;cancel();return;}var preview=previews.computeIfAbsent(n.key(),k->new RemotePreviewEditor(session,k,resolved));preview.update(resolved);
            String divisions=style.previewLinks().get("$"+n.key()+".divisions"),active=style.previewLinks().get("$"+n.key()+".enabled");
            if(divisions!=null&&active!=null){Double d=preview.draft(divisions.split(":",2)[1]),a=preview.draft(active.split(":",2)[1]);if(d!=null&&a!=null)preview.canvasDecor((int)Math.round(d),a!=0,style.palette().canvasActive(),style.palette().canvasInactive(),style.palette().canvasLines());}
            preview.render(g,r.x(),r.y(),r.width(),r.height(),now,enabled.test(n.key()));}
        for(var link:style.previewLinks().entrySet())if(values.containsKey(link.getKey())&&!link.getKey().equals(dragging)){
            String[] target=link.getValue().split(":",2);var preview=previews.get(target[0]);if(preview!=null){Double value=preview.draft(target[1]);if(value!=null)values.put(link.getKey(),value);}}
        for(var n:document.root().children()){
            var r=boxes.get(n.key());if(r==null||r.width()<1||r.height()<1||n.kind()==UiDocument.Kind.PREVIEW_EDITOR)continue;
            boolean hover=r.hit(mx,my)||nativeControls.containsKey(n.key())&&nativeControls.get(n.key()).isFocused(),active=enabled.test(n.key());int color=!active?style.palette().disabled():hover?style.palette().hover():style.palette().text();
            if (n.kind() == UiDocument.Kind.MAP) {
                var widget = nativeControls.get(n.key());
                if (widget instanceof RemoteMap map) {
                    map.active = active;
                    map.render(g, mx, my, 0);
                }
                continue;
            }
            if (n.control() instanceof UiScrollList spec) {
                var list = lists.computeIfAbsent(n.key(), key -> new RemoteScrollList(key, spec));
                list.update(spec);
                list.render(g, r, mx, my, active, nativeControls);
                continue;
            }
            if(n.kind()==UiDocument.Kind.PROGRESS){float fraction=Float.parseFloat(n.text());g.fill(r.x(),r.y(),r.x()+r.width(),r.y()+r.height(),style.palette().track());g.fill(r.x(),r.y(),r.x()+Math.round(r.width()*fraction),r.y()+r.height(),style.palette().fill());continue;}
            var decoration=style.presentation().widgets().get(n.key());if(active&&decoration!=null&&decoration.color()!=0)color=decoration.color();
            if(n.kind()==UiDocument.Kind.TEXT&&decoration!=null){
                if(!decoration.flowAfter().isEmpty()){var source=boxes.get(decoration.flowAfter());var node=document.index().get(decoration.flowAfter());var sourceStyle=style.presentation().widgets().get(decoration.flowAfter());var panel=boxes.get("$panel");if(source!=null&&node!=null&&sourceStyle!=null&&panel!=null){int next=source.y()+(sourceStyle.wrap()?font.split(text(node.text()),Math.max(1,source.width())).size():1)*sourceStyle.lineHeight()+decoration.flowGap();r=new UiStyledLayout.Rect(r.x(),next,r.width(),Math.max(0,panel.y()+panel.height()-decoration.flowBottomInset()-next));}}
                String content=n.text();String source=style.presentation().rangeLabels().get(n.key());if(source!=null&&lists.containsKey(source))content=lists.get(source).range();drawText(g,content,r,decoration,decoration.color()==0?style.palette().hint():decoration.color());continue;}
            if(n.kind()==UiDocument.Kind.TEXT){int row=0;for(var line:font.split(text(n.text()),r.width())){if(row+9>r.height())break;g.drawString(font,line,r.x(),r.y()+row,style.palette().hint());row+=10;}continue;}
            if(hover&&dragging==null&&!n.tooltip().isEmpty())g.setTooltipForNextFrame(font,text(n.tooltip()),mx,my);
            if(decoration==null||decoration.background()==UiWidgetPresentation.Background.BUTTON)slice(g,style.button(),r);else if(decoration.background()==UiWidgetPresentation.Background.PANEL)slice(g,style.panel(),r);
            if(decoration!=null&&decoration.underline()!=0)g.fill(r.x()+12,r.y()+r.height()-3,r.x()+r.width()-12,r.y()+r.height()-2,decoration.underline());
            if(n.control() instanceof UiDocument.Numeric numeric){double value=values.get(n.key());String label=n.text().replace("%s",String.format(Locale.ROOT,"%."+style.digits().getOrDefault(n.key(),2)+"f",value));
                float fit=Math.min(1F,(r.width()-24F)/Math.max(1,font.width(text(label))));g.pose().pushMatrix();g.pose().translate(r.x()+r.width()/2F,r.y()+4);g.pose().scale(fit,fit);g.drawCenteredString(font,text(label),0,0,color);g.pose().popMatrix();
                int left=r.x()+12,right=r.x()+r.width()-12,top=r.y()+r.height()-5,at=left+(int)Math.round((value-numeric.minimum())/(numeric.maximum()-numeric.minimum())*(right-left));
                g.fill(left,top,right,top+1,style.palette().track());g.fill(left,top,at,top+1,style.palette().fill());g.fill(at-1,top-1,at+1,top+2,style.palette().thumb());
            }else if(decoration!=null)drawText(g,n.text(),new UiStyledLayout.Rect(r.x()+6,r.y()+(r.height()-8)/2,r.width()-12,10),decoration,color);
            else g.drawCenteredString(font,text(n.text()),r.x()+r.width()/2,r.y()+(r.height()-8)/2,color);
        }
        if(dragging==null)for(var hint:style.tooltips().entrySet()){var r=boxes.get(hint.getKey());if(r!=null&&r.hit(mx,my))g.setTooltipForNextFrame(font,text(hint.getValue()),mx,my);}
    }
    private void drawText(GuiGraphics g,String value,UiStyledLayout.Rect r,UiWidgetPresentation.Widget w,int color){
        var font=Minecraft.getInstance().font;var content=text(value);
        if(w.ellipsisPadding()>=0&&font.width(content)>r.width())content=text(font.plainSubstrByWidth(value,Math.max(0,r.width()-w.ellipsisPadding()))+"…");
        if(w.wrap()){var lines=font.split(content,r.width());int y=r.y()+(w.centerVertically()?Math.max(0,(r.height()-lines.size()*w.lineHeight())/2):0);for(var line:lines){if(y+8>r.y()+r.height())break;int x=w.alignment()==UiWidgetPresentation.Alignment.CENTER?r.x()+(r.width()-font.width(line))/2:r.x();g.drawString(font,line,x,y,color);y+=w.lineHeight();}return;}
        float fit=w.fit()?Math.min(1F,r.width()/(float)Math.max(1,font.width(content))):1F;g.pose().pushMatrix();g.pose().translate(w.alignment()==UiWidgetPresentation.Alignment.CENTER?r.x()+r.width()/2F:r.x(),r.y());g.pose().scale(fit,fit);if(w.alignment()==UiWidgetPresentation.Alignment.CENTER)g.drawCenteredString(font,content,0,0,color);else g.drawString(font,content,0,0,color);g.pose().popMatrix();
    }
    boolean controlsChangedDuringRender(boolean wasReady) {
        return ready != wasReady || !style.previewLinks().isEmpty();
    }

    boolean ready() { return ready; }
    boolean closeKey(int key){return ClientUiKeyLabels.closeKey(style.presentation().closeBinding(),key);}
    private void activate(UiDocument.Node node){String link=style.previewLinks().get(node.key());if(link!=null){String[] t=link.split(":",2);var p=previews.get(t[0]);if(p!=null){Double v=p.draft(t[1]);if(v!=null&&(v==0||v==1))p.draft(t[1],v==0?1:0);}}if(node.control() instanceof UiLocalFolder folder&&!ClientLocalFolders.open(folder))return;submit.accept(node,"");}
    boolean wheel(double x,double y,double amount){
        if (ready) {
            for (var widget : nativeControls.values())
                if (widget instanceof RemoteMap map && map.scroll(x, y, amount)) return true;
            for (var list : lists.values()) if (list.wheel(x,y,amount)) return true;
        }
        return true;
    }
    boolean click(double x,double y,int button){if(!ready)return true;
        var nodes=new ArrayList<>(document.root().children());Collections.reverse(nodes);
        for(var n:nodes){var r=boxes.get(n.key());if(r==null||!r.hit(x,y)||!enabled.test(n.key()))continue;
            focused=n.kind()==UiDocument.Kind.PREVIEW_EDITOR?null:n.key();
            if(n.control() instanceof UiScrollList){var list=lists.get(n.key());if(list!=null){list.click(x,y,button);if(list.dragging())dragging=n.key();}return true;}
            if(n.kind()==UiDocument.Kind.PREVIEW_EDITOR){var p=previews.get(n.key());if(p!=null&&p.click(x,y,button)){dragging=n.key();return true;}}
            else if(button==0&&(n.control() instanceof UiDocument.Numeric||n.kind()==UiDocument.Kind.BUTTON))return true;}

        return true;
    }
    boolean drag(double x,double y,int button,double dx,double dy){if(dragging==null||nativeControls.get(dragging) instanceof NativeSlider)return true;var n=document.index().get(dragging);
        if(lists.containsKey(dragging)){lists.get(dragging).drag(y,button);return true;}
        if(n.control() instanceof UiDocument.Numeric numeric&&button==0){var r=boxes.get(dragging);double value=numeric.snap(numeric.minimum()+Math.clamp((x-r.x()-4)/(r.width()-8.0),0,1)*(numeric.maximum()-numeric.minimum()));values.put(dragging,value);
            String link=style.previewLinks().get(dragging);if(link!=null){String[] t=link.split(":",2);var p=previews.get(t[0]);if(p!=null)p.draft(t[1],value);}}
        else if(previews.containsKey(dragging))previews.get(dragging).move(x,y,button,dx,dy);return true;
    }
    boolean release(double x,double y,int button){if(dragging==null||nativeControls.get(dragging) instanceof NativeSlider)return true;var n=document.index().get(dragging);
        if(lists.containsKey(dragging)){var list=lists.get(dragging);list.release(button);if(!list.dragging())dragging=null;return true;}
        if(n.control() instanceof UiDocument.Numeric&&button==0){drag(x,y,button,0,0);String key=dragging;dragging=null;submit.accept(n,Double.toString(values.get(key)));}
        else if(previews.containsKey(dragging)){var p=previews.get(dragging);var value=p.release(x,y,button);if(!p.dragging())dragging=null;value.ifPresent(v->submit.accept(n,v));}return true;
    }
}
