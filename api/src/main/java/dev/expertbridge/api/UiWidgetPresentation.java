package dev.expertbridge.api;
import java.util.*;
/** Schema-28 bounded presentation for existing widgets; no executable commands. */
public record UiWidgetPresentation(int backdrop,Map<String,Widget> widgets,Map<String,String> rangeLabels,Map<String,ActionId> keyBindings,ActionId closeBinding,HudVisibility hudVisibility){
 public enum HudVisibility{STANDARD,IN_WORLD}
 public UiWidgetPresentation(int backdrop,Map<String,Widget> widgets,Map<String,String> rangeLabels,Map<String,ActionId> keyBindings,ActionId closeBinding){this(backdrop,widgets,rangeLabels,keyBindings,closeBinding,HudVisibility.STANDARD);}
 public UiWidgetPresentation(int backdrop,Map<String,Widget> widgets,Map<String,String> rangeLabels){this(backdrop,widgets,rangeLabels,Map.of(),null);}
 public boolean extended(){return hudVisibility!=HudVisibility.STANDARD||closeBinding!=null||!keyBindings.isEmpty()||widgets.values().stream().anyMatch(w->w.ellipsisPadding()>=0||!w.flowAfter().isEmpty()||w.centerVertically());}
 public enum Background{BUTTON,PANEL,NONE}
 public enum Alignment{LEFT,CENTER}
 public record Widget(Background background,Alignment alignment,boolean fit,boolean wrap,int lineHeight,int color,int underline,int ellipsisPadding,String flowAfter,int flowGap,int flowBottomInset,boolean centerVertically){
  public Widget(Background background,Alignment alignment,boolean fit,boolean wrap,int lineHeight,int color,int underline,int ellipsisPadding,String flowAfter,int flowGap,int flowBottomInset){this(background,alignment,fit,wrap,lineHeight,color,underline,ellipsisPadding,flowAfter,flowGap,flowBottomInset,false);}
  public Widget(Background background,Alignment alignment,boolean fit,boolean wrap,int lineHeight,int color,int underline,int ellipsisPadding){this(background,alignment,fit,wrap,lineHeight,color,underline,ellipsisPadding,"",0,0);}
  public Widget(Background background,Alignment alignment,boolean fit,boolean wrap,int lineHeight,int color,int underline){this(background,alignment,fit,wrap,lineHeight,color,underline,-1);}
  public Widget{Objects.requireNonNull(flowAfter);if(!flowAfter.isEmpty()&&!flowAfter.matches("[a-zA-Z0-9_.-]{1,96}")||Math.abs(flowGap)>128||flowBottomInset<0||flowBottomInset>512)throw new IllegalArgumentException("Text flow bounds");if(ellipsisPadding< -1||ellipsisPadding>64||ellipsisPadding>=0&&(fit||wrap))throw new IllegalArgumentException("Ellipsis presentation");Objects.requireNonNull(background);Objects.requireNonNull(alignment);if(lineHeight<8||lineHeight>32)throw new IllegalArgumentException("Text line height");}}
 public static final UiWidgetPresentation DEFAULT=new UiWidgetPresentation(0,Map.of(),Map.of());
 public UiWidgetPresentation{Objects.requireNonNull(hudVisibility);keyBindings=Map.copyOf(keyBindings);if(keyBindings.size()>16)throw new IllegalArgumentException("Key label budget");keyBindings.forEach((k,v)->{key(k);Objects.requireNonNull(v);});widgets=Map.copyOf(widgets);rangeLabels=Map.copyOf(rangeLabels);if(widgets.size()>64||rangeLabels.size()>16)throw new IllegalArgumentException("Widget budget");for(var k:widgets.keySet())key(k);rangeLabels.forEach((k,v)->{key(k);key(v);});}
 private static void key(String k){if(k==null||!k.matches("[a-zA-Z0-9_.-]{1,96}"))throw new IllegalArgumentException("Widget key");}
}
