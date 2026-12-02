package dev.expertbridge.client;
import dev.expertbridge.avatar.mesh.HairFrameInput;
import org.joml.Matrix4f;
import dev.expertbridge.avatar.physics.HairTiltMotion;

/** Original HairHeadView inertia/tilt equations, driven solely by the supplied preview frame time. */
public final class AvatarPreviewDynamics {
    private final HairTiltMotion tilt=new HairTiltMotion();
    private double lastTime=Double.NaN;
    private float previousYaw=22,inertia,velocity;
    public HairFrameInput sample(double time,float yaw,float pitch,float motion,float damping){
        double dt=Double.isFinite(lastTime)&&time>=lastTime&&time-lastTime<=5?time-lastTime:0;
        lastTime=time;
        if(dt>0){velocity=(float)((velocity-inertia*.18F*dt-(yaw-previousYaw)*motion*.035F)*Math.pow(damping,dt));
            inertia=Math.clamp(inertia+velocity*(float)dt,-motion,motion);}
        previousYaw=yaw;
        Matrix4f base=new Matrix4f().scale(1,1,-1);
        Matrix4f head=new Matrix4f(base).rotateY((float)Math.toRadians(yaw)).rotateX((float)Math.toRadians(pitch)).translate(0,.25F,0);
        var gravity=tilt.sample(time,HairTiltMotion.localDown(base,head),motion,damping);
        return new HairFrameInput((int)Math.floor(time),41,0,inertia,gravity.x,gravity.y);
    }
}
