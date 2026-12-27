package dev.expertbridge.appearance.client;

import static dev.expertbridge.appearance.client.Geometry.*;
import static dev.expertbridge.appearance.common.EquipmentSkins.Type.*;
import static java.lang.Math.*;
import java.util.*;

final class LoveLetters extends Atelier {
 static final int CREAM=0xfff0f8,GOLD=0xf5cc81,CANDY=0xf75d95;
 final int satin,rose;
 final double beat;
 LoveLetters(SkinArt a){super(a);satin=a.shell;rose=mix(satin,0x972051,.42);beat=.5+.5*sin(t*4.2);}
 V curve(double u,double size){
  return v(pow(sin(u),3),.8125*cos(u)-.3125*cos(2*u)-.125*cos(3*u)-.0625*cos(4*u),0).mul(size);
 }
 void heart(V at,double size,double roll,int fill,int edge){
  int steps=low?12:26;
  V previous=null;
  for(int j=0;j<=steps;j++){
   double u=2*PI*j/steps;
   V cur=curve(u,size).rotZ(roll);
   if(previous!=null){
    V d=v(0,0,size*.19);
    quad(at.add(previous).add(d),at.add(cur).add(d),at.add(cur).sub(d),at.add(previous).sub(d),edge);
    for(int s:BOTH){
     V outer=at.add(d.mul(s)),inner=at.add(d.mul(s*1.48)),pole=at.add(d.mul(s*2.38));
     V x=inner.add(previous.mul(.85)),y=inner.add(cur.mul(.85));
     quad(outer.add(previous),outer.add(cur),y,x,mix(edge,CREAM,.21+.18*sin(u)));
     tri(x,y,pole,mix(fill,CREAM,.22+.18*cos(u-.53)));
    }
   }
   previous=cur;
  }
  if(size>.079&&!low)for(int s:BOTH)ball(at.add(v(-.38,.42,.338*s).rotZ(roll).mul(size)),.119*size,0xfffcf7);
 }
 void bow(V at,double r){
  for(int s:BOTH){
   V v=at.add(v(.92*s,.18,0).mul(r));
   leaf(at,at.lerp(v,.58),v,r*.43,r*.216,satin,rose);
   leaf(at,at.add(v(s*.192,-.52,0).mul(r)),at.add(v(.576*s,-.93-.21*sin(t*4+s),0).mul(r)),r*.14,r*.064,satin,CREAM);
  }
  ball(at,.269*r,GOLD);
 }
 void wand(double h){
  V root=v(0,-.17,0),tip=v(0,h,0);line(root,tip,.037,CREAM);
  for(int s:BOTH){
   V prev=root;
   int n=low?8:28;
   for(int j=1;j<=n;j++){
    double u=(double)j/n;V pt=root.lerp(tip,u).add(v(.036*s,0,0).rotY(21*u));
    line(prev,pt,.008,s<0?GOLD:satin);prev=pt;
   }
  }
  ball(root,.047,GOLD);heart(root,.057,0,satin,GOLD);
 }
 void flutter(V center,int s,double r){
  for(int j=0;j<3;j++){
   V end=center.add(v(s*(1-.18*j),.65-.38*j,.24*sin(t*7-j*.63)).mul(r));
   leaf(center,center.lerp(end,.39).add(v(0,.37*r,0)),end,.151*r,.095*r,CREAM,GOLD);
  }
 }
 V held(){
  V top=v(0,.644,0);
  switch(a.type){
   case SWORD->{
    top=v(0,.196,0);wand(.216);
    V tip=v(0,1.02,0);
    for(int s:BOTH){
     V shoulder=v(.077*s,.733,0),lower=v(.092*s,.298,0),ridge=v(0,.534,.043);
     for(int f:BOTH){
      V mid=ridge.mul(1).add(v(0,0,(f-1)*.043));
      tri(top,lower,mid,satin);tri(lower,mid,shoulder,s*f>0?CREAM:mix(satin,CREAM,.57));tri(shoulder,mid,tip,CREAM);
     }
     pipe(.011,metal,lower,shoulder,tip);
     flutter(top,s,.251);heart(top.add(v(s*.092,.036,0)),.114,-.34*s,satin,GOLD);
    }
    for(int f:BOTH)heart(top.add(v(0,.051,.056*f)),.092,0,CANDY,GOLD);
    bow(v(0,-.094,0),.128);
   }
   case AXE->{
    wand(.824);
    box(top,.156,.059,.044,0,GOLD);
    for(int dir:BOTH){
     V outer=top.add(v(.179*dir,0,0));
     heart(outer,.182,-dir*(1.46+.28*hit),satin,metal);
     leaf(outer.add(v(.111*dir,.18,0)),outer.add(v(.201*dir,0,0)),outer.add(v(.102*dir,-.22,0)),.041,.033,metal,CREAM);
    }
    for(int s:BOTH){
     V tang=top.add(v(0,0,.066*s));heart(tang,.089,0,CANDY,GOLD);
     a.ribbonTail(v(0,.464,.018*s),s,.272+.084*hit);
    }
    bow(v(0,.441,.06),.124);
   }
   case PICKAXE->{
    wand(.673);
    for(int s:BOTH){
     V end=top.add(v(s*.418,-.179+.068*hit,0));
     leaf(top,top.add(v(s*.348,.15,0)),end,.057,.041,metal,GOLD);
     ball(top.add(v(s*.174,.022,0)),.057,CREAM);
    }
    heart(top,.141,0,satin,GOLD);
   }
   case SHOVEL->{
    wand(.664);top=v(0,.741,0);heart(top,.217,PI,satin,metal);
    bow(v(0,.484,.033),.157);
   }
   case HOE->{
    wand(.727);
    leaf(top,v(.348,.724,0),v(.352,.397-.077*hit,0),.067,.044,metal,GOLD);
    for(int i=0;i<6;i++)heart(top.add(v(0,.083,0).rotZ(i*PI/3)),.062,-i*PI/3,satin,CREAM);
    ball(top,.067,GOLD);
   }
   case MACE->{
    wand(.536);top=v(0,.687-.071*hit,0);
    heart(top,.272+.047*hit+.009*beat,.115*sin(t*4)*hit,satin,metal);
    for(int s:BOTH){flutter(top,s,.365);heart(top.add(v(0,0,.122*s)),.111,0,CANDY,GOLD);}
    bow(v(0,.361,0),.126);
   }
   case TRIDENT->{
    wand(.63);
    for(int i=-1;i<=1;i++){
     V p=top.add(v(i*.186,.247+.114*(1-abs(i)),.015*i));
     pipe(.025,GOLD,top,top.add(v(i*.153,.056,0)),p);
     heart(p,i==0?.111:.069,PI,satin,metal);
     if(i!=0)a.ribbonTail(top,i,.45);
    }
    heart(top,.102,0,CANDY,GOLD);
   }
   case SHIELD->{
    top=ZERO;
    heart(top,.462+.029*use,0,satin,metal);
    for(int s:BOTH){
     heart(v(0,0,s*.199),.224,0,CREAM,GOLD);
     heart(v(0,0,s*.271),.114+.018*beat,0,CANDY,GOLD);
     bow(v(0,-.328,.137*s),.173);
    }
   }
   case BOW,CROSSBOW->{
    boolean cross=a.type==CROSSBOW;
    if(cross)wand(.529);
    top=cross?v(0,.35,0):ZERO;
    for(int s:BOTH){
     V mid=top.add(cross?v(s*.286,.166,0):v(.175,s*.342,0));
     V end=top.add(cross?v(.484*s,-.149-.082*use,0):v(-.219-.14*use,.547*s,0));
     leaf(top,mid.add(v(0,.123*s,0)),mid,.061,.041,satin,GOLD);
     leaf(mid,mid.lerp(end,.4).add(cross?v(.092*s,.025,0):v(0,.215*s,0)),end,.046,.039,CREAM,GOLD);
     line(end,cross?v(0,.19-.26*use,0):v(-.219-.472*use,0,0),.006,rose);
     flutter(mid,s,.105+.12*use);ball(end,.031,GOLD);
    }
    heart(top.add(v(0,.036*use,0)),.105+.022*use,0,satin,GOLD);
   }
   case SHEARS->{
    top=v(0,.132,0);
    for(int s:BOTH){
     double d=s*(1-.55*hit);
     V base=v(d*.116,-.032,0);V prev=base.add(curve(0,.089));
     for(int j=1;j<=18;j++){V next=base.add(curve(j*PI/9,.089));line(prev,next,.018,satin);prev=next;}
     line(base.add(v(0,.04,0)),top,.026,GOLD);
     leaf(top,v(-d*.063,.336,0),v(-d*.179,.481,0),.04,.024,metal,CREAM);
    }
    heart(top,.061,0,CANDY,GOLD);
   }
   case FISHING_ROD->{
    wand(.205);top=v(.092,.914,0);pipe(.022,satin,ZERO,v(-.039,.589,0),top);
    V bob=v(.174+.061*sin(t*3),.243,0);
    line(top,bob,.005,CREAM);heart(bob,.064,.21*sin(t*4),satin,GOLD);
    bow(v(0,.164,0),.115);
   }
   default->throw new IllegalArgumentException(a.type.key);
  }
  return top;
 }
 void worn(int bone){
  int sign=bone==2||bone==8?-1:1;
  switch(a.type){
   case HELMET->{
    course(.519,.104,.298,.301,.016,.043,CREAM,GOLD);
    for(int s:BOTH){
     box(v(s*.277,.274,0),.035,.172,.252,0,satin);
     for(int i=1;i<=3;i++)ball(v(s*.072*i,.482+.016*i,-.327),.03,metal);
     flutter(v(.264*s,.393,-.203),s,.158);
     for(int j=0;j<4;j++)ball(v(.32*s,.29+.078*sin(j*.93),.109*j-.161),.033,CREAM);
     bow(v(.301*s,.267,.137),.112);
    }
    heart(v(0,.499,-.333),.11,0,satin,GOLD);
    bow(v(0,.407,.335),.204);
   }
   case CHESTPLATE->{
    if(bone==1){
     box(v(0,-.349,0),.275,.381,.151,0,CREAM);
     for(int s:BOTH){
      V p=v(0,-.273,.176*s);
      for(int dir:BOTH){
       V outer=v(.276*dir,-.041,.17*s);
       leaf(p,outer.add(v(.01,-.11,0)),outer,.088,.045,satin,GOLD);
       for(int j=0;j<4;j++)ball(v((.072+j*.054)*dir,-.389-j*.061,.167*s),.029,metal);
      }
      heart(p,.139+.016*beat,0,satin,GOLD);
      heart(p.add(v(0,0,.062*s)),.064,0,CANDY,CREAM);
     }
     course(-.557,.128,.288,.169,.04,.031,satin,GOLD);
     bow(v(0,-.601,.21),.209);
    }else{
     ball(v(0,.009,0),.232,satin);
     course(.032,.132,.179,.172,.046,.026,CREAM,GOLD);
     bow(v(0,.059,-.225),.146);
    }
   }
   case LEGGINGS->{
    box(v(0,-.226,0),.14,.229,.146,0,CREAM);
    course(-.056,.171,.149,.153,.068,.037,satin,metal);
    course(-.326,.115,.149,.158,.04,.026,satin,GOLD);
    heart(v(0,-.341,-.182),.067,0,rose,CREAM);
    for(int i=0;i<4;i++)ball(v(sign*.15,-.106-i*.083,0),.024,GOLD);
   }
   case BOOTS->{
    course(-.443,.276,.169,.168,-.06,.011,satin,CREAM);
    box(v(0,-.684,-.064),.168,.082,.211,0,satin);
    box(v(0,-.754,-.064),.172,.028,.218,0,metal);
    bow(v(0,-.504,-.205),.147);
    flutter(v(.139*sign,-.559,.121),sign,.116);
   }
   case ELYTRA->{
    bow(v(0,-.233,.312),.168);
    for(int s:BOTH){
     V base=v(s*.072,-.272,.289);
     for(int k=0;k<2;k++){
      double span=(.451+.301*use)*(1-.36*a.dive)*(k==0?1:.73);
      V axis=v(s*span,(k==0?.123+.286*use:-.552+.067*use),.156+.076*sin(t*3+s*.21)+.53*a.dive);
      V mid=base.add(axis);
      V prev=null;int n=low?12:32;
      for(int j=0;j<=n;j++){
       double theta=2*PI*j/n;
       V delta=axis.mul(cos(theta)).add(v(-axis.y(),axis.x(),0).norm().mul((k==0?.336:.286)*sin(theta)*(1+.25*cos(theta))));
       double fluting=(1+cos(theta))*(.044*cos(theta*5)-.019);
      double curl=(k==0?.23:-.126)*pow(.5+.5*cos(theta),4);
      V end=mid.add(delta.mul(1+fluting)).add(v(0,curl,.043*sin(theta*2+t*2)+k*.054));
      if(!low&&j%4==0)ball(end.lerp(mid,.16),.024,CREAM);
       if(prev!=null){
        V x=prev.lerp(mid,.084),y=end.lerp(mid,.084);
        quad(prev,x,y,end,j%4==0?GOLD:rose);
        g.triangle(x,y,mid,color(mix(satin,CREAM,.45+.25*cos(3*theta)),.79));
        if(j%(n/4)==0)line(mid,end,.008,GOLD);
       }
       prev=end;
      }
      heart(mid.add(v(0,0,.073)),.116+.028*use,.29*s,rose,GOLD);
      heart(mid.add(v(0,0,.129)),.058,.29*s,CREAM,GOLD);
      if(k==1)a.ribbonTail(mid.add(v(0,-.075,.022)),s,.471);
     }
    }
   }
   default->throw new IllegalArgumentException(a.type.key);
  }
 }
}
