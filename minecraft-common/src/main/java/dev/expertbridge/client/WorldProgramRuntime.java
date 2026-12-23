package dev.expertbridge.client;

import com.mojang.math.Transformation;
import dev.expertbridge.api.WorldVisuals.*;
import dev.expertbridge.core.WorldMath;
import dev.expertbridge.mixin.DisplayAccess;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.world.entity.Display;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Bounded recipe expansion into the same vanilla particle factories and display renderers. */
final class WorldProgramRuntime {
    static final int MAX_WORK=2_000_000;
    record Compiled(Program program,List<ClientboundLevelParticlesPacket> particles,
                    List<NativeWorldPackets.Template> displays,int displayCost,int work) {}
    record Draw(UUID id,int emitter,int point,NativeWorldPackets.Template template,Vec3 position,
                Transformation transform) {}
    record Emission(int index,ClientboundLevelParticlesPacket packet) {}
    record Expansion(List<Draw> displays,List<Emission> particles,Set<Integer> sampled) {}

    static Compiled compile(ClientLevel level,Program program) {
        var particles=program.particles().stream().map(p->NativeWorldPackets.particle(level,p)).toList();
        var displays=program.displays().stream().map(p->NativeWorldPackets.template(level,p)).toList();
        int displayCost=0,work=0;
        for(var emitter:program.emitters()) {
            work+=emitter.points()*cost(emitter);
            if(emitter instanceof ParticleEmitter && particles.isEmpty()
                    || !(emitter instanceof ParticleEmitter) && displays.isEmpty())
                throw new IllegalArgumentException("Empty program palette");
            if(!(emitter instanceof ParticleEmitter))displayCost+=emitter.points();
        }
        if(work>MAX_WORK)throw new IllegalArgumentException("Program expression work budget");
        return new Compiled(program,particles,displays,displayCost,work);
    }

    static Expansion expand(Compiled compiled,State state,double seconds,long sourceTick,
                            VisualPose anchor,Map<Integer,Long> lastSamples,UUID[] displayIds) {
        var draws=new ArrayList<Draw>();var particles=new ArrayList<Emission>();var sampled=new HashSet<Integer>();
        int emitterIndex=0,displayOffset=0,particleIndex=0,physicalParticles=0;
        for(var emitter:compiled.program().emitters()) {
            int firstDisplay = displayOffset;
            if (!(emitter instanceof ParticleEmitter)) displayOffset += emitter.points();
            int cadence=emitter instanceof ParticleEmitter p?p.everyTicks():emitter instanceof DisplayEmitter d?d.everyTicks():((LineEmitter)emitter).everyTicks();
            Long last=lastSamples.get(emitterIndex);
            if(last!=null && sourceTick-last<cadence){emitterIndex++;continue;}
            sampled.add(emitterIndex);
            for(int point=0;point<emitter.points();point++) {
                var eval=new Evaluation(state,seconds,point);
                if(eval.value(emitter.enabled())==0)continue;
                if(emitter instanceof ParticleEmitter p) {
                    int palette=palette(eval.value(p.palette()),compiled.particles().size());
                    var base=compiled.particles().get(palette);var at=world(anchor,eval.point(p.position()));
                    var offsets=p.offsets()==null?new Vector3f(base.getXDist(),base.getYDist(),base.getZDist()):eval.point(p.offsets());
                    int count=p.count()==null?base.getCount():(int)eval.value(p.count());
                    float speed=p.speed()==null?base.getMaxSpeed():(float)eval.value(p.speed());
                    if(count<0||count>32768||Math.abs(speed)>1_000_000)throw new IllegalArgumentException("Expanded particle bounds");
                    physicalParticles+=Math.max(1,count);
                    if(physicalParticles>65536)throw new IllegalArgumentException("Expanded particle work budget");
                    particles.add(new Emission(particleIndex++,NativeWorldPackets.positioned(base,at,offsets.x,offsets.y,offsets.z,speed,count)));
                } else {
                    int palette;Vector3f position,translation,scale;Quaternionf left,right;
                    if(emitter instanceof DisplayEmitter d) {
                        palette=palette(eval.value(d.palette()),compiled.displays().size());position=eval.point(d.position());
                        var pose=d.transform();translation=eval.point(pose.translation());scale=eval.point(pose.scale());
                        left=eval.quaternion(pose.left());right=eval.quaternion(pose.right());
                        if(pose.centered()) {
                            var center=right.transform(new Vector3f(.5f));center.mul(scale);left.transform(center);translation.sub(center);
                        }
                    } else {
                        var line=(LineEmitter)emitter;palette=palette(eval.value(line.palette()),compiled.displays().size());
                        var from=eval.point(line.from());var to=eval.point(line.to());var direction=new Vector3f(to).sub(from);
                        float length=direction.length();if(length<1e-7)continue;
                        position=new Vector3f(from).add(to).mul(.5f);left=new Quaternionf().rotateTo(new Vector3f(0,1,0),direction.div(length));
                        float width=(float)eval.value(line.width());scale=new Vector3f(width,(float)(length+line.overlap()),width);
                        translation=left.transform(new Vector3f(scale).mul(-.5f));right=new Quaternionf();
                    }
                    if(Math.max(Math.max(Math.abs(scale.x),Math.abs(scale.y)),Math.abs(scale.z))>1024)
                        throw new IllegalArgumentException("Expanded scale bound");
                    int slot = firstDisplay + point;
                    UUID id = displayIds[slot];
                    if (id == null) {
                        id = UUID.nameUUIDFromBytes(
                                (state.instance() + "/" + emitterIndex + "/" + point).getBytes(StandardCharsets.UTF_8));
                        displayIds[slot] = id;
                    }
                    translation.mul(anchor.scale());anchor.rotation().transform(translation);
                    left=new Quaternionf(anchor.rotation()).mul(left);scale.mul(anchor.scale());
                    draws.add(new Draw(id,emitterIndex,point,compiled.displays().get(palette),world(anchor,position),
                            new Transformation(translation,left,scale,right)));
                }
            }
            emitterIndex++;
        }
        return new Expansion(draws,particles,sampled);
    }

    static void transform(Display display,Transformation transform) {
        // Vanilla equal-value filtering must not eat the interpolation-start control pulse.
        var data=display.getEntityData();
        boolean changed=!data.get(DisplayAccess.bridge$translationAccessor()).equals(transform.getTranslation())
                ||!data.get(DisplayAccess.bridge$scaleAccessor()).equals(transform.getScale())
                ||!data.get(DisplayAccess.bridge$leftAccessor()).equals(transform.getLeftRotation())
                ||!data.get(DisplayAccess.bridge$rightAccessor()).equals(transform.getRightRotation());
        if(changed) {
            ((DisplayAccess)display).bridge$transform(transform);
            display.onSyncedDataUpdated(DisplayAccess.bridge$startAccessor());
        }
    }

    private record Evaluation(State state,double seconds,int index) {
        double value(Expr expr){return WorldMath.evaluate(expr,state.parameters(),seconds,index,state.seed());}
        Vector3f point(Point p) {
            var result=new Vector3f((float)value(p.x()),(float)value(p.y()),(float)value(p.z()));
            if(Math.max(Math.max(Math.abs(result.x),Math.abs(result.y)),Math.abs(result.z))>4096)
                throw new IllegalArgumentException("Expanded local coordinate bound");
            return result;
        }
        Quaternionf quaternion(Quaternion q) {
            var result=new Quaternionf((float)value(q.x()),(float)value(q.y()),(float)value(q.z()),(float)value(q.w()));
            return result.lengthSquared()<1e-10?result.identity():result.normalize();
        }
    }
    private static Vec3 world(VisualPose anchor,Vector3f p) {
        anchor.rotation().transform(p.mul(anchor.scale()));
        return anchor.position().add(p.x,p.y,p.z);
    }
    private static int palette(double value,int size) {
        int index=(int)Math.floor(value);if(index<0||index>=size)throw new IllegalArgumentException("Program palette index");return index;
    }
    private static int cost(Object value) {
        if(value==null)return 0;if(value instanceof Expr e)return e.terms().size();
        if(value instanceof Point p)return cost(p.x())+cost(p.y())+cost(p.z());
        if(value instanceof Quaternion q)return cost(q.x())+cost(q.y())+cost(q.z())+cost(q.w());
        if(value instanceof Pose p)return cost(p.translation())+cost(p.left())+cost(p.scale())+cost(p.right());
        if(value instanceof ParticleEmitter p)return cost(p.enabled())+cost(p.palette())+cost(p.position())+cost(p.offsets())+cost(p.count())+cost(p.speed());
        if(value instanceof DisplayEmitter d)return cost(d.enabled())+cost(d.palette())+cost(d.position())+cost(d.transform());
        var l=(LineEmitter)value;return cost(l.enabled())+cost(l.palette())+cost(l.from())+cost(l.to())+cost(l.width());
    }
    private WorldProgramRuntime() {}
}
