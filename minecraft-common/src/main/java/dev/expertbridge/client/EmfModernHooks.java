package dev.expertbridge.client;

import traben.entity_model_features.EMFAnimationApi;

/** Isolated from the legacy EMF adapter so older libraries never resolve the new hook class. */
final class EmfModernHooks {
    private static boolean registered;

    private EmfModernHooks() {}

    static void initialize() {
        if (registered) return;
        try {
            EMFAnimationApi.registerAnimationHook(
                    new EMFAnimationApi.EMFAnimationHook() {
                        @Override
                        public void onAnimationEnd(AnimationContext context, boolean cancelled) {
                            if (context.error() == null)
                                EmfAnimationAdapter.finish(context.animatingModelRoot());
                        }
                    });
            registered = true;
        } catch (Exception error) {
            throw new IllegalStateException("Could not register EMF's final animation hook", error);
        }
    }
}
