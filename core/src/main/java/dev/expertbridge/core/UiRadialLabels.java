package dev.expertbridge.core;

import java.util.*;
import java.util.function.ToIntFunction;

/** Font-independent layout inside the actual annular sector. Never splits a word to wrap it. */
public final class UiRadialLabels {
    private static final double MIN_SCALE=.65;
    public record Layout(List<String> lines, float scale, int x, int y) {
        public Layout { lines=List.copyOf(lines); }
    }
    private UiRadialLabels() {}
    public static Layout layout(String text,int diameter,int sector,int sectors,double inner,double outer,ToIntFunction<String> width) {
        if(text==null||text.length()>160||diameter<1||sectors<2||sectors>12||sector<0||sector>=sectors
                ||!Double.isFinite(inner)||!Double.isFinite(outer)||inner<0||inner>=outer||outer>.5)
            throw new IllegalArgumentException("Radial label bounds");
        double angle=-Math.PI/2+sector*Math.PI*2/sectors;
        double radius=diameter*Math.max(inner,Math.min(outer,.33));
        int x=(int)(Math.cos(angle)*radius),y=(int)(Math.sin(angle)*radius);
        String value=text.strip().replaceAll("\\s+"," ");
        if(value.isEmpty())return new Layout(List.of(),1,x,y);
        List<List<String>> candidates=new ArrayList<>();candidates.add(List.of(value));
        for(int i=0;i<value.length();i++)if(value.charAt(i)==' ')candidates.add(List.of(value.substring(0,i),value.substring(i+1)));
        List<String> best=List.of();double bestScale=0,bestScore=-1;
        for(var lines:candidates){double scale=scale(lines,diameter,sector,sectors,inner,outer,x,y,width);
            double score=scale-.08*(lines.size()-1);
            if(scale>=MIN_SCALE&&score>bestScore){best=lines;bestScale=scale;bestScore=score;}}
        if(best.isEmpty()){
            // Unusually long unspaced names are clipped explicitly, never rendered as orphan suffixes.
            String ellipsis="…";String shortened=value;
            while(!shortened.isEmpty()){
                shortened=shortened.substring(0,shortened.offsetByCodePoints(shortened.length(),-1)).stripTrailing();
                var lines=List.of(shortened+ellipsis);
                if(fits(lines,MIN_SCALE,diameter,sector,sectors,inner,outer,x,y,width)){best=lines;bestScale=MIN_SCALE;break;}
            }
        }
        return new Layout(best,bestScale==1?1:Math.max(0,Math.nextDown((float)bestScale)),x,y);
    }
    private static double scale(List<String> lines,int d,int sector,int count,double inner,double outer,int x,int y,ToIntFunction<String> measure){
        if(fits(lines,1,d,sector,count,inner,outer,x,y,measure))return 1;
        double low=0,high=1;for(int i=0;i<24;i++){double mid=(low+high)/2;if(fits(lines,mid,d,sector,count,inner,outer,x,y,measure))low=mid;else high=mid;}return low;
    }
    public static boolean fits(List<String> lines,double scale,int d,int sector,int count,double inner,double outer,int x,int y,ToIntFunction<String> measure){
        if(lines.isEmpty())return true;
        int measured=0;for(String line:lines)measured=Math.max(measured,Math.max(0,measure.applyAsInt(line)));
        // Include the native one-pixel text shadow, not just glyph advances.
        double halfWidth=(measured+3)*scale/2,halfHeight=(lines.size()*9+1)*scale/2;
        double left=x-halfWidth,right=x+halfWidth,top=y-halfHeight,bottom=y+halfHeight;
        double nearestX=left>0?left:right<0?right:0,nearestY=top>0?top:bottom<0?bottom:0;
        double innerSafe=inner*d+1.5,outerSafe=outer*d-2;
        if(Math.hypot(nearestX,nearestY)<innerSafe)return false;
        double angle=-Math.PI/2+sector*Math.PI*2/count,halfAngle=Math.PI/count;
        for(double px:new double[]{left,right})for(double py:new double[]{top,bottom}){
            double radius=Math.hypot(px,py);
            double difference=Math.abs(Math.atan2(Math.sin(Math.atan2(py,px)-angle),Math.cos(Math.atan2(py,px)-angle)));
            if(radius>outerSafe||difference>halfAngle-1.5/Math.max(1,radius))return false;
        }
        return true;
    }
}