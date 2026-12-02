package dev.expertbridge.api;
import java.util.*;
/** Bounded declarative window layout and native resource slices. Arithmetic only, never scripts. */
public record UiStyledWindow(List<Variable> variables,List<Box> boxes,Slice panel,Slice button,
        Map<String,Integer> digits,Map<String,String> previewLinks,String font,Palette palette,Map<String,String> tooltips,UiWidgetPresentation presentation) implements UiDocument.Control {
    public record Variable(String key,String expression){public Variable{UiStyledWindow.key(key);UiStyledWindow.expression(expression);}}
    public record Box(String key,String x,String y,String width,String height){public Box{UiStyledWindow.key(key);expression(x);expression(y);expression(width);expression(height);}}
    public record Slice(String texture,int textureWidth,int textureHeight,int x,int y,int width,int height,
            int left,int right,int top,int bottom,int targetEdge){
        public Slice {resource(texture,false);if(!texture.split(":",2)[1].startsWith("textures/")||!texture.endsWith(".png"))throw new IllegalArgumentException("Style texture path");if(textureWidth<1||textureHeight<1||textureWidth>4096||textureHeight>4096
                ||x<0||y<0||width<1||height<1||x+width>textureWidth||y+height>textureHeight
                ||left<0||right<0||top<0||bottom<0||left+right>=width||top+bottom>=height||targetEdge< -1||targetEdge>512)
            throw new IllegalArgumentException("Slice limits");}
    }
    public record Palette(int text,int hover,int disabled,int title,int hint,int track,int fill,int thumb,int canvasActive,int canvasInactive,int canvasLines){
        public Palette(int text,int hover,int disabled,int title,int hint,int track,int fill,int thumb){this(text,hover,disabled,title,hint,track,fill,thumb,0,0,0);}
    }
    public UiStyledWindow(List<Variable> v,List<Box> b,Slice p,Slice button,Map<String,Integer> d,Map<String,String> links,String font,Palette colors,Map<String,String> tips){this(v,b,p,button,d,links,font,colors,tips,UiWidgetPresentation.DEFAULT);}
    public UiStyledWindow(List<Variable> v,List<Box> b,Slice p,Slice button,Map<String,Integer> d,Map<String,String> links,String font,Palette colors){this(v,b,p,button,d,links,font,colors,Map.of());}
    public UiStyledWindow{
        Objects.requireNonNull(presentation);
        variables=List.copyOf(variables);boxes=List.copyOf(boxes);digits=Map.copyOf(digits);previewLinks=Map.copyOf(previewLinks);tooltips=Map.copyOf(tooltips);
        Objects.requireNonNull(panel);Objects.requireNonNull(button);Objects.requireNonNull(palette);resource(font,true);
        if(variables.size()>64||boxes.size()>96||digits.size()>32||previewLinks.size()>32||tooltips.size()>32)throw new IllegalArgumentException("Styled layout budget");
        var names=new HashSet<String>();for(var v:variables)if(!names.add(v.key())||Set.of("W","H").contains(v.key()))throw new IllegalArgumentException("Layout variable duplicate");
        names.clear();for(var b:boxes)if(!names.add(b.key()))throw new IllegalArgumentException("Layout box duplicate");
        tooltips.forEach((k,v)->{key(k);if(v.length()>1024)throw new IllegalArgumentException("Style tooltip");});
        digits.forEach((k,v)->{key(k);if(v<0||v>6)throw new IllegalArgumentException("Numeric precision");});
        previewLinks.forEach((k,v)->{key(k);if(v==null||!v.matches("[a-zA-Z0-9_.-]{1,96}:[a-zA-Z0-9_.-]{1,64}"))throw new IllegalArgumentException("Preview link");});
    }
    private static void key(String k){if(k==null||!k.matches("[a-zA-Z0-9_.$-]{1,128}"))throw new IllegalArgumentException("Layout key");}
    private static void expression(String s){if(s==null||s.length()>256||!s.matches("[a-zA-Z0-9_ .,+*/()$-]{1,256}"))throw new IllegalArgumentException("Layout expression");}
    private static void resource(String s,boolean empty){if(s==null||!(empty&&s.isEmpty())&&(!s.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")||s.length()>192||s.contains("..")))throw new IllegalArgumentException("Style resource");}
}
