package dev.expertbridge.avatar.contact;
/** Immutable, validated local intent. Units and limits match ScenePetPoint.normalize. */
public final class ContactState {
 public final float x,y,weight,pressureFade,pressureAmount; public final Point point;
 public ContactState(Point point,float x,float y,float weight,float fade,float pressure){this.point=java.util.Objects.requireNonNull(point);this.x=ContactChecks.range(x,-1,1);this.y=ContactChecks.range(y,-1,1);this.weight=ContactChecks.range(weight,0,1);pressureFade=ContactChecks.range(fade,0,1);pressureAmount=ContactChecks.range(pressure,0,1);}
 public static final class Point {
  public final dev.expertbridge.api.ContactHeadProgram headProgram;
  public final String bone; public final boolean anchored; public final float anchorX,anchorY,anchorZ,u,v,area,radius,depth,reachLimit; public final int face,mode;
  public Point(String bone,int mode,int face,boolean anchored,float ax,float ay,float az,float u,float v,float area,float radius,float depth,float reach){
   this(bone,mode,face,anchored,ax,ay,az,u,v,area,radius,depth,reach,dev.expertbridge.api.ContactHeadProgram.NONE);
  }
  public Point(String bone,int mode,int face,boolean anchored,float ax,float ay,float az,float u,float v,float area,float radius,float depth,float reach,dev.expertbridge.api.ContactHeadProgram headProgram){
   this.headProgram=java.util.Objects.requireNonNull(headProgram);
   this.bone=java.util.Objects.requireNonNull(bone); if(bone.isEmpty()||bone.length()>64||mode<0||mode>1||face<0||face>3)throw new IllegalArgumentException("Contact point");this.mode=mode;this.face=face;this.anchored=anchored;
   anchorX=ContactChecks.range(ax,-64,64);anchorY=ContactChecks.range(ay,-64,64);anchorZ=ContactChecks.range(az,-64,64);this.u=ContactChecks.range(u,0,1);this.v=ContactChecks.range(v,0,1);this.area=ContactChecks.range(area,4,64);this.radius=ContactChecks.range(radius,.5f,4);this.depth=ContactChecks.range(depth,0,.75f);reachLimit=ContactChecks.range(reach,10,180);
  }
  public boolean twoHanded(){return mode==1;}
 }
}
