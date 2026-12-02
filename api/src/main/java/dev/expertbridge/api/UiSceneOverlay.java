package dev.expertbridge.api;
import java.util.*;

/** Bounded modal scene controls. Rules, labels and envelopes are authored by the consumer.
 * Timeline expressions read an existing animation reference; they never create a clock. */
public record UiSceneOverlay(UUID actor,ActorControl.Reference reference,long phase,long snapshotTick,
        UiStyledWindow layout,Grid grid,List<Zone> zones,int outsideHold,int releaseMask,int allowedMask,
        int heartbeatTicks,int staleTicks,boolean resetInput,boolean hideHud,Shutter shutter,List<Caption> captions,List<Audio> audio,
        String hint,String footer,String waiting,boolean showWaiting,double timelineOffsetTicks,ActionId closeBinding) implements UiDocument.Control {
    public UiSceneOverlay(UUID actor,ActorControl.Reference reference,long phase,long snapshotTick,
        UiStyledWindow layout,Grid grid,List<Zone> zones,int outsideHold,int releaseMask,int allowedMask,
        int heartbeatTicks,int staleTicks,boolean resetInput,boolean hideHud,Shutter shutter,List<Caption> captions,List<Audio> audio,
        String hint,String footer,String waiting,boolean showWaiting){this(actor,reference,phase,snapshotTick,layout,grid,zones,outsideHold,releaseMask,allowedMask,heartbeatTicks,staleTicks,resetInput,hideHud,shutter,captions,audio,hint,footer,waiting,showWaiting,0);}
    public UiSceneOverlay(UUID actor,ActorControl.Reference reference,long phase,long snapshotTick,
        UiStyledWindow layout,Grid grid,List<Zone> zones,int outsideHold,int releaseMask,int allowedMask,
        int heartbeatTicks,int staleTicks,boolean resetInput,boolean hideHud,Shutter shutter,List<Caption> captions,List<Audio> audio,
        String hint,String footer,String waiting,boolean showWaiting,double timelineOffsetTicks){this(actor,reference,phase,snapshotTick,layout,grid,zones,outsideHold,releaseMask,allowedMask,heartbeatTicks,staleTicks,resetInput,hideHud,shutter,captions,audio,hint,footer,waiting,showWaiting,timelineOffsetTicks,null);}
    public record Grid(List<Integer> x,List<Integer> y,List<String> targetX,List<String> targetY){public Grid{x=List.copyOf(x);y=List.copyOf(y);targetX=List.copyOf(targetX);targetY=List.copyOf(targetY);if(x.size()<2||y.size()<2||x.size()>8||y.size()>8||x.size()!=targetX.size()||y.size()!=targetY.size())throw new IllegalArgumentException("Grid budget");for(var cuts:List.of(x,y)){int old=-1;for(int n:cuts){if(n<0||n>4096||n<=old)throw new IllegalArgumentException("Grid cuts");old=n;}}for(var cuts:List.of(targetX,targetY))for(String e:cuts)if(e==null||e.length()>128||!e.matches("[a-zA-Z0-9_ .,+*/()$-]{1,128}"))throw new IllegalArgumentException("Grid expression");}}
    public enum Ease { LINEAR,SMOOTH,SMOOTHER }
    public record Pulse(double a,double b,double c,double d,float gain,Ease ease){
        public Pulse{Objects.requireNonNull(ease);for(double n:new double[]{a,b,c,d})if(!Double.isFinite(n)||n<0||n>72000)throw new IllegalArgumentException("Envelope time");if(b<=a||d<c||c<b||!Float.isFinite(gain)||Math.abs(gain)>4)throw new IllegalArgumentException("Envelope pulse");}
    }
    public record Envelope(float base,boolean complement,boolean maximum,List<Pulse> pulses,double period,double repeatFrom){
        public Envelope(float base,boolean complement,boolean maximum,List<Pulse> pulses){this(base,complement,maximum,pulses,0,0);}
        public Envelope{if(!Double.isFinite(period)||period<0||period>72000||!Double.isFinite(repeatFrom)||repeatFrom<0||repeatFrom>72000)throw new IllegalArgumentException("Envelope period");pulses=List.copyOf(pulses);if(!Float.isFinite(base)||Math.abs(base)>4||pulses.size()>8)throw new IllegalArgumentException("Envelope budget");}
        public static Envelope constant(float value){return new Envelope(value,false,false,List.of());}
    }
    /** HELD integrates the snapshot only for drawing, with no authoritative state mutation. */
    public record Shutter(Envelope envelope,int heldBit,float snapshot,float limit,float rise,float fall,
                          int segments,float curvature,int featherDivisor){
        public Shutter{Objects.requireNonNull(envelope);bit(heldBit);for(float n:new float[]{snapshot,limit,rise,fall,curvature})if(!Float.isFinite(n)||n<0)throw new IllegalArgumentException("Shutter bounds");if(limit<=0||limit>1000||snapshot>limit||rise>100||fall>100||segments<1||segments>64||curvature>1||featherDivisor<1||featherDivisor>1000)throw new IllegalArgumentException("Shutter bounds");}
    }
    /** Empty action emits the combined input mask; a named action emits a button value instead. */
    /** Optional exact text metrics; absent keeps the ordinary responsive overlay style. */
    public record LabelStyle(float height,boolean fit,int padding,int hoverColor,boolean integralPosition){public LabelStyle(float height,boolean fit,int padding,int hoverColor){this(height,fit,padding,hoverColor,false);}public LabelStyle{if(!Float.isFinite(height)||height<1||height>32||padding<0||padding>128)throw new IllegalArgumentException("Overlay text style");}}
    public record Zone(String box,int bit,boolean toggle,int clearMask,boolean enabled,
                       String action,String value,String label,String selectedLabel,int selectedMask,
                       boolean panel,int corner,int textColor,int disabledColor,boolean emphasized,LabelStyle labelStyle){
        public Zone(String box,int bit,boolean toggle,int clearMask,boolean enabled,String action,String value,String label,String selectedLabel,int selectedMask,boolean panel,int corner,int textColor,int disabledColor,boolean emphasized){this(box,bit,toggle,clearMask,enabled,action,value,label,selectedLabel,selectedMask,panel,corner,textColor,disabledColor,emphasized,null);}
        public Zone{key(box);UiSceneOverlay.bit(bit);mask(clearMask);mask(selectedMask);if(!action.isEmpty())key(action);text(value,96);text(label,512);text(selectedLabel,512);if(corner<0||corner>64)throw new IllegalArgumentException("Panel corner");}
    }
    public record Caption(String text,String font,Envelope alpha,int color,double from,double until){
        public Caption{UiSceneOverlay.text(text,512);resource(font);Objects.requireNonNull(alpha);if(color<0||color>0xffffff||!Double.isFinite(from)||!Double.isFinite(until)||from<0||until<=from||until>72000)throw new IllegalArgumentException("Caption bounds");}
    }
    /** period>0 uses the world tick; period<0 repeats every -period ticks on the unwrapped shared timeline. Zero is one crossing. */
    public record Audio(String event,int period,double crossing,double late,float gain,float selectedGain,
                        int selectedMask,float pitch){
        public Audio{resource(event);mask(selectedMask);if(period< -72000||period>72000||!Double.isFinite(crossing)||crossing<0||crossing>72000||!Double.isFinite(late)||late<=0||late>1000)throw new IllegalArgumentException("Audio timing");for(float f:new float[]{gain,selectedGain,pitch})if(!Float.isFinite(f)||f<0||f>4)throw new IllegalArgumentException("Audio gain");}
    }
    public UiSceneOverlay{
        if(!Double.isFinite(timelineOffsetTicks)||timelineOffsetTicks<0||timelineOffsetTicks>1e15)throw new IllegalArgumentException("Timeline offset");
        Objects.requireNonNull(actor);Objects.requireNonNull(reference);Objects.requireNonNull(layout);Objects.requireNonNull(grid);Objects.requireNonNull(shutter);
        zones=List.copyOf(zones);captions=List.copyOf(captions);audio=List.copyOf(audio);mask(outsideHold);mask(releaseMask);mask(allowedMask);
        if(staleTicks<20||staleTicks>1200||heartbeatTicks<1||heartbeatTicks>20||phase<0||snapshotTick<0||zones.size()>16||captions.size()>8||audio.size()>8)throw new IllegalArgumentException("Scene overlay budget");
        text(hint,1024);text(footer,512);text(waiting,512);var boxes=new HashSet<String>();for(var b:layout.boxes())boxes.add(b.key());for(var z:zones)if(!boxes.contains(z.box()))throw new IllegalArgumentException("Missing zone box");
    }
    public boolean accepts(String value){if(value==null||!value.matches("[0-9]{1,3}"))return false;int n=Integer.parseInt(value);return n<=255&&(n&~allowedMask)==0;}
    private static void mask(int n){if(n<0||n>255)throw new IllegalArgumentException("Input mask");}
    private static void bit(int n){mask(n);if(n!=0&&(n&(n-1))!=0)throw new IllegalArgumentException("Input bit");}
    private static void key(String s){if(s==null||!s.matches("[a-zA-Z0-9_.$-]{1,96}"))throw new IllegalArgumentException("Overlay key");}
    private static void text(String s,int max){if(s==null||s.length()>max)throw new IllegalArgumentException("Overlay text");}
    private static void resource(String s){if(s==null||!s.matches("[a-z0-9_.-]+:[a-z0-9_./-]{1,160}")||s.contains(".."))throw new IllegalArgumentException("Overlay resource");}
}
