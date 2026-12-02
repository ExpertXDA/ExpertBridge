package dev.expertbridge.core;
import dev.expertbridge.api.UiStyledWindow;
import java.util.*;
/** Tiny bounded arithmetic evaluator. Only viewport sizes and earlier variables are visible. */
public final class UiStyledLayout {
    private UiStyledLayout(){}
    public record Rect(int x,int y,int width,int height){public boolean hit(double px,double py){return width>0&&height>0&&px>=x&&px<x+width&&py>=y&&py<y+height;}}
    public static Map<String,Rect> evaluate(UiStyledWindow style,int width,int height){
        var vars=new HashMap<String,Double>();vars.put("W",(double)width);vars.put("H",(double)height);
        for(var v:style.variables())vars.put(v.key(),number(v.expression(),vars));
        var result=new LinkedHashMap<String,Rect>();for(var b:style.boxes())result.put(b.key(),new Rect(
                integer(b.x(),vars),integer(b.y(),vars),integer(b.width(),vars),integer(b.height(),vars)));
        return Map.copyOf(result);
    }
    private static int integer(String s,Map<String,Double> v){return (int)number(s,v);}
    public static double number(String text,Map<String,Double> vars){var p=new Parser(text,vars);double n=p.sum(0);p.space();if(p.i!=text.length()||!Double.isFinite(n)||Math.abs(n)>1e6)throw new IllegalArgumentException("Layout arithmetic");return n;}
    private static final class Parser{
        final String s;final Map<String,Double> vars;int i,tokens;
        Parser(String s,Map<String,Double> vars){if(s.length()>256)throw new IllegalArgumentException("Expression size");this.s=s;this.vars=vars;}
        void space(){while(i<s.length()&&s.charAt(i)==' ')i++;}
        boolean take(char c){space();if(i<s.length()&&s.charAt(i)==c){i++;return true;}return false;}
        double sum(int d){double n=product(d+1);while(true){if(take('+'))n+=product(d+1);else if(take('-'))n-=product(d+1);else return checked(n);}}
        double product(int d){double n=atom(d+1);while(true){if(take('*'))n*=atom(d+1);else if(take('/'))n/=atom(d+1);else return checked(n);}}
        double atom(int d){if(d>32||++tokens>128)throw new IllegalArgumentException("Expression complexity");space();if(take('-'))return -atom(d+1);
            if(take('(')){double n=sum(d+1);if(!take(')'))throw new IllegalArgumentException("Expression bracket");return n;}
            int start=i;while(i<s.length()&&(Character.isLetterOrDigit(s.charAt(i))||"_.$".indexOf(s.charAt(i))>=0))i++;
            if(start==i)throw new IllegalArgumentException("Expression token");String token=s.substring(start,i);
            if(take('(')){double a=sum(d+1);if(Set.of("min","max","fmul").contains(token)){if(!take(','))throw new IllegalArgumentException("Expression comma");double b=sum(d+1);if(!take(')'))throw new IllegalArgumentException("Expression bracket");return checked(token.equals("min")?Math.min(a,b):token.equals("max")?Math.max(a,b):(float)a*(float)b);}
                if(!take(')'))throw new IllegalArgumentException("Expression bracket");return switch(token){case "round"->Math.round((float)a);case "floor"->Math.floor(a);default->throw new IllegalArgumentException("Expression function");};}
            if(vars.containsKey(token))return vars.get(token);
            try{return checked(Double.parseDouble(token));}catch(NumberFormatException ex){throw new IllegalArgumentException("Unknown layout variable: "+token);}
        }
        double checked(double n){if(!Double.isFinite(n)||Math.abs(n)>1e6)throw new IllegalArgumentException("Layout arithmetic limit");return n;}
    }
    public record Blit(int x,int y,int width,int height,int u,int v,int sourceWidth,int sourceHeight){}
    public static List<Blit> slices(UiStyledWindow.Slice s,Rect r){
        if(r.width<=0||r.height<=0)return List.of();
        int edge=s.targetEdge()<0?Math.max(1,Math.round((float)r.height*s.left()/s.height())):Math.min(s.targetEdge(),Math.min(r.width,r.height)/2);
        int left=s.left()==0?0:Math.min(r.width/2,edge),right=s.right()==0?0:Math.min(r.width/2,edge);
        int top=s.top()==0?0:Math.min(r.height/2,edge),bottom=s.bottom()==0?0:Math.min(r.height/2,edge);
        int[] sx={s.x(),s.x()+s.left(),s.x()+s.width()-s.right()},sy={s.y(),s.y()+s.top(),s.y()+s.height()-s.bottom()};
        int[] sw={s.left(),s.width()-s.left()-s.right(),s.right()},sh={s.top(),s.height()-s.top()-s.bottom(),s.bottom()};
        int[] dx={r.x,r.x+left,r.x+r.width-right},dy={r.y,r.y+top,r.y+r.height-bottom},dw={left,r.width-left-right,right},dh={top,r.height-top-bottom,bottom};
        var out=new ArrayList<Blit>();for(int row=0;row<3;row++)for(int col=0;col<3;col++)if(dw[col]>0&&dh[row]>0&&sw[col]>0&&sh[row]>0)out.add(new Blit(dx[col],dy[row],dw[col],dh[row],sx[col],sy[row],sw[col],sh[row]));return List.copyOf(out);
    }
}
