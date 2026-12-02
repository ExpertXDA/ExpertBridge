package dev.expertbridge.client;

import dev.expertbridge.api.Avatars;

/** Name/score policy for an already admitted replacement frame; never evaluates an avatar. */
public final class AvatarNamePolicy {
 private AvatarNamePolicy() {}
 public static boolean suppress(boolean replacementFrame, boolean invisible, Avatars.Profile profile) {
  return replacementFrame && (invisible || profile != null && profile.humanoid() != null
    && !profile.humanoid().enabled(Avatars.Parameter.NAME_TAG));
 }
}
