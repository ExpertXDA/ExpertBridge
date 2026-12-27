package dev.expertbridge.appearance.client;

import static dev.expertbridge.appearance.client.Geometry.*;
import static dev.expertbridge.appearance.common.EquipmentSkins.Type.*;
import static java.lang.Math.*;
import java.util.*;

/** Stepped, interlocking beams with two different broad faces and a
 * coloured end grain. All apparent crossings have real depth. */
final class Axiom extends Atelier {
 static final int OBSIDIAN=0x171923,CHALK=0xe4e6f0,SPACE=0x9d85e8,RIFT=0x75dde8,BRASS=0xd5bb85;
 final double phase;
 Axiom(SkinArt a){super(a);phase=t*.67+a.show*1.52;}
 void beam(V p,V q,double r,int c,int border){
  if(p.sub(q).len()<.0001)return;
  V d=q.sub(p).norm(),right=d.cross(abs(d.z())>.99?v(1,0,0):v(0,0,1)).norm().mul(r);
  V up=d.cross(right);
  V[] section={right.add(up),right.sub(up),up.add(right).mul(-1),up.sub(right)};
  for(int j=0;j<4;j++){
   V x=section[j],y=section[(j+1)%4];
   if((j==1||j==3)&&r>.014&&!low){
    V m=x.lerp(y,.22),n=x.lerp(y,.86);
    quad(p.add(x),q.add(x),q.add(m),p.add(m),border);
    quad(p.add(m),q.add(m),q.add(n),p.add(n),j==1?c:mix(c,SPACE,.29));
    quad(p.add(n),q.add(n),q.add(y),p.add(y),c==OBSIDIAN?SPACE:OBSIDIAN);
   }else quad(p.add(x),q.add(x),q.add(y),p.add(y),j==0?border:j==2?mix(c,SPACE,.26):c);
  }
  for(V point:new V[]{p,q})quad(point.add(section[0]),point.add(section[1]),point.add(section[2]),point.add(section[3]),border);
 }
 void loop(V p,double r,double angle,double tilt,int c){
  V last=null;
  for(int j=0;j<=4;j++){
   V pt=p.add(v(r,0,0).rotZ(PI*j/2+angle).rotX(tilt));
   if(last!=null)beam(last,pt,r*.102,j%2==0?OBSIDIAN:c,j%2==0?metal:RIFT);
   last=pt;
  }
 }
 void twist(V p,double r){
  for(int i=0;i<3;i++)loop(p,r*(1-i*.25),phase*(i%2==0?1:-1)+i*.6,.37*sin(t+i),i==1?SPACE:CHALK);
  box(p,.211*r,.211*r,.211*r,phase,RIFT);
 }
 void shaft(double y){
  V end=v(0,y,0);
  beam(v(0,-.153,0),end,.034,OBSIDIAN,metal);
  beam(v(.03,-.078,.033),end.add(v(.03,0,.033)),.009,SPACE,RIFT);
  loop(v(0,-.178,0),.071,.785,.42*sin(t),CHALK);
 }
 V held(){
  V top=v(0,.655,0);
  switch(a.type){
   case SWORD->{
    top=v(0,.182,0);shaft(.17);
    for(int s:BOTH){
     V last=top.add(v(.06*s,0,0));
     beam(last,v(.246*s,.182,.032*s),.029,OBSIDIAN,BRASS);
     for(int j=1;j<=6;j++){
      V pt=top.add(v(s*(j==6?0:.061*cos(j*PI/2-.141+hit*.33)),j*.144,s*.058*sin(j*PI/2+.24*sin(phase))));
      beam(last,pt,.035,j%3==0?SPACE:s>0?CHALK:OBSIDIAN,metal);
      if(j==6)leaf(pt,pt.add(v(.025*s,.054,0)),pt.add(v(0,.132,0)),.031,.019,SPACE,metal);
      if(j%2==0)beam(last,pt.add(v(.014*s,0,.034)),.012,RIFT,RIFT);
      last=pt;
     }
    }
    loop(top,.119,phase,.2,SPACE);
   }
   case AXE->{
    shaft(.826);
    top=v(.166,.603,0);twist(top,.261);
    V a=v(.329,.862,0),b=v(.397,.581,0),c=v(.278,.349,0);
    beam(a,b,.055,CHALK,metal);beam(b,c,.055,OBSIDIAN,metal);
    beam(a,v(-.146,.771,0),.041,SPACE,CHALK);
   }
   case PICKAXE,HOE->{
    shaft(.708);
    for(int s:BOTH){
     if(a.type==HOE&&s<0)continue;
     V joint=top.add(v(.272*s,.051,.035*s));
     V tip=top.add(v(.405*s,-.202+.086*hit,-.02*s));
     beam(top,joint,.049,OBSIDIAN,CHALK);
     beam(joint,tip,.04,metal,SPACE);
     if(a.type==HOE){
      beam(top.add(v(0,.133,0)),tip.add(v(.076,0,0)),.034,SPACE,RIFT);
      beam(tip,joint.add(v(.174,-.048,.091)),.037,OBSIDIAN,metal);
     }
     loop(joint,.104,.785+.43*sin(t*s),phase,metal);
    }
    box(top,.067,.067,.067,phase,RIFT);
   }
   case SHOVEL->{
    shaft(.622);
    top=v(0,.748,0);
    for(int j=0;j<3;j++)loop(top,.224-j*.053,.163*sin(t+j)+hit*j*.47,hit*(j+1)*1.12,j==0?metal:SPACE);
    box(top,.047,.047,.047,phase,CHALK);
   }
   case MACE->{shaft(.638);a.tesseract(top,.248);box(top,.083,.083,.083,phase,SPACE);}
   case TRIDENT->{
    shaft(.585);top=v(0,.552,0);
    for(int j=-1;j<=1;j++){
     double x=j*(.158-.03*use);
     V base=v(x,.729,0),high=v(x,.964+.066*(1-abs(j)),.036*j);
     beam(top,base,.032,SPACE,metal);beam(base,high,.036,OBSIDIAN,RIFT);
     loop(high,.071,PI/4,phase*.26,metal);
     if(j<1)beam(base,base.add(v(.133,.058,.048)),.026,CHALK,OBSIDIAN);
    }
   }
   case SHIELD->{
    top=ZERO;
    for(int i=0;i<3;i++){
     double theta=i*2*PI/3+.122*use;
     V b=v(0,.506,0).rotZ(theta),e=b.rotZ(2*PI/3);
     V dir=e.sub(b).norm();
     V far=b.sub(dir.mul(.062)).add(v(0,0,.065));
     V near=e.add(dir.mul(.055)).add(v(0,0,-.071));
     beam(far,near,.066,i==0?CHALK:i==1?SPACE:OBSIDIAN,metal);
     V inside=b.lerp(e,.5).mul(.56);
     beam(inside.sub(dir.mul(.226)),inside.add(dir.mul(.226)),.041,OBSIDIAN,RIFT);
     loop(b.mul(.611+.117*use),.082,theta+phase,.19,BRASS);
    }
    twist(v(0,0,.045),.129);
   }
   case BOW,CROSSBOW->{
    boolean cross=a.type==CROSSBOW;
    if(cross)shaft(.541);top=cross?v(0,.348,0):ZERO;
    for(int s:BOTH){
     V one=top.add(cross?v(.221*s,.131,0):v(.122,.297*s,0));
     V end=top.add(cross?v(.472*s,-.129-.067*use,.025*s):v(-.211-.141*use,.563*s,0));
     beam(top,one,.041,OBSIDIAN,RIFT);beam(one,end,.037,CHALK,metal);
     for(int i=0;i<2;i++)loop(top.lerp(one,.63+i*.38),.094+i*.018,PI*.25+s*use,.39*sin(phase)+.61*i,SPACE);
     line(end,cross?v(0,.179-.254*use,0):v(-.211-.454*use,0,0),.007,RIFT);
    }
    if(cross)twist(top,.132);
   }
   case FISHING_ROD->{
    shaft(.242);V p=v(0,.242,0);
    for(int j=1;j<=6;j++){
     V n=v(.027*j,.242+.124*j,.037*cos(j+phase));
     beam(p,n,.022,j%2==0?SPACE:OBSIDIAN,metal);p=n;
    }
    top=v(.193+.061*sin(t*3),.231,0);
    line(p,top,.005,RIFT);box(top,.054,.054,.054,phase,SPACE);loop(top,.102,-phase,.48,CHALK);
   }
   case SHEARS->{
    top=v(0,.121,0);
    for(int s:BOTH){
     double d=s*(1-.66*hit);V p=v(.117*d,0,.026*s);
     loop(p,.101,.785,.16,CHALK);
     beam(p,top,.021,OBSIDIAN,SPACE);
     V joint=v(-.102*d,.311,.043*s);
     beam(top,joint,.031,SPACE,RIFT);beam(joint,v(-.148*d,.496,-.042*s),.029,metal,OBSIDIAN);
    }
    box(top,.044,.044,.044,phase,BRASS);
   }
   default->throw new IllegalArgumentException(a.type.key);
  }
  return top;
 }
 void worn(int bone){
  int sign=bone==2||bone==8?-1:1;
  switch(a.type){
   case HELMET->{
    box(v(0,.469,0),.309,.093,.303,0,OBSIDIAN);
    box(v(0,.245,.247),.266,.205,.048,0,OBSIDIAN);
    loop(v(0,.336,.331),.143,.785,.041,SPACE);
    loop(v(0,.336,.345),.094,phase,.09,CHALK);
    for(int s:BOTH){
     box(v(s*.254,.273,0),.059,.208,.28,0,OBSIDIAN);
     V start=v(s*.282,.336,-.316),end=v(s*.057,.285,-.317);
     beam(start,end,.045,OBSIDIAN,CHALK);beam(start.add(v(0,0,-.055)),end.add(v(0,0,-.055)),.013,RIFT,RIFT);
     loop(v(s*.216,.459,-.308),.131,.785+.08*sin(t),.27,metal);
    }
    box(v(0,.386,-.314),.056,.118,.043,0,CHALK);
   }
   case CHESTPLATE->{
    if(bone==1){
     box(v(0,-.354,0),.286,.377,.162,0,OBSIDIAN);
     for(int s:BOTH){
      V p=v(0,-.333,.212*s);twist(p,.238);
      for(int f:BOTH){
       V b=v(.261*f,-.055,.186*s),d=v(.252*f,-.619,.187*s);
       beam(b,d,.036,SPACE,metal);beam(d,v(0,-.692,.189*s),.027,CHALK,RIFT);
      }
     }
    }else{
     box(v(0,0,0),.177,.154,.181,0,OBSIDIAN);
     loop(v(0,0,-.187),.178,.785+sin(t)*.12,.143,SPACE);
     box(v(sign*.161,.135,.023),.082,.084,.144,.785,metal);
    }
   }
   case LEGGINGS->{
    box(v(0,-.22,0),.145,.237,.152,0,OBSIDIAN);
    for(int i=0;i<3;i++){
     double y=-.072-i*.149;
     V p=v(0,y,-.177);
     beam(p.add(v(-.14,.033*sin(t+i),0)),p.add(v(.14,-.034*sin(t+i),0)),.041,i==1?SPACE:CHALK,metal);
     loop(v(.152*sign,y,0),.081,.785+i,1.37,SPACE);
    }
   }
   case BOOTS->{
    box(v(0,-.603,0),.16,.155,.16,0,OBSIDIAN);
    box(v(0,-.679,-.099),.162,.077,.131,0,metal);
    for(int j=0;j<3;j++)box(v(.109*(j-1),-.62,-.199),.041,.079,.049,.19*sin(t+j),j==1?SPACE:CHALK);
    loop(v(0,-.508,-.179),.099,phase,.23,RIFT);
   }
   case ELYTRA->{
    for(int s:BOTH){
     V last=v(s*.122,-.132,.236);
     for(int j=0;j<6;j++){
      double u=j*.2,spin=.18*sin(2*t-j*.61);
      V rest=v(.337+.466*u+.128*sin(PI*u),-.061-.641*u,.293+.345*u);
      V spread=v(.338+1.165*u,.058+.237*sin(PI*u)-.204*u,.351+.547*u);
      V p=rest.lerp(spread,use).lerp(v(.281+.43*u,-.15-.918*u,.318+.86*u),a.dive);
      p=v(s*p.x(),p.y()+.047*sin(phase*3-j*.61),p.z());
      double r=.132+.044*use-.031*u;
      beam(last,p,.027,SPACE,RIFT);
      loop(p,r,spin+.785,.31*cos(t-j),CHALK);
      if(j%2==0)loop(p,r*.591,-spin+.785+use*.77,.46*sin(t+j),SPACE);
      V tip=p.add(v(s*(-.096+.274*use),-.763+.288*u,.146+.057*cos(phase-j)));
      V knee=p.lerp(tip,.52).add(v(.074*s,-.034,.086));
      V under=tip.add(v(-.071*s,.139,.076));
      beam(p,knee,.059,j%2==0?CHALK:SPACE,metal);
      beam(knee,tip,.044,OBSIDIAN,RIFT);
      beam(tip,under,.026,j%2==0?SPACE:CHALK,metal);
      beam(under,p,.013,RIFT,SPACE);
      box(p,.04,.04,.04,phase,RIFT);
      last=p;
     }
    }
   }
   default->throw new IllegalArgumentException(a.type.key);
  }
 }
}
