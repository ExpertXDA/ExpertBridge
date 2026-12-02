package dev.expertbridge.core;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ResourceBundleAcknowledgementTest {
 @Test void deliveryAndCacheInventoryAreNotInstallationAcknowledgements(){
  UUID viewer=UUID.randomUUID();var active=new AtomicBoolean(true);var s=new ServerVisuals(id->active.get(),(id,b)->{},()->0);
  byte[] bytes={1,2,3};String hash=VisualMeshAssembly.sha256(bytes);s.cachedHashes(viewer,1,List.of(hash));s.negotiate(viewer,1,14);
  assertFalse(s.resourceReady(viewer,"example",hash));assertTrue(s.installResourceBundle(viewer,"example",bytes));assertFalse(s.resourceReady(viewer,"example",hash));
  s.resourceReady(viewer,2,"example",hash,true);s.resourceReady(viewer,1,"other",hash,true);s.resourceReady(viewer,1,"example","a".repeat(64),true);assertFalse(s.resourceReady(viewer,"example",hash));
  s.resourceReady(viewer,1,"example",hash,true);assertTrue(s.resourceReady(viewer,"example",hash));assertTrue(s.installResourceBundle(viewer,"example",bytes));assertTrue(s.resourceReady(viewer,"example",hash));
  active.set(false);assertFalse(s.resourceReady(viewer,"example",hash));active.set(true);assertTrue(s.resourceReady(viewer,"example",hash));
  s.negotiate(viewer,2,14);assertFalse(s.resourceReady(viewer,"example",hash));
 }
 @Test void replacementFailureBusyAndExplicitCacheResetInvalidateReady(){
  UUID viewer=UUID.randomUUID();var s=new ServerVisuals(id->true,(id,b)->{},()->0);s.negotiate(viewer,1,14);
  byte[] a={1},b={2};String ah=VisualMeshAssembly.sha256(a),bh=VisualMeshAssembly.sha256(b);
  assertTrue(s.installResourceBundle(viewer,"example",a));s.resourceReady(viewer,1,"example",ah,true);assertTrue(s.resourceReady(viewer,"example",ah));
  assertTrue(s.installResourceBundle(viewer,"example",b));assertFalse(s.resourceReady(viewer,"example",ah));assertFalse(s.resourceReady(viewer,"example",bh));s.resourceReady(viewer,1,"example",ah,true);assertFalse(s.resourceReady(viewer,"example",ah));
  s.resourceReady(viewer,1,"example",bh,true);assertTrue(s.resourceReady(viewer,"example",bh));s.resourceReady(viewer,1,"example",bh,false);assertFalse(s.resourceReady(viewer,"example",bh));
  s.resourceBusy(viewer,1,"example",bh);assertFalse(s.resourceReady(viewer,"example",bh));s.cachedHashes(viewer,1,List.of(ah));assertTrue(s.resourceReference(viewer,"example",ah));s.resourceReady(viewer,1,"example",ah,true);assertTrue(s.resourceReady(viewer,"example",ah));
  assertTrue(s.resourceReference(viewer,"example",ah));assertFalse(s.resourceReady(viewer,"example",ah));s.resourceReady(viewer,1,"example",ah,true);s.cachedHashes(viewer,1,List.of());assertFalse(s.resourceReady(viewer,"example",ah));
  assertFalse(s.resourceReady(viewer,null,ah));assertFalse(s.resourceReady(viewer,"example",null));
 }
}
