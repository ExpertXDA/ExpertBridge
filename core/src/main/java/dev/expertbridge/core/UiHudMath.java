package dev.expertbridge.core;
import dev.expertbridge.api.UiHudProgram;
import java.util.*;
import java.util.function.*;
/** Single bounded evaluation per HUD frame. It cannot access any game or network state itself. */
public final class UiHudMath {
 private UiHudMath(){}
 public static double[] evaluate(UiHudProgram p,ToDoubleFunction<UiHudProgram.Input> inputs,ToIntFunction<String> text,ToDoubleFunction<String> tracks){
  return evaluate(p, inputs, text, tracks, new double[p.scalars().size()]);
 }
 public static double[] evaluate(UiHudProgram p, ToDoubleFunction<UiHudProgram.Input> inputs,
     ToIntFunction<String> text, ToDoubleFunction<String> tracks, double[] v) {
  if (v.length != p.scalars().size()) throw new IllegalArgumentException("Invalid HUD value buffer length");
  for(int i=0;i<v.length;i++){var s=p.scalars().get(i);double a=s.args().size()>0?v[s.args().get(0)]:0,b=s.args().size()>1?v[s.args().get(1)]:0,c=s.args().size()>2?v[s.args().get(2)]:0;
   double out=switch(s.op()){
    case CONSTANT->s.value();case INPUT->inputs.applyAsDouble(UiHudProgram.Input.valueOf(s.key()));case TEXT_WIDTH->text.applyAsInt(s.key());case TRACK->tracks.applyAsDouble(s.key());
    case ADD->a+b;case SUB->a-b;case MUL->a*b;case DIV->b==0?0:a/b;case MOD->b==0?0:a%b;
    case MIN->Math.min(a,b);case MAX->Math.max(a,b);case FLOOR->Math.floor(a);case CEIL->Math.ceil(a);case INT->(int)a;case FLOAT->(float)a;case ROUND_FLOAT->Math.round((float)a);case SIN->Math.sin(a);case SIN_FLOAT->(float)Math.sin(a);
    case FADD->(float)a+(float)b;case FSUB->(float)a-(float)b;case FMUL->(float)a*(float)b;case FDIV->b==0?0:(float)a/(float)b;case FMOD->b==0?0:(float)a%(float)b;
    case EQ->a==b?1:0;case LT->a<b?1:0;case LE->a<=b?1:0;case SELECT->a!=0?b:c;case COLOR->((int)Math.clamp(a,0,255)<<24)|(int)s.value();
   };if(!Double.isFinite(out)||Math.abs(out)>9e15)throw new IllegalArgumentException("HUD arithmetic range");v[i]=out;
  }return v;
 }
 /** Interpolation state belongs to a HUD identity and is reset when that identity is replaced. */
 public static final class Tracks {
  private static final class State {double from,target,at,ticks;State(double target,double now,double ticks){from=this.target=target;at=now;this.ticks=ticks;}double sample(double now){return (float)(from+(target-from)*(ticks==0?1:Math.clamp((now-at)/ticks,0,1)));}}
  private final Map<String,State> values=new HashMap<>();private String identity;
  public void update(UiHudProgram p,double now){if(!p.identity().equals(identity)){values.clear();identity=p.identity();}Set<String> keep=new HashSet<>();for(var t:p.tracks()){keep.add(t.key());State s=values.get(t.key());if(s==null)values.put(t.key(),new State(t.target(),now,t.ticks()));else if(s.target!=t.target()){s.from=s.sample(now);s.target=t.target();s.at=now;s.ticks=t.ticks();}}values.keySet().retainAll(keep);}
  public double sample(String key,double now){State s=values.get(key);return s==null?0:s.sample(now);}
  public void clear(){values.clear();identity=null;}
 }
}
