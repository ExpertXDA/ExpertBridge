package dev.expertbridge.api;

import java.util.*;

/** Bounded, declarative text primitive attached to an already evaluated avatar bone.
 * Channels are sampled by the owning animation DAG, never by a second clock. */
public final class AttachedText {
    public static final int MAX_GLYPHS=32;
    public record Glyph(int slot,Avatars.Anchor anchor,float anchorX,float anchorY,float anchorZ,
                        String text,boolean hideFirstPerson,boolean hideWithHud,boolean requireDistortion) {
        public Glyph {
            Objects.requireNonNull(anchor);Objects.requireNonNull(text);
            if(slot<0||slot>=MAX_GLYPHS||text.isEmpty()||text.length()>16||text.codePoints().anyMatch(Character::isISOControl))throw new IllegalArgumentException("Attached text declaration");
            for(float f:new float[]{anchorX,anchorY,anchorZ})if(!Float.isFinite(f)||Math.abs(f)>4)throw new IllegalArgumentException("Attached text anchor");
        }
    }
    public record Sample(float x,float y,float size,int argb) {}
    public static Optional<Sample> sample(Glyph glyph,Map<String,Double> channels){
        String p="glyph."+glyph.slot()+".";
        double alpha=value(channels,p+"alpha",0,0,1),size=value(channels,p+"size",0,0,.25);
        int a=(int)(alpha*255);if(a<8||size==0)return Optional.empty();
        int rgb=(int)value(channels,p+"red",0,0,255)<<16|(int)value(channels,p+"green",0,0,255)<<8|(int)value(channels,p+"blue",0,0,255);
        return Optional.of(new Sample((float)value(channels,p+"x",0,-4,4),(float)value(channels,p+"y",0,-4,4),(float)size,a<<24|rgb));
    }
    private static double value(Map<String,Double> values,String key,double fallback,double min,double max){double v=values.getOrDefault(key,fallback);if(!Double.isFinite(v)||v<min||v>max)throw new IllegalArgumentException("Attached text scalar bounds: "+key);return v;}
    public static List<Glyph> validate(List<Glyph> glyphs){glyphs=List.copyOf(glyphs);if(glyphs.size()>MAX_GLYPHS||glyphs.stream().map(Glyph::slot).distinct().count()!=glyphs.size())throw new IllegalArgumentException("Attached text budget/duplicate slot");return glyphs;}
    private AttachedText(){}
}
