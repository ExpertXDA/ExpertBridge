package dev.expertbridge.appearance.client;

import static dev.expertbridge.appearance.client.Geometry.*;
import static dev.expertbridge.appearance.common.EquipmentSkins.Type.*;
import static java.lang.Math.*;
import java.util.*;

/** Suspended enamel tiles. Width, bevel and depth belong to each fragment,
 * with no transparent shells or coplanar plaques on the flight surfaces. */
final class SeraphChoir extends Atelier {
 static final int IVORY=0xf4f0e8,SILVER=0xd5dceb,GOLD=0xd5ad69,INK=0x7971a6,SKY=0xb3e5ff;
 final double open;
 final V pivot;
 SeraphChoir(SkinArt a){
  super(a);open=smooth(1,3,a.inspect)*(1-smooth(5,6.5,a.inspect));
  pivot=a.type==SHIELD||a.type==BOW?ZERO:v(0,.492,0);
 }
 V move(V p,int index){
  double q=2.1*t-index*.6;
  V drift=p.add(v(.01*sin(q),.011*cos(q),.014*sin(q*.84)));
  if(open<=0||!a.type.hand())return drift;
  double angle=index*2.39+t*1.41;
  return drift.lerp(pivot.add(v(.344*cos(angle),.371*sin(angle),.182*sin(angle*2.2))),open);
 }
 void facet(V begin,V end,double width,double depth,int edge){facet(begin,end,width,depth,edge,false);}
 void facet(V begin,V end,double width,double depth,int edge,boolean shard){
  V dir=end.sub(begin).norm(),across=v(dir.y(),-dir.x(),0).norm(),normal=across.cross(dir).norm();
  if(a.type==ELYTRA&&shard){
   // During gliding the body is horizontal. Rotate the feather around its
   // own long axis so that the trailing edge catches light from above.
   double roll=-copySign(.86,begin.x())*use*(1-a.dive*.61);
   across=across.mul(cos(roll)).add(normal.mul(sin(roll)));
   normal=across.cross(dir).norm();
  }
  double[] u={0,.18,.72,1},scale=a.type==SWORD&&shard?new double[]{.89,1,.97,.86}:new double[]{.37,1,.77,.013};
  V[] last=null;
  for(int j=0;j<u.length;j++){
   V p=begin.lerp(end,u[j]),x=across.mul(width*scale[j]),z=normal.mul(depth*scale[j]);
   V[] row={p.sub(x),p.sub(x.mul(.76)).add(z.mul(.56)),p.add(z),p.add(x.mul(.76)).add(z.mul(.56)),p.add(x),
     p.add(x.mul(.76)).sub(z.mul(.56)),p.sub(z),p.sub(x.mul(.76)).sub(z.mul(.56))};
   for(int k=0;k<8;k++){
    int next=(k+1)%8;
    if(last!=null)quad(last[k],row[k],row[next],last[next],k==0||k==3||k==4||k==7?edge:j==1?GOLD:k==1||k==5?IVORY:SILVER);
    if(j==0||j==3)tri(row[k],row[next],p,edge);
   }
   last=row;
  }
 }
 void tile(V b,V e,double width,int id){
  V shift=move(b.lerp(e,.5),id).sub(b.lerp(e,.5));
  V axis=e.sub(b).rotZ(.19*hit*sin(PI*a.hit-id*.56)+open*(a.inspect*1.52+id*2.4));
  V start=b.lerp(e,.5).add(shift).sub(axis.mul(.5));
  facet(start,start.add(axis),width,width*.52,metal,a.type==SWORD&&id<4);
 }
 void core(V p,double r){
  ball(p,r,GOLD);
  for(int s:BOTH){
   V x=p.add(v(0,0,r*.78*s));
   ball(x,r*.679,SKY);
   if(!low)a.spark(x.add(v(0,0,r*.64*s)),.31*r);
  }
 }
 void stave(double h){
  V b=v(0,-.165,0);
  pipe(.032,INK,b,v(0,h,0));
  for(int j=0;j<5;j++)box(b.add(v(0,j*(h+.16)/5,0)),.041,.014,.04,0,j==0?metal:GOLD);
  facet(b,b.sub(v(0,.11,0)),.046,.029,GOLD);
 }
 V held(){
  V top=v(0,.615,0);
  switch(a.type){
   case SWORD->{
    top=v(0,.173,0);stave(.184);
    V last=top;
    for(int i=0;i<5;i++){
     double x=hit*.047*sin(a.hit*PI*2-i*.61);
     V p=v(x,.211+i*.155,0),tip=p.add(v(.008*sin(3*t-i),i==4?.221:.133,0));
     line(last,move(p,i),.007,SKY);last=move(tip,i);
     tile(p,tip,.085-.004*i,i);
    }
    for(int s:BOTH)for(int j=0;j<3;j++)
     facet(top.add(v(s*j*.056,0,0)),top.add(v(s*(.139+.089*j),.051+.048*j,0)),.035,.021,GOLD);
   }
   case AXE->{
    stave(.745);
    for(int i=0;i<3;i++){
     V p=v(.048,.643+(i-1)*.056,0);
     V blade=v(.37-.032*abs(i-1),.622+.245*(i-1),0);
     tile(p,blade,.107,i);
     line(top,move(blade,i),.009,SKY);
    }
    facet(top,v(-.165,.703,0),.067,.046,GOLD);
   }
   case PICKAXE,HOE->{
    stave(.63);
    for(int s:BOTH){
     if(s<0&&a.type==HOE)continue;
     V joint=v(s*.217,.693,0),end=v(s*.403,.438+.082*hit,0);
     tile(top,joint,.058,s+1);tile(joint,end,a.type==HOE?.075:.057,s+2);
     pipe(.009,SKY,top,move(joint,s+1),move(end,s+2));
    }
   }
   case SHOVEL->{
    stave(.56);top=v(0,.525,0);
    for(int i=-1;i<=1;i++)tile(top.add(v(i*.041,.031,0)),v(i*.142,.99-.097*abs(i),0),.057,1+i);
   }
   case BOW,CROSSBOW->{
    boolean cross=a.type==CROSSBOW;
    if(cross)stave(.55);
    top=cross?v(0,.318,0):ZERO;
    for(int s:BOTH){
     V last=top;
     for(int i=1;i<=3;i++){
      double u=i/3.;
      V next=top.add(cross?v(s*u*.498,.144*sin(PI*u)-(.123+.093*use)*u,0):v(.133*sin(PI*u)-u*(.2+.127*use),s*u*.595,0));
      tile(last.lerp(next,.051),next,.064-.005*i,s*i);line(move(last,s*i),move(next,s*i),.007,SKY);
      last=next;
     }
     line(move(last,s*3),cross?v(0,.196-.266*use,0):v(-.20-.473*use,0,0),.008,SKY);
     if(cross)line(v(.049*s,.04,0),v(.049*s,.565,0),.012,GOLD);
    }
   }
   case SHIELD,MACE->{
    boolean wall=a.type==SHIELD;
    if(wall)top=ZERO;else stave(.621);
    for(int j=0;j<6;j++){
     double angle=j*PI/3+(wall?.052*sin(2*t):t*.85);
     V d=v(0,1,0).rotZ(angle).rotX(wall?0:.62).rotY(wall?0:.92*sin(angle*2));
     V begin=top.add(d.mul(wall?.11+.045*use:.093));
     V tip=top.add(d.mul(wall?.475+.054*use:.312-.059*hit));
     tile(begin,tip,wall?.143:.099,j);
     line(top,move(begin,j),.011,SKY);
    }
    hoop(top,wall?.254:.178,.014,.24,t*.21,GOLD);
    if(!wall){
     ball(top,.149,SKY);hoop(top,.2,.018,1.25,t*.57,metal);
     for(int j:BOTH)facet(top.add(v(j*.16,0,0)),top.add(v(0,.154,j*.138)),.069,.046,GOLD);
    }
   }
   case TRIDENT->{
    stave(.641);
    for(int j=-1;j<=1;j++){
     V base=v(j*(.151-.047*use),.729,0);
     tile(base,base.add(v(j*.046,.378-.081*abs(j),0)),.047,j+1);
     line(top,move(base,j+1),.013,SKY);
    }
   }
   case FISHING_ROD->{
    stave(.237);top=v(0,.189,0);
    for(int i=0;i<4;i++)tile(top.add(v(.037*i,.186*i,0)),top.add(v(.037*(i+1),.186*(i+1),0)),.027,i);
    V p=v(.234+.069*sin(2*t),.241,0);
    line(v(.148,.938,0),p,.005,SKY);facet(p.add(v(0,.066,0)),p.sub(v(0,.078,0)),.048,.036,metal);
   }
   case SHEARS->{
    top=v(0,.129,0);
    for(int s:BOTH){
     double d=s*(1-.63*hit);
     V p=v(.123*d,-.013,0);
     hoop(p,.079,.019,0,0,GOLD);line(p,top,.019,INK);
     tile(top,v(-.167*d,.532,0),.041,s+1);
    }
   }
   default->throw new IllegalArgumentException(a.type.key);
  }
  core(top,a.type==SHIELD||a.type==MACE?.111:.057);
  return top;
 }
 void worn(int bone){
  int sign=bone==2||bone==8?-1:1;
  double lift=.017*sin(t*2.7);
  switch(a.type){
   case HELMET->{
    course(.56,.158,.302,.309,.021,.081,IVORY,GOLD);
    for(int s:BOTH){
     box(v(s*.277,.286,0),.046,.171,.284,0,SILVER);
     facet(v(s*.298,.467,-.302),v(s*.212,.086,-.325),.062,.037,metal);
     for(int j=0;j<3;j++){
      V p=v(.302*s,.348+j*.042,-.13+j*.106);
      facet(p,p.add(v(s*(.154-.022*j),.212+lift,.094)),.045,.027,GOLD);
     }
    }
    V p=v(0,.622+lift,-.285);
    facet(p.add(v(0,.134,0)),p.sub(v(0,.128,0)),.064,.046,SKY);core(p,.044);
   }
   case CHESTPLATE->{
    if(bone==1){
     course(.009,.738,.279,.153,.011,.021,INK,metal);
     for(int s:BOTH)for(int j=0;j<3;j++){
      double y=-.033-.18*j;
      for(int f:BOTH)
       facet(v(.284*s,y,.194*f),v(.008*s,y-.206+lift,.223*f),.098,.041,j==1?metal:GOLD);
     }
     core(v(0,-.249,-.222),.098);
     hoop(v(0,-.249,-.267),.133,.012,0,t,GOLD);
    }else{
     course(.123,.249,.178,.177,.04,.027,SILVER,metal);
     for(int i=0;i<3;i++){
      double y=.195-.088*i+lift;
      facet(v(0,y,-.111),v(.329*sign,y+.045,-.089),.078,.119,GOLD);
     }
    }
   }
   case LEGGINGS->{
    course(.008,.469,.146,.146,.02,.03,INK,metal);
    for(int j=0;j<3;j++){
     double y=-.153*j+.008*sin(t*3+j);
     course(y,.105,.161,.166,.049,.062,IVORY,j==2?metal:GOLD);
    }
   }
   case BOOTS->{
    course(-.434,.307,.157,.167,.046,0,IVORY,GOLD);
    box(v(0,-.707,-.047),.169,.063,.217,0,metal);
    for(int j=0;j<2;j++)facet(v(sign*.145,-.661,.014),v(sign*(.219+.061*j),-.34-.099*j+lift,.178),.048,.035,GOLD);
    core(v(0,-.584,-.192),.048);
   }
   case ELYTRA->{
    for(int s:BOTH){
     V pin=v(s*.134,-.143,.251);
     core(pin,.077);
     V last=pin;
     for(int i=0;i<8;i++){
      double u=i/7.,phase=(t-i*.046)*2.59;
      double flight=smooth(.19*u,.837+.143*u,use);
      double wave=sin(phase)*(.024+.038*flight);
      V rest=v(.143+.278*(1-u),.093-.543*u,.057+.309*u);
      V open=v(.211+.647*(1-u),.353-.688*u,.376-.231*u);
      V start=rest.lerp(open,flight).add(v(0,wave,.021*cos(phase)));
      V restTip=v(1.006-.926*u,.343-1.466*pow(u,.83),.19+.566*u);
      V openTip=v(1.718-.981*pow(u,1.61),.608-1.525*u,.967-.803*u+.12*sin(PI*u));
      V end=restTip.lerp(openTip,flight).add(v(0,wave*1.72,.05*sin(phase)));
      start=start.lerp(v(.392-.188*u,.024-.621*u,.21+.27*u),a.dive);
      end=end.lerp(v(.812-.633*u,-.24-.92*u,.921+.361*u),a.dive);
      V from=pin.add(v(s*start.x(),start.y(),start.z())),to=pin.add(v(s*end.x(),end.y(),end.z()));
      if(i==0){
       V bend=pin.lerp(from,.53).add(v(0,.106,.019));
       facet(pin,bend,.078,.045,GOLD);facet(bend,from,.073,.043,GOLD);
       line(pin,from,.015,SKY);
       facet(pin.add(v(.01*s,-.005,.014)),pin.add(v(.133*s,-.431,.115)),.071,.036,metal);
      }else line(last,from,.019,GOLD);
      last=from;
      facet(from,to,.079+.033*flight,.049,i==0||i==7?metal:GOLD,true);
      ball(from,.028,GOLD);
      if(i%2==0)ball(from.add(v(0,0,.022)),.019,SKY);
     }
    }
   }
   default->throw new IllegalArgumentException(a.type.key);
  }
 }
}
