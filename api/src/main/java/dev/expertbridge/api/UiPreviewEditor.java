package dev.expertbridge.api;

import java.util.*;

/** Recipe-backed local preview editor. Geometry is provided by the shared avatar runtime, never
 * an approximate UI model. Handle edits remain local until release commits a validated parameter. */
public record UiPreviewEditor(Optional<UUID> actor, String profileHash, Map<String,Double> parameters,
        List<Handle> handles, Rect viewport, Canvas canvas, int rotateButton,
        float facingYaw, long viewRevision,BodyView bodyView) implements UiDocument.Control {
    public UiPreviewEditor(Optional<UUID> actor,String hash,Map<String,Double> params,List<Handle> handles,Rect viewport,Canvas canvas,int button,float yaw,long revision){this(actor,hash,params,handles,viewport,canvas,button,yaw,revision,null);}
    /** Full-body inventory-style cursor view; null retains the original head drag editor. */
    public record BodyView(float scale,double anchorX,double anchorY,float pointerOffsetX,float pointerOffsetY,int arms){public BodyView{if(!finite(scale,anchorX,anchorY,pointerOffsetX,pointerOffsetY)||scale<1||scale>256||anchorX<0||anchorX>1||anchorY<0||anchorY>1||Math.abs(pointerOffsetX)>1024||Math.abs(pointerOffsetY)>1024||arms<0||arms>2)throw new IllegalArgumentException("Body preview view");}}
    public enum Axis { X, Y }
    public record Rect(double x,double y,double width,double height) {
        public Rect { if(!finite(x,y,width,height)||x<0||y<0||width<=0||height<=0||x+width>1.000000001||y+height>1.000000001)
            throw new IllegalArgumentException("Preview normalized rectangle"); }
        public boolean contains(double px,double py){return px>=x&&px<x+width&&py>=y&&py<y+height;}
    }
    /** A normalized actor-skin UV region; a null canvas omits the attachment canvas. */
    public record Canvas(Rect area,double u,double v,double width,double height,int divisions) {
        public Canvas {Objects.requireNonNull(area);if(!finite(u,v,width,height)||u<0||v<0||width<=0||height<=0
                ||u+width>1||v+height>1||divisions<1||divisions>32)throw new IllegalArgumentException("Preview canvas limits");}
    }
    public record Handle(String parameter,Rect area,Axis axis,double minimum,double maximum,double step,int button) {
        public Handle {Objects.requireNonNull(area);Objects.requireNonNull(axis);key(parameter);
            if(!finite(minimum,maximum,step)||minimum>=maximum||Math.abs(minimum)>1e6||Math.abs(maximum)>1e6
                    ||step<0||step>maximum-minimum||button<0||button>2)throw new IllegalArgumentException("Preview handle limits");}
        public double quantize(double value){double v=Math.clamp(value,minimum,maximum);
            return step==0?v:Math.clamp(minimum+Math.round((v-minimum)/step)*step,minimum,maximum);}
    }
    public UiPreviewEditor {
        Objects.requireNonNull(actor);Objects.requireNonNull(profileHash);Objects.requireNonNull(viewport);
        if(bodyView!=null&&(!handles.isEmpty()||canvas!=null))throw new IllegalArgumentException("Body cursor preview cannot capture drag handles");
        parameters=Map.copyOf(parameters);handles=List.copyOf(handles);
        if(!profileHash.matches("[0-9a-f]{64}")||parameters.size()>32||handles.size()>8
                ||rotateButton<0||rotateButton>2||!Float.isFinite(facingYaw)||Math.abs(facingYaw)>360||viewRevision<0)
            throw new IllegalArgumentException("Preview editor limits");
        parameters.forEach((k,v)->{key(k);if(v==null||!Double.isFinite(v)||Math.abs(v)>1e6)throw new IllegalArgumentException("Preview parameter limits");});
        var keys=new HashSet<String>();
        for(var handle:handles){Double value=parameters.get(handle.parameter());
            if(!keys.add(handle.parameter())||value==null||value<handle.minimum()||value>handle.maximum())
                throw new IllegalArgumentException("Preview handle initial value");}
    }
    private static boolean finite(double... values){for(double v:values)if(!Double.isFinite(v))return false;return true;}
    private static void key(String key){if(key==null||!key.matches("[a-zA-Z0-9_.-]{1,64}"))throw new IllegalArgumentException("Preview parameter key");}
    public boolean accepts(String value){
        if(value==null||value.length()>128)return false;
        int eq=value.indexOf('=');if(eq<1||eq!=value.lastIndexOf('='))return false;
        String key=value.substring(0,eq);double number;
        try{number=Double.parseDouble(value.substring(eq+1));}catch(NumberFormatException invalid){return false;}
        if(!Double.isFinite(number))return false;
        for(var h:handles)if(h.parameter().equals(key))return number>=h.minimum()&&number<=h.maximum()
                &&(h.step()==0||Math.abs(h.quantize(number)-number)<1e-7);
        return false;
    }
}
