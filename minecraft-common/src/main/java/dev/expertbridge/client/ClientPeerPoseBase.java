package dev.expertbridge.client;

import java.util.Map;
import java.util.HashMap;
import java.util.function.Supplier;
import dev.expertbridge.avatar.model.BoneTransform;

/** Selects a peer program's base without interpreting plugin-specific pose data. */
final class ClientPeerPoseBase {
    enum Choice { NATIVE, AUTHORED, REJECT }
    private ClientPeerPoseBase() {}
    static Choice select(Map<String, Double> channels, boolean programmed, boolean negotiated) {
        Double value = channels.get("peer.authoredBase");
        if (value == null || value == 0.0) return Choice.NATIVE;
        if (value == 1.0 && programmed && negotiated) return Choice.AUTHORED;
        return Choice.REJECT;
    }
    static Map<String,BoneTransform> prepare(Choice choice, Supplier<Map<String,BoneTransform>> nativePose,
                                              Map<String,BoneTransform> authoredPose, float nativeHeadYaw) {
        if (choice == Choice.REJECT) throw new IllegalArgumentException("Unnegotiated peer base");
        Map<String,BoneTransform> base = choice == Choice.AUTHORED ? new HashMap<>(authoredPose) : nativePose.get();
        BoneTransform head = base.getOrDefault("head", new BoneTransform()).copy();
        if (choice == Choice.NATIVE) head.ry = nativeHeadYaw;
        base.put("head", head);
        return base;
    }
}
