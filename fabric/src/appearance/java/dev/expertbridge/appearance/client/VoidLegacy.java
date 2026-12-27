package dev.expertbridge.appearance.client;

import static dev.expertbridge.appearance.client.Geometry.*;
import static dev.expertbridge.appearance.common.EquipmentSkins.Type.*;
import static java.lang.Math.*;
import java.util.*;

final class VoidLegacy extends Atelier {
 static final int INK=0x08070c,ONYX=0x221f2b,SILK=0x494352,BONE=0xf4f2ff;
 final double pulse;
 VoidLegacy(SkinArt a){super(a);pulse=.5+.5*sin(t*3.1);}
 void root(V start,V pull,V tip,double w,double phase){
  var pts=new ArrayList<V>();
  int m=low?5:12;double[] widths=new double[m+1];
  for(int j=0;j<=m;j++){
   double u=(double)j/m;
   V mid=start.lerp(pull,u).lerp(pull.lerp(tip,u),u);
   pts.add(mid.add(v(.048*sin(t*2.7-u*5+phase),0,.041*cos(t*2+phase-u*4)).mul(u)));
   widths[j]=w*(1-u*u)*(.81+.13*sin(7*u+t*4))+.002;
  }
  g.tube(pts,widths,low?4:8,color(INK,1));
  if(!low)for(int j=0;j<m;j++){
   V q=pts.get(j).add(v(0,0,widths[j]*.93));
   line(q,pts.get(j+1).add(v(0,0,widths[j+1]*.93)),widths[j]*.112,SILK);
  }
 }
 void socket(V p,double r){
  ball(p,r,INK);
  for(int side:BOTH){
   V eye=p.add(v(0,0,side*r*.85));
   ball(eye,r*(.38+.08*pulse+.134*show),BONE);
   if(!low)a.spark(eye.add(v(0,0,side*r*.39)),.027);
  }
 }
 void shaft(double h){
  V last=v(0,-.17,0);
  for(int j=1;j<=6;j++){
   V next=v(j<4?0:.019*sin(1.7*j),-.17+(h+.17)*j/6,0);
   line(last,next,.039+.005*sin(j),j%2==0?INK:ONYX);
   if(!low)line(last,last.lerp(next,.12),.046,j==1||j==6?metal:SILK);
   last=next;
  }
  if(!low)for(int side:BOTH){
   V start=v(0,-.125,.031*side);
   for(int i=1;i<=12;i++){
    V pt=v(.046*sin(1.12*i),-.125+(h+.1)*i/12,.046*side*cos(1.12*i));
    line(start,pt,.008,SILK);start=pt;
   }
  }
  ball(v(0,-.17,0),.044,metal);
 }
 V held(){
  V top=v(0,.63,0);
  switch(a.type){
   case SWORD->{
    top=v(0,.162,0);shaft(.19);
    V end=v(-.115+.19*hit,1.044,0),bend=v(.194+.037*pulse,.67,0);
    leaf(top,bend,end,.119,.052,ONYX,metal);
    for(int s:BOTH){
     root(top,v(s*.29,.09,.014),v(.256*s,.36+.119*hit,0),.066,s);
     V last=top;
     for(int i=1;i<=9;i++){
      double u=i*.1;
      V next=top.lerp(bend,u).lerp(bend.lerp(end,u),u).add(v(.016*sin(11*i),0,.059*s*pow(sin(u*PI),.64)*(1.33-.66*u)));
      line(last,next,.013*(1.32-u),BONE);last=next;
     }
    }
    socket(top,.076);
   }
   case AXE->{
    shaft(.71);
    V outer=v(.326-.104*hit,.66,0);
    leaf(v(.181,.354,0),outer.add(v(.18,0,0)),v(.299,.901,0),.109,.061,ONYX,metal);
    leaf(v(-.14,.794,0),v(.064,.564,0),outer,.133,.066,INK,SILK);
    root(top,v(-.25,.62,0),v(-.18,.428,0),.085,1);socket(top,.094);
   }
   case PICKAXE,HOE->{
    shaft(.69);socket(top,.085);
    for(int s:BOTH){
     if(s<0&&a.type==HOE){root(top,v(-.176,.58,0),v(-.137,.8,0),.073,0);continue;}
     V tip=v(s*(.408-.082*hit),.375-.04*hit,0);
     leaf(top,v(s*.389,.86-.135*hit,0),tip,.076,.045,ONYX,metal);
     root(top,v(s*.34,.887,0),tip.add(v(-s*.089,.157,0)),.033,s);
    }
   }
   case SHOVEL->{
    shaft(.532);top=v(0,.505,0);
    V point=v(.096*hit,.985,0);
    leaf(top,v(-.044,.838,0),point,.155,.066,ONYX,metal);
    for(int s:BOTH)root(top,v(.245*s,.677,0),point,.044,s);
    socket(v(0,.596,0),.069);
   }
   case TRIDENT->{
    shaft(.61);top=v(0,.553,0);
    for(int i=-1;i<=1;i++){
     double d=i*(1-.57*use);
     V tip=v(d*(.143+.036*sin(t*2+i)),1.12-.094*abs(i),.04*i);
     leaf(top,v(.296*d,.712,0),tip,.055,.033,ONYX,metal);
     root(top,v(.184*d,.84,.013),tip,.029,i);
    }
    socket(top,.071);
   }
   case MACE->{
    shaft(.59);socket(top,.186-.02*hit);
    for(int j=0;j<(low?6:11);j++){
     double r=.28+.035*sin(3*t+j)-.032*hit;
     V d=v(r,0,0).rotZ(j*2.4+t*.6).rotX(j*.61);
     root(top,top.add(d.mul(1.31)),top.add(d.rotZ(.71)),.059,j);
    }
   }
   case BOW,CROSSBOW->{
    boolean cross=a.type==CROSSBOW;
    if(cross)shaft(.524);top=cross?v(0,.353,0):ZERO;
    V tension=cross?v(0,.18-.26*use,0):v(-.221-.461*use,0,0);
    for(int s:BOTH){
     V tip=cross?v(s*.465,-.11*use+.182,0):v(-.221-.143*use,s*.58,0);
     V joint=top.add(cross?v(s*.318,.203,0):v(.163,.443*s,0));
     leaf(top,joint,tip,.064,.043,ONYX,metal);
     root(top,joint.add(v(.05,.12*s,.026)),tip,.048,s);
     line(tip,tension,.007,BONE);
     if(cross)root(top,v(.132*s,.44,.067),v(0,.544,.066),.034,s);
    }
    socket(top,.069);
   }
   case SHIELD->{
    top=ZERO;
    V apex=v(0,.394,0),tip=v(0,-.565,0);
    for(int side:BOTH){
     V outer=v(side*(.349+.037*use),.176,0);
     V shoulder=v(.21*side,.426,.014),base=v(.27*side,-.182,0);
     V[] edge={apex,shoulder,outer,base,tip};
     for(int face:BOTH){
      V eye=v(0,0,.112*face);
      for(int j=0;j<4;j++)tri(edge[j],edge[j+1],eye,j%2==0?ONYX:INK);
      for(int j=0;j<3;j++){
       V x=v(.31*side,.265-j*.145,.03*face);
       V end=v(0,-.066-.153*j,.083*face);
       leaf(x,v(side*.198,.026-j*.18,.136*face),end,.073,.021,ONYX,SILK);
      }
     }
     pipe(.014,metal,edge);
     root(base,v(side*(.423+.064*use),.369,.036),v(side*(.208+.104*use),.58,.043),.069,side);
    }
    socket(top,.159);
   }
   case SHEARS->{
    top=v(0,.128,0);
    for(int s:BOTH){
     double d=s*(1-.56*hit);
     V loop=v(.125*d,-.01,0);
     hoop(loop,.087,.026,0,0,SILK);
     line(loop,top,.033,INK);
     leaf(top,v(-.274*d,.325,0),v(-.119*d,.528,0),.064,.027,ONYX,metal);
    }
    socket(top,.055);
   }
   case FISHING_ROD->{
    shaft(.22);top=v(0,.205,0);
    V tip=v(.194+.103*hit,.956,0);
    leaf(top,v(-.064,.769,0),tip,.036,.03,ONYX,metal);
    V lure=v(.19+.067*sin(3*t),.269,.043);
    line(tip,lure,.0055,BONE);socket(lure,.051);
    hoop(v(.081,.128,0),.077,.022,0,0,SILK);
   }
   default->throw new IllegalArgumentException(a.type.key);
  }
  return top;
 }
 void worn(int bone){
  int sign=bone==2||bone==8?-1:1;
  switch(a.type){
   case HELMET->{
    course(.557,.173,.299,.298,.047,.067,ONYX,mix(metal,INK,.68));
    box(v(0,.248,.251),.282,.246,.046,0,INK);
    for(int s:BOTH){
     leaf(v(.279*s,.47,.311),v(.153*s,.24,.347),v(0,.093,.308),.094,.038,ONYX,SILK);
     leaf(v(.061*s,.492,.301),v(.126*s,.319,.344),v(0,.21,.359),.027,.023,INK,metal);
    }
    for(int s:BOTH){
     box(v(s*.268,.238,0),.043,.18,.285,0,ONYX);
     leaf(v(.224*s,.453,-.253),v(.36*s,.677,-.16),v(s*.244,.834,.03),.058,.064,INK,SILK);
     leaf(v(s*.316,.407,-.304),v(s*.206,.284,-.357),v(s*.234,.091,-.32),.077,.052,ONYX,INK);
     leaf(v(s*.025,.253,-.341),v(s*.159,.268,-.347),v(s*.217,.331,-.345),.027,.023,BONE,BONE);
    }
    leaf(v(0,.524,-.332),v(0,.354,-.369),v(0,.096,-.322),.057,.042,ONYX,SILK);
   }
   case CHESTPLATE->{
    if(bone==1){
     course(.014,.748,.282,.159,.012,.014,INK,mix(ONYX,metal,.43));
     for(int s:BOTH)for(int j=0;j<3;j++)
      leaf(v(s*.299,-.045-.153*j,.152),v(s*.212,-.083-.168*j,.225),v(0,-.268-.165*j,.194),.081,.044,ONYX,SILK);
     for(int s:BOTH)for(int j=0;j<4;j++){
      double y=-.094-.133*j;
      leaf(v(s*.316,y,-.156),v(s*.198,y-.17,-.264),v(0,y-.105,-.206),.086,.034,j%2==0?ONYX:INK,SILK);
     }
     socket(v(0,-.262,-.214),.102+.009*pulse);
     for(int i=0;i<5;i++)ball(v(0,-.091-i*.119,.193),.054-.004*i,ONYX);
    }else{
     course(.195,.295,.172,.177,.088,.097,ONYX,metal);
     leaf(v(0,.143,0),v(sign*.143,.306,0),v(sign*.282,.224,0),.079,.112,INK,SILK);
    }
   }
   case LEGGINGS->{
    for(int i=0;i<3;i++)course(.014-i*.143,.167,.152,.156,.07,.041,i==1?INK:ONYX,i==2?mix(metal,ONYX,.53):SILK);
    leaf(v(0,-.24,-.181),v(sign*.092,-.356,-.22),v(0,-.524,-.176),.094,.043,ONYX,metal);
   }
   case BOOTS->{
    course(-.446,.311,.163,.167,.04,0,INK,metal);
    box(v(0,-.692,-.104),.163,.077,.15,0,ONYX);
    for(int s:BOTH)root(v(s*.126,-.72,-.237),v(s*.201,-.49,-.128),v(s*.152,-.422,.166),.055,s);
   }
   case ELYTRA->{
    for(int side:BOTH){
     V base=v(.102*side,-.11,.242);
     V[] old=null;
     int n=low?9:24;
     for(int j=0;j<=n;j++){
      double f=(double)j/n,scallop=abs(sin(3*PI*f)),wave=sin(3*t-f*5+side*.31);
      V rest=v(.18+.51*sin(PI*f),-.098-1.11*f,.24+.17*f);
      V open=v(1.63-.77*f,.43-1.36*f,.35+.44*f);
      V wing=rest.lerp(open.lerp(v(.61-.26*f,-.2-.89*f,1.08+.31*f),a.dive),use).mul(1-.17*scallop);
      V d=v(side*wing.x(),wing.y()+.053*wave,wing.z()+.079*wave);
      V[] row=new V[6];
      for(int k=0;k<6;k++){
       double u=k*.2;
       row[k]=base.add(d.mul(u)).add(v(0,0,(.119+.074*scallop)*sin(PI*u)));
       if(old!=null&&k>0)quad(old[k-1],row[k-1],row[k],old[k],mix(INK,SILK,.12+.53*scallop*(1-.5*u)));
       if(j%(n/3)==0&&k>0)line(row[k-1],row[k],.048-.006*k,ONYX);
      }
      if(old!=null)line(old[5],row[5],.012,metal);
      if(j%(n/3)==0&&j!=0)root(row[4],row[5],row[5].add(v(.083*side,-.186+.05*wave,.075)),.032,j);
      old=row;
     }
    }
   }
   default->throw new IllegalArgumentException(a.type.key);
  }
 }
}
