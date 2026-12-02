package dev.expertbridge.core;
import dev.expertbridge.api.UiSceneOverlay;
import java.util.*;
/** Pure per-frame overlay math and input state. No wall clock or engine state. */
public final class UiSceneOverlayMath {
 private UiSceneOverlayMath(){}
 public static float ease(double v,UiSceneOverlay.Ease ease){double t=Math.max(0,Math.min(1,v));return (float)switch(ease){case LINEAR->t;case SMOOTH->{float f=(float)t;yield f*f*(3F-2F*f);}case SMOOTHER->t*t*t*(t*(t*6-15)+10);};}
 public static double envelopeTime(UiSceneOverlay.Envelope e,double age){return e.period()>0&&age>=e.repeatFrom()?e.repeatFrom()+(age-e.repeatFrom())%e.period():age;}
 public static boolean captionVisible(UiSceneOverlay.Caption caption,double age){double time=envelopeTime(caption.alpha(),age);return time>=caption.from()&&time<caption.until();}
 public static boolean crossed(UiSceneOverlay.Audio a,double before,double now){double crossing=a.crossing();if(a.period()<0){if(now<crossing)return false;crossing+=(-a.period())*Math.floor((now-crossing)/(-a.period()));}return before>=0&&before<crossing&&now>=crossing&&now-crossing<a.late();}
 public static float envelope(UiSceneOverlay.Envelope e,double age){age=envelopeTime(e,age);float value=e.base();for(var p:e.pulses()){float part=ease((age-p.a())/(p.b()-p.a()),p.ease());if(p.d()>p.c())part*=1-ease((age-p.c())/(p.d()-p.c()),p.ease());part*=p.gain();value=e.maximum()?Math.max(value,part):value+part;}return Math.clamp(e.complement()?1-value:value,0,1);}
 public static float shutter(UiSceneOverlay model,int mask,float worldTime,double age){var s=model.shutter();if(s.heldBit()==0)return envelope(s.envelope(),age);double delta=worldTime-(float)model.snapshotTick();return ease(Math.clamp(s.snapshot()+((mask&s.heldBit())!=0?s.rise()*delta:-s.fall()*delta),0,s.limit())/s.limit(),UiSceneOverlay.Ease.SMOOTHER);}
 public record Fill(int x1,int y1,int x2,int y2,int color){}
 public static List<Fill> shutterFills(int w,int h,float closed,UiSceneOverlay.Shutter shape){if(w<1||h<1||!Float.isFinite(closed)||closed<=0)return List.of();if(closed>=.999F)return List.of(new Fill(0,0,w,h,0xff000000));var out=new ArrayList<Fill>();for(int i=0;i<shape.segments();i++){int x1=i*w/shape.segments(),x2=(i+1)*w/shape.segments();float curve=(float)Math.sin(Math.PI*(i+.5)/shape.segments());int edge=Math.max(0,Math.round(h*(.5F*closed-shape.curvature()*(1-closed)*curve)));if(edge>0){out.add(new Fill(x1,0,x2,edge,0xff000000));out.add(new Fill(x1,h-edge,x2,h,0xff000000));int soft=Math.max(1,h/shape.featherDivisor());out.add(new Fill(x1,edge,x2,Math.min(h/2,edge+soft),0x88000000));out.add(new Fill(x1,Math.max(h/2,h-edge-soft),x2,h-edge,0x88000000));}}return List.copyOf(out);}
 public static final class AudioState {
  private final Map<String,Long> beats=new HashMap<>();private double previous=-1;
  public void resetCrossings(){previous=-1;}public void clear(){beats.clear();previous=-1;}
  public List<Integer> due(List<UiSceneOverlay.Audio> cues,double age,float world,boolean paused){if(paused)return List.of();var result=new ArrayList<Integer>();for(int i=0;i<cues.size();i++){var a=cues.get(i);boolean play=false;if(a.period()>0){String key=a.event()+":"+i;long beat=(long)Math.floor(world/a.period());if(beat>beats.getOrDefault(key,-1L)){beats.put(key,beat);play=true;}}else{double old=a.period()<0?previous:(previous<0?age-1:previous);play=crossed(a,old,age);}if(play)result.add(i);}previous=age;return List.copyOf(result);}
 }
 public static final class Input {
  private int mask;private long phase=-1;
  public int mask(){return mask;}
  public void update(UiSceneOverlay p){if(phase!=p.phase()){if(p.resetInput())mask=0;phase=p.phase();}mask&=p.allowedMask();}
  public void press(UiSceneOverlay p,UiSceneOverlay.Zone z){if(z==null){mask=(mask&~p.releaseMask())|p.outsideHold();return;}if(!z.enabled())return;mask&=~z.clearMask();mask=z.toggle()?mask^z.bit():mask|z.bit();mask&=p.allowedMask();}
  public void release(UiSceneOverlay p){mask&=~p.releaseMask();}
  public void clear(){mask=0;}
 }
}
