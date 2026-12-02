package dev.expertbridge.api;

import java.util.*;

/** Bounded, read-only HUD drawing data. A forward-only arithmetic DAG, not executable scripts.
 * There are no loops, actions, IO, pose evaluation or user-controlled local-data lookups. */
public record UiHudProgram(String identity, List<Scalar> scalars, int scale,
        Map<String,String> text, Map<String,ActionId> keyBindings, List<UiStyledWindow.Slice> assets,
        List<Track> tracks, List<Draw> draws, Contact contact, UiWidgetPresentation.HudVisibility visibility)
        implements UiDocument.Control {
    public static final int MAX_SCALARS=2048, MAX_DRAWS=768;
    public enum Input { WIDTH, HEIGHT, GUI_SCALE, WORLD_TICK, PARTIAL_TICK, MAX_HEALTH, ABSORPTION, ARMOR,
        CONTACT_PRESENT, CONTACT_HELD, CONTACT_ZONE, CONTACT_MODE }
    public enum Op {
        CONSTANT(0), INPUT(0), TEXT_WIDTH(0), TRACK(0), ADD(2), SUB(2), MUL(2), DIV(2), MOD(2),
        MIN(2), MAX(2), FLOOR(1), CEIL(1), INT(1), FLOAT(1), ROUND_FLOAT(1), SIN(1), SIN_FLOAT(1),
        FADD(2), FSUB(2), FMUL(2), FDIV(2), FMOD(2), EQ(2), LT(2), LE(2), SELECT(3), COLOR(1);
        public final int arity; Op(int arity){this.arity=arity;}
    }
    public record Scalar(Op op,List<Integer> args,double value,String key) {
        public Scalar {Objects.requireNonNull(op);args=List.copyOf(args);Objects.requireNonNull(key);
            if(args.size()!=op.arity||!Double.isFinite(value)||Math.abs(value)>9e15||key.length()>96)throw new IllegalArgumentException("HUD scalar");
            if(op==Op.INPUT)try{Input.valueOf(key);}catch(RuntimeException e){throw new IllegalArgumentException("HUD input");}
            if(op==Op.COLOR&&(value<0||value>0xffffff||value!=(int)value))throw new IllegalArgumentException("HUD color");
        }
    }
    /** Linear receipt-time interpolation; unchanged targets do not restart an in-flight transition. */
    public record Track(String key,double target,double minimum,double maximum,double ticks) {
        public Track {UiHudProgram.key(key);if(!Double.isFinite(target)||!Double.isFinite(minimum)||!Double.isFinite(maximum)||!Double.isFinite(ticks)
            ||minimum>maximum||Math.abs(minimum)>1e6||Math.abs(maximum)>1e6||target<minimum||target>maximum||ticks<0||ticks>1200)throw new IllegalArgumentException("HUD track");}
    }
    public enum Primitive { FILL, SLICE, TEXT_CENTER, CLIP_BEGIN, CLIP_END }
    /** Coordinate/size/color/condition fields reference validated DAG values. -1 condition means true. */
    public record Draw(Primitive primitive,int condition,int x,int y,int width,int height,int color,String text,int asset) {
        public Draw {Objects.requireNonNull(primitive);Objects.requireNonNull(text);if(text.length()>96)throw new IllegalArgumentException("HUD text key");}
    }
    /** Only an already-authorized local contact grant may supply these read-only inputs. */
    public record Contact(ActionId owner,UUID scene) {public Contact{Objects.requireNonNull(owner);Objects.requireNonNull(scene);}}
    public UiHudProgram {
        key(identity);scalars=List.copyOf(scalars);text=Map.copyOf(text);keyBindings=Map.copyOf(keyBindings);assets=List.copyOf(assets);tracks=List.copyOf(tracks);draws=List.copyOf(draws);Objects.requireNonNull(visibility);
        if(scalars.isEmpty()||scalars.size()>MAX_SCALARS||draws.size()>MAX_DRAWS||text.size()>64||keyBindings.size()>16||assets.size()>16||tracks.size()>16)throw new IllegalArgumentException("HUD program budget");
        text.forEach((k,v)->{key(k);if(v.length()>4096)throw new IllegalArgumentException("HUD text budget");});keyBindings.forEach((k,v)->{key(k);Objects.requireNonNull(v);});
        Set<String> names=new HashSet<>();for(var t:tracks)if(!names.add(t.key()))throw new IllegalArgumentException("HUD track duplicate");
        for(int i=0;i<scalars.size();i++){var s=scalars.get(i);for(int ref:s.args())ref(ref,i);if(s.op()==Op.TEXT_WIDTH&&!text.containsKey(s.key())||s.op()==Op.TRACK&&!names.contains(s.key()))throw new IllegalArgumentException("HUD scalar lookup");}
        ref(scale,scalars.size());int clips=0;
        for(var d:draws){if(d.condition()!=-1)ref(d.condition(),scalars.size());for(int r:new int[]{d.x(),d.y(),d.width(),d.height(),d.color()})ref(r,scalars.size());
            if(d.primitive()==Primitive.SLICE&&(d.asset()<0||d.asset()>=assets.size()))throw new IllegalArgumentException("HUD asset lookup");
            if(d.primitive()==Primitive.TEXT_CENTER&&!text.containsKey(d.text()))throw new IllegalArgumentException("HUD draw text lookup");
            if(d.primitive()==Primitive.CLIP_BEGIN){if(d.condition()!=-1||++clips>4)throw new IllegalArgumentException("HUD clip");}
            if(d.primitive()==Primitive.CLIP_END){if(d.condition()!=-1||--clips<0)throw new IllegalArgumentException("HUD clip");}}
        if(clips!=0)throw new IllegalArgumentException("HUD unclosed clip");
    }
    private static void ref(int ref,int bound){if(ref<0||ref>=bound)throw new IllegalArgumentException("HUD forward/invalid reference");}
    private static void key(String key){if(key==null||!key.matches("[a-zA-Z0-9_.:-]{1,96}"))throw new IllegalArgumentException("HUD key");}

    /** Convenience authoring only. Output remains immutable and budget-validated. */
    public static final class Builder {
        private final String identity;private final List<Scalar> scalars=new ArrayList<>();private final Map<Scalar,Integer> intern=new HashMap<>();
        private final Map<String,String> text=new LinkedHashMap<>();private final Map<String,ActionId> bindings=new LinkedHashMap<>();
        private final List<UiStyledWindow.Slice> assets=new ArrayList<>();private final List<Track> tracks=new ArrayList<>();private final List<Draw> draws=new ArrayList<>();
        private Contact contact;private int scale;private UiWidgetPresentation.HudVisibility visibility=UiWidgetPresentation.HudVisibility.IN_WORLD;
        public Builder(String identity){this.identity=identity;scale=c(1);}
        private int put(Scalar s){Integer n=intern.get(s);if(n!=null)return n;if(scalars.size()>=MAX_SCALARS)throw new IllegalArgumentException("HUD scalar budget");int id=scalars.size();scalars.add(s);intern.put(s,id);return id;}
        public int c(double v){return put(new Scalar(Op.CONSTANT,List.of(),v,""));}
        public int input(Input v){return put(new Scalar(Op.INPUT,List.of(),0,v.name()));}
        public int op(Op op,int... values){return put(new Scalar(op,Arrays.stream(values).boxed().toList(),0,""));}
        public int color(int rgb,int alpha){return put(new Scalar(Op.COLOR,List.of(alpha),rgb,""));}
        public int text(String key,String value){text.put(key,value);return put(new Scalar(Op.TEXT_WIDTH,List.of(),0,key));}
        public int track(Track value){tracks.add(value);return put(new Scalar(Op.TRACK,List.of(),0,value.key()));}
        public int asset(UiStyledWindow.Slice value){int index=assets.indexOf(value);if(index>=0)return index;assets.add(value);return assets.size()-1;}
        public Builder scale(int value){scale=value;return this;}public Builder binding(String key,ActionId action){bindings.put(key,action);return this;}
        public Builder contact(Contact value){contact=value;return this;}public Builder visibility(UiWidgetPresentation.HudVisibility value){visibility=value;return this;}
        public Builder draw(Draw value){draws.add(value);return this;}
        public UiHudProgram build(){return new UiHudProgram(identity,scalars,scale,text,bindings,assets,tracks,draws,contact,visibility);}
    }
}
