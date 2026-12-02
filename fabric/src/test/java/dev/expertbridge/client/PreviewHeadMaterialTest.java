package dev.expertbridge.client;
import org.junit.jupiter.api.Test;
/** CPU geometry/material partition regression, not GPU acceptance. */
class PreviewHeadMaterialTest {
 @Test void offOuterUsesCutoutAndOnGeometryRemainsStable(){OffHeadMaterialChecks.main(new String[0]);}
 @Test void reusedModelResetsHatAndPreservesSnapshots() throws Exception {PreviewMaterialLifecycleChecks.main(new String[0]);}
}
