package dev.expertbridge.api;
import java.util.UUID;
import java.util.Objects;

/** Render-frame camera constraints. Offset weight comes from the actor's existing animation frame.
 * Local offset rotates with authoritative actor heading, not camera pitch. */
public record CameraConstraints(String weightChannel,float offsetX,float offsetY,float offsetZ,float rayMargin,
                                UUID partner,Visuals.Bone partnerBone,float centerX,float centerY,float centerZ,
                                float halfX,float halfY,float halfZ,float margin,float maximum) {
    public CameraConstraints {
        Objects.requireNonNull(weightChannel);
        if(!weightChannel.matches("[a-zA-Z0-9_.-]{1,96}"))throw new IllegalArgumentException("Camera weight channel");
        for(float f:new float[]{offsetX,offsetY,offsetZ,centerX,centerY,centerZ})if(!Float.isFinite(f)||Math.abs(f)>4)throw new IllegalArgumentException("Camera constraint coordinates");
        for(float f:new float[]{rayMargin,halfX,halfY,halfZ,margin,maximum})if(!Float.isFinite(f)||f<0||f>1)throw new IllegalArgumentException("Camera constraint bounds");
        if((partner==null)!=(partnerBone==null))throw new IllegalArgumentException("Camera partner anchor");
    }
}
