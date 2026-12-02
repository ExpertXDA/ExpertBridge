package dev.expertbridge.client;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
/** GUI-only marker carrying a completed immutable shared avatar frame, never world-owned. */
public final class AvatarPreviewRenderState extends EntityRenderState {
    public final AvatarFrameSnapshot frame;public final ClientAvatarPreview.Armor armor;
    public AvatarPreviewRenderState(AvatarFrameSnapshot frame){this(frame,null);}
    public AvatarPreviewRenderState(AvatarFrameSnapshot frame,ClientAvatarPreview.Armor armor){this.armor=armor;
        this.frame=java.util.Objects.requireNonNull(frame);boundingBoxWidth=boundingBoxHeight=.5F;
        lightCoords=frame.light();shadowRadius=0;shadowPieces.clear();
    }
}
