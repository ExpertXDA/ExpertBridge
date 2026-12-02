package dev.expertbridge.core;

import java.util.*;

/** Screen-local camera and normalized handle gesture. Never changes a world actor or sends events. */
public final class UiPreviewGesture {
    public record View(float yaw, float pitch, float roll) {
        public View {if(!Float.isFinite(yaw)||!Float.isFinite(pitch)||!Float.isFinite(roll))throw new IllegalArgumentException("Nonfinite preview view");}
    }
    public record Commit(String parameter, double value) {}
    private enum Mode { NONE, ROTATE, HANDLE }
    private Mode mode=Mode.NONE;
    private int button=-1;
    private float yaw=22, pitch=-10, targetYaw=22, targetPitch=-10, roll;
    private double lastTime=Double.NaN;
    private String parameter;
    private double minimum,maximum,value,checkpoint;
    private boolean disposed;

    public View view(){return new View(yaw,pitch,roll);}
    public View target(){return new View(targetYaw,targetPitch,roll);}
    public boolean dragging(){return mode!=Mode.NONE;}
    public double value(){return value;}
    public String parameter(){return parameter;}
    public boolean beginRotation(int button){
        if(disposed||dragging()||button<0||button>2)return false;
        this.button=button;mode=Mode.ROTATE;return true;
    }
    public boolean beginHandle(int button,String parameter,double current,double minimum,double maximum){
        if(disposed||dragging()||button<0||button>2||parameter==null
                ||!parameter.matches("[a-zA-Z0-9_.-]{1,64}")||!Double.isFinite(current)
                ||!Double.isFinite(minimum)||!Double.isFinite(maximum)||minimum>=maximum
                ||current<minimum||current>maximum)return false;
        this.button=button;this.parameter=parameter;this.minimum=minimum;this.maximum=maximum;
        value=checkpoint=current;mode=Mode.HANDLE;return true;
    }
    public boolean rotate(int button,double dx,double dy){
        if(disposed||mode!=Mode.ROTATE||this.button!=button)return false;
        if(!Double.isFinite(dx)||!Double.isFinite(dy)||Math.abs(dx)>16384||Math.abs(dy)>16384){cancel();return true;}
        // Preserve the recovered float operations, including gain order.
        targetYaw+=(float)dx*.85F;
        targetPitch=Math.clamp(targetPitch+(float)dy*.7F,-45F,45F);
        if(Math.abs(targetYaw)>1_000_000){float turns=(float)Math.floor(targetYaw/360)*360;targetYaw-=turns;yaw-=turns;}
        return true;
    }
    public boolean handle(int button,double normalized){
        if(disposed||mode!=Mode.HANDLE||this.button!=button)return false;
        if(!Double.isFinite(normalized)){cancel();return true;}
        value=minimum+Math.clamp(normalized,0,1)*(maximum-minimum);return true;
    }
    public Optional<Commit> release(int button){
        if(disposed||this.button!=button||mode==Mode.NONE)return Optional.empty();
        var result=mode==Mode.HANDLE&&Double.compare(value,checkpoint)!=0
                ?Optional.of(new Commit(parameter,value)):Optional.<Commit>empty();
        mode=Mode.NONE;this.button=-1;return result;
    }
    public void face(float degrees){
        if(disposed||!Float.isFinite(degrees)||Math.abs(degrees)>360)return;
        float wrapped=(degrees-yaw)%360;
        if(wrapped>=180)wrapped-=360;if(wrapped< -180)wrapped+=360;
        targetYaw=yaw+wrapped;
    }
    public void roll(float degrees){if(!disposed&&Float.isFinite(degrees))roll=Math.clamp(degrees,-45,45);}
    /** Time is game ticks including partial tick; discontinuities do not advance the smoother. */
    public View sample(double time){
        if(disposed)return view();
        double dt=Double.isFinite(lastTime)&&Double.isFinite(time)&&time>=lastTime&&time-lastTime<=5?time-lastTime:0;
        lastTime=time;
        float blend=(float)(1-Math.pow(.68,dt));
        yaw=yaw+(targetYaw-yaw)*blend;pitch=pitch+(targetPitch-pitch)*blend;
        return view();
    }
    public void cancel(){if(mode==Mode.HANDLE)value=checkpoint;mode=Mode.NONE;button=-1;parameter=null;}
    public void dispose(){cancel();disposed=true;}
    public static double normalized(double coordinate,double origin,double extent){
        if(!Double.isFinite(coordinate)||!Double.isFinite(origin)||!Double.isFinite(extent)||extent<=0)return Double.NaN;
        return Math.clamp((coordinate-origin)/extent,0,1);
    }
}
