package dev.expertbridge.core;
/** Original inventory cursor angles. Caller supplies GUI-pixel offsets from the configured anchor. */
public final class UiBodyPreview {
 private UiBodyPreview(){}
 public static UiPreviewGesture.View view(float dx,float dy){if(!Float.isFinite(dx)||!Float.isFinite(dy))throw new IllegalArgumentException("Cursor offset");float yaw=(float)Math.atan(dx/40F),pitch=(float)Math.atan(dy/40F);return new UiPreviewGesture.View(yaw*20F,-pitch*20F,0);}
}
