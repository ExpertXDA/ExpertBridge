package dev.expertbridge.appearance.client;

import static dev.expertbridge.appearance.client.Geometry.*;
import static dev.expertbridge.appearance.common.EquipmentSkins.Type.*;
import static java.lang.Math.*;
import java.util.*;

/** Each lens has its own near and far stars, tint field and orbital plane. */
final class StarForge extends Atelier {
 static final int SKY=0x83c9ff,DUSK=0x151736,HAZE=0x7556bb,SUN=0xffdb91,MOON=0xeaf4ff;
 final double parallax;
 StarForge(SkinArt a){super(a);parallax=sin(a.view);}
 int cloud(double u,double v){
  double q=sin(u*7.7+v*5.2+t*.78+.23*parallax)+.51*sin(13*v-6*u-t*.53);
  return mix(DUSK,mix(HAZE,SKY,.28+.26*cos(v*5+t+parallax)),.48+.38*q);
 }
 void star(V p,double size,int c){
  if(low){ball(p,size*.51,c);return;}
  for(int j=0;j<4;j++){
   V d=v(0,size,0).rotZ(j*PI/2);
   V b=d.rotZ(PI/2).mul(.245);
   quad(p.sub(b),p.add(d),p.add(b),p.add(v(0,0,size*.35)),c);
  }
  a.spark(p,size*.39);
 }
 void spiral(V p,double size,int face){
  double spin=.63*t+parallax*.26;
  for(int arm=0;arm<3;arm++){
   V last=p;
   int n=low?5:15;
   for(int j=1;j<=n;j++){
    double u=(double)j/n,theta=spin+2*PI*arm/3-u*3.92;
    V pos=p.add(v(cos(theta)*u,.66*sin(theta)*u,face*.136*(1-u)).rotZ(.48).mul(size));
    line(last,pos,size*(.064-.049*u),mix(arm==1?SUN:MOON,HAZE,u));
    if(!low&&j%3==0)star(pos.add(v(.01*parallax,.016*sin(j),.014*face)),.072*size,MOON);
    last=pos;
   }
  }
  ball(p.add(v(0,0,.136*size*face)),size*.135,SUN);
 }
 void orbits(V p,double r){
  ball(p,r*.39,SUN);
  for(int i=0;i<3;i++){
   double tilt=1.19-.53*use+.18*sin(t+i),angle=i*PI/3+t*.49;
   hoop(p,r,.009,tilt,angle,i==1?metal:MOON);
   ball(p.add(v(r,0,0).rotZ(t*(1.71-i*.21)+i).rotX(tilt).rotZ(angle)),.019,i==2?SUN:SKY);
  }
 }
 void cluster(V p,double w,double h,int count){
  V last=null;
  for(int i=0;i<count;i++){
   double f=i/(count-1.);
   V pt=p.add(v(w*(f-.5+.026*parallax),h*(.41*sin(4*i+t*.37)+.33*f),.007*sin(i+t)));
   if(last!=null)line(last,pt,.003,SKY);
   star(pt,i%3==0?.032:.019,MOON);last=pt;
  }
 }
 void stem(double y){
  V b=v(0,-.17,0),e=v(0,y,0);
  line(b,e,.034,DUSK);
  for(int s:BOTH)line(b.add(v(s*.032,0,0)),e.add(v(s*.032,0,0)),.008,MOON);
  for(int i=0;i<4;i++)ball(b.lerp(e,i*.31),.042,i==0?metal:HAZE);
  hoop(b,.069,.009,1.14,t*.4,SUN);
 }
 void sky(V a0,V a1,V b1,V b0,V p,double width,double height){
  int c0=gas(a0,p,width,height),c1=gas(a1,p,width,height),c2=gas(b1,p,width,height),c3=gas(b0,p,width,height);
  a.ribbon(a0,a1,b1,b0,c0,c1,c2,c3);
 }
 int gas(V v,V p,double w,double h){
  V d=v.sub(p);
  double u=d.x()/w,vv=d.y()/h;
  double band=pow(max(0,1-abs(.34*u-vv+.19*sin(4*u+t*.66))),3);
  return color(mix(cloud(u*.52,vv*.57),SKY,.27*band),1);
 }
 void lens(V p,double width,double height,int n){
  int layers=low?3:8;
  for(int face:BOTH){
   V pole=p.add(v(0,0,.063*face));V[] last=null;
   for(int j=0;j<=n;j++){
    double th=j*2*PI/n;
    V[] row=new V[layers+1];
    for(int k=0;k<=layers;k++){
     double f=k/(double)layers;
     row[k]=pole.add(v(width*f*cos(th),height*f*sin(th),-.063*face*f*f));
     if(last!=null&&k>0)sky(last[k-1],last[k],row[k],row[k-1],p,width,height);
    }
    if(last!=null&&face==1)line(last[layers],row[layers],.017,metal);
    if(!low&&j%3==0)star(row[layers-1].add(v(0,0,.027*face)),width*.046,MOON);
    last=row;
   }
   spiral(pole.add(v(0,0,.004*face)),width*.87,face);
  }
 }
 V held(){
  V top=v(0,.64,0);
  switch(a.type){
   case SWORD->{
    top=v(0,.168,0);stem(.207);
    for(int s:BOTH){
     V last=top,rail=top;
     for(int i=1;i<=16;i++){
      double u=i/16.,w=(.081+.032*sin(PI*u))*(1-smooth(.73,1,u));
      V e=v(s*w,.185+.901*u,0),ridge=v(0,e.y(),.037*s);
      g.quad(last,e,ridge,rail,color(cloud(u,.11*s),.86));
      g.quad(last,e,v(0,e.y(),-.037*s),v(0,rail.y(),-.037*s),color(cloud(u,-.11*s),.86));
      line(last,e,.011,metal);
      if(i%3==0)star(ridge.add(v(.026*sin(i+t),0,.015*s)),.022,MOON);
      last=e;rail=ridge;
     }
     spiral(v(0,.452,s*.048),.111,s);
     leaf(top,v(.142*s,.06,0),v(.27*s,.231,0),.044,.023,HAZE,MOON);
    }
    orbits(top,.116);
   }
   case AXE->{
    stem(.774);
    leaf(v(-.14,.696,0),v(.156,.626,0),v(.312,.752,0),.115,.056,DUSK,MOON);
    leaf(v(.22,.343,0),v(.411,.686,0),v(.176,.962,0),.144,.066,cloud(.35,.47),metal);
    for(int s:BOTH)cluster(v(.176,.663,.074*s),.371,.197,6);
   }
   case PICKAXE,HOE->{
    stem(.68);
    for(int s:BOTH){
     if(a.type==HOE&&s<0)continue;
     V end=v(.424*s,.419,0);
     if(a.type==HOE)leaf(v(.116,.91,0),v(.521,.792,0),end,.091,.053,HAZE,metal);
     leaf(top,v(.336*s,.871,0),end,.058,.035,cloud(s,t*.18),metal);
    }
    cluster(top.add(v(.009,.051,.056)),.271,.112,4);
    star(top.add(v(0,0,.057)),.089,SUN);
   }
   case SHOVEL->{stem(.598);top=v(0,.751,0);lens(top,.154,.218,16);}
   case MACE->{stem(.623);ball(top,.123,HAZE);orbits(top,.247-.041*hit);star(top.add(v(0,0,.13)),.079,MOON);}
   case SHIELD->{top=ZERO;lens(top,.443,.443,low?16:36);hoop(top,.462+.068*use,.014,.61*use,.48*t,MOON);}
   case TRIDENT->{
    stem(.616);
    for(int j=-1;j<=1;j++){
     V p=v(.167*j,.938+.116*(1-abs(j)),0);
     pipe(.025,metal,top,v(.162*j,.737,0),p);
     star(p,.099,SUN);hoop(p,.079,.009,1.24,j+t,MOON);
    }
   }
   case BOW,CROSSBOW->{
    boolean cross=a.type==CROSSBOW;
    if(cross)stem(.552);
    top=cross?v(0,.334,0):ZERO;
    for(int s:BOTH){
     V tip=top.add(cross?v(.487*s,-.113-.107*use,0):v(-.211-.109*use,s*.614,0));
     V pull=top.add(cross?v(.331*s,.233,0):v(.163,.426*s,0));
     leaf(top,pull,tip,.074,.042,HAZE,MOON);
     for(int i=1;i<=5;i++){
      double u=.13*i+.27*(1-use)+.018*sin(t*4+i);
      V pt=top.lerp(pull,u).lerp(pull.lerp(tip,u),u);
      star(pt.add(v(0,0,.048)),.027,i==3?SUN:SKY);
     }
     line(tip,cross?v(0,.211-.287*use,0):v(-.211-.433*use,0,0),.006,SKY);
    }
    if(cross)orbits(top,.112);else star(top.add(v(0,0,.052)),.081,SUN);
   }
   case FISHING_ROD->{
    stem(.184);
    V tip=v(.107+.162*hit,.983,0);
    leaf(ZERO,v(-.023,.641,0),tip,.029,.017,DUSK,metal);
    top=v(.156+.042*sin(t*3),.278,0);line(tip,top,.005,MOON);
    ball(top,.067,HAZE);hoop(top,.107,.013,1.22,-.43,metal);
    star(tip,.041,MOON);
   }
   case SHEARS->{
    top=v(0,.132,0);
    for(int s:BOTH){
     V b=v(.135*s,-.017,0);hoop(b,.098,.019,.34,s*.62,HAZE);
     ball(b.add(v(.096,0,0).rotZ(t*s)),.022,SUN);line(b,top,.018,MOON);
     leaf(top,v(-s*.193,.361,0),v(-s*(.226-.161*hit),.473,0),.052,.023,HAZE,metal);
    }
    star(top,.062,SKY);
   }
   default->throw new IllegalArgumentException(a.type.key);
  }
  return top;
 }
 void worn(int bone){
  switch(a.type){
   case HELMET->{
    course(.557,.178,.296,.302,.044,.024,HAZE,MOON);
    box(v(0,.197,.275),.268,.228,.045,0,DUSK);
    cluster(v(0,.297,.337),.436,.197,7);
    star(v(0,.447,-.347),.071,SUN);
    for(int s:BOTH){
     box(v(s*.269,.214,0),.047,.203,.278,0,DUSK);
     orbits(v(.312*s,.279,.055),.091);
    }
    box(v(0,.317,-.302),.279,.104,.023,0,DUSK);
    cluster(v(0,.307,-.334),.449,.134,6);
    hoop(v(0,.611,0),.341,.009,1.33,.16*sin(t),metal);
   }
   case CHESTPLATE->{
    if(bone==1){
     course(.014,.729,.283,.158,.017,.024,DUSK,metal);
     for(int s:BOTH){
      V p=v(0,-.288,.216*s);
      orbits(p,.197);star(p.add(v(0,0,.09*s)),.127,SUN);
      cluster(v(0,-.588,.194*s),.42,.12,7);
     }
    }else{
     course(.128,.253,.189,.171,.051,.056,HAZE,metal);
     spiral(v(0,-.018,-.217),.134,-1);
     for(int j=0;j<3;j++)
      leaf(v(0,.024,.016),v((bone==2?-1:1)*.172,.271,.011),v((bone==2?-1:1)*(.277-.039*j),.091-.079*j,.02),.041,.124,HAZE,MOON);
    }
   }
   case LEGGINGS->{
    for(int j=0;j<5;j++)course(.014-.094*j,.089,.147,.152,.04,.021,cloud(.146*j,.5),j==4?metal:HAZE);
    cluster(v(0,-.283,-.184),.19,.176,4);
   }
   case BOOTS->{
    course(-.446,.31,.162,.18,.031,.011,DUSK,metal);
    box(v(0,-.689,-.068),.174,.079,.186,0,HAZE);
    cluster(v(0,-.657,-.277),.22,.094,5);
    hoop(v(0,-.485,0),.212,.009,1.34,.29*sin(3*t),SKY);
   }
   case ELYTRA->{
    for(int s:BOTH){
     V pin=v(s*.122,-.169,.243);
     int n=low?8:24;
     V[] old=null;
     V lens=pin.add(v(s*(.381+.41*use-.36*a.dive),-.465+.316*use-.301*a.dive,.367+.311*a.dive));
     for(int i=0;i<=n;i++){
      double theta=2*PI*i/n,f=sin(theta),u=.5+.5*cos(theta);
      double tip=pow(u,7),fan=.45+.31*use-.36*a.dive;
      double sweep=.274*tip+.073*sin(t*2-3*u);
      V end=lens.add(v(s*(fan*cos(theta)+.169*tip+.13*f),(.343+.114*use)*f+.411*cos(theta)+sweep,
        -.101*f+.258*tip+.052*sin(3*theta+t)));
      if(i==0){
       for(int arc=0;arc<3;arc++){
        V origin=pin.add(v(.01*s,-arc*.059,0)),last=origin;
        V tail=end.add(v(s*(.037-.114*arc),-.127*arc,.028));
        for(int z=1;z<=12;z++){
         double h=z/12.;
         V pt=origin.lerp(tail,h).add(v(0,(.204-.12*arc)*sin(h*PI),.063*sin(h*PI)));
         line(last,pt,arc==0?.014:.006,arc==0?metal:SKY);
         if(z%4==0)star(pt,.032,SUN);last=pt;
        }
       }
      }
      V[] row=new V[6];
      for(int j=0;j<=5;j++){
       double d=j/5.;
       row[j]=lens.lerp(end,d).add(v(0,0,-.093*d*d));
       if(i>0&&j>0)sky(old[j-1],row[j-1],row[j],old[j],lens,fan,.49);
      }
      if(old!=null)line(old[5],row[5],.019,metal);
      if(!low&&i%3==0)star(row[4].add(v(0,0,.033)),.034,MOON);
      old=row;
     }
     for(int q=0;q<3;q++){
      V end=lens.add(v(s*(.012+.154*q),-.816+.179*q+.04*sin(t*2+q),.132));
      V root=lens.add(v(s*.172*q,.047*q,-.067));
      leaf(root,root.lerp(end,.48).add(v(.13*s,0,.066)),end,.072,.036,cloud(.27*q,.6),MOON);
      star(end,.031,SKY);
     }
     line(pin,lens,.024,metal);
     spiral(lens.add(v(0,0,.033)),.31+.142*use,1);
     for(int k:BOTH)cluster(lens.add(v(0,k*.171,.063)),.42,.112,4);
    }
   }
   default->throw new IllegalArgumentException(a.type.key);
  }
 }
}
