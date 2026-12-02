package dev.expertbridge.client;

import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Generic nearest-face escape from a bone-local box with a world-distance displacement cap. */
public final class CameraBoxClearance {
    public static Vector3f outside(Vector3f eye,Matrix4f partner,Vector3f center,Vector3f halfSize,float margin,float maximum){
        if(!Float.isFinite(margin)||!Float.isFinite(maximum)||margin<0||margin>1||maximum<0||maximum>1)throw new IllegalArgumentException("Camera clearance bounds");
        Matrix4f inverse=new Matrix4f(partner).invert();Vector3f local=inverse.transformPosition(new Vector3f(eye));Vector3f scale=partner.getScale(new Vector3f());
        float units=margin/Math.max(.01F,Math.min(scale.x,Math.min(scale.y,scale.z)));
        Vector3f delta=new Vector3f(local).sub(center),half=new Vector3f(halfSize).add(units,units,units);
        if(Math.abs(delta.x)>=half.x||Math.abs(delta.y)>=half.y||Math.abs(delta.z)>=half.z)return new Vector3f(eye);
        float ax=half.x-Math.abs(delta.x),ay=half.y-Math.abs(delta.y),az=half.z-Math.abs(delta.z);
        if(ax<=ay&&ax<=az)local.x=center.x+Math.copySign(half.x,delta.x==0?1:delta.x);
        else if(ay<=az)local.y=center.y+Math.copySign(half.y,delta.y==0?1:delta.y);
        else local.z=center.z+Math.copySign(half.z,delta.z==0?1:delta.z);
        Vector3f displacement=partner.transformPosition(local).sub(eye);if(displacement.length()>maximum)displacement.normalize(maximum);return displacement.add(eye);
    }
    private CameraBoxClearance(){}
}
