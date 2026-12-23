package dev.expertbridge.core;

import dev.expertbridge.api.VisualMesh;
import java.util.*;
import java.util.regex.Pattern;

/** Optional keyed vertex poses on existing immutable mesh resources. Time comes from the node surface clock. */
public record MeshPoseClip(List<VisualMesh.Part> frames, int millis, boolean loop) {
    private static final Pattern KEY=Pattern.compile("kf(loop|hold)_([0-9]{2,5})_[a-z0-9]+");
    public record Sample(int first,int second,float weight) {}

    public static MeshPoseClip read(VisualMesh.Asset mesh, VisualMesh.Part base) {
        var detail = MeshDetailLevels.parse(base.key());
        var match=KEY.matcher(detail == null ? base.key() : detail.group());
        if(!match.matches()) return null;
        int millis=Integer.parseInt(match.group(2));
        if(millis<50 || millis>60000)return null;
        var frames=new ArrayList<VisualMesh.Part>();
        frames.add(base);
        for(int i=1;i<16;i++){
            String name=base.key()+"_"+i;
            var frame=mesh.parts().stream().filter(p->p.key().equals(name)).findFirst().orElse(null);
            if(frame==null) break;
            if(frame.vertices().size()!=base.vertices().size() || !frame.triangles().equals(base.triangles()))return null;
            frames.add(frame);
        }
        return frames.size()<2 ? null : new MeshPoseClip(List.copyOf(frames),millis,match.group(1).equals("loop"));
    }

    public Sample sample(double seconds){
        double cycles=Math.max(0,seconds)*1000/millis;
        double t=loop ? (cycles-Math.floor(cycles))*frames.size() : Math.min(1,cycles)*(frames.size()-1);
        int a=Math.min((int)t,frames.size()-1),b=loop?(a+1)%frames.size():Math.min(a+1,frames.size()-1);
        return new Sample(a,b,(float)(t-a));
    }
}
