package dev.expertbridge.core;

import dev.expertbridge.api.*;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;
import static org.junit.jupiter.api.Assertions.*;

class PreparedResourceBundleTest {
    private byte[] zip(String... names) throws IOException {
        var out = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(out)) {
            for (String name : names) { zip.putNextEntry(new ZipEntry(name)); zip.write(new byte[10000]); zip.closeEntry(); }
        }
        return out.toByteArray();
    }
    @Test void combinedInspectionPreservesBothOldPreflightResults() throws Exception {
        for (byte[] b : List.of(new byte[]{1}, zip("manifest.json"), zip("assets/test.png"),
                zip("media/test.wav"), zip("assets/a", "media/b"), zip("media/b", "assets/a"),
                zip("x".repeat(257)), new byte[]{'P','K',3,4,0})) {
            var p = PreparedResourceBundle.prepare(b);
            assertEquals(ResourceBundleFormat.requiresPcmResources(b), p.requiresPcmResources());
            assertEquals(ResourceBundleFormat.requiresGuiResources(b), p.requiresGuiResources());
            assertEquals(VisualMeshAssembly.sha256(b), p.hash());
        }
    }
    @Test void immutableSnapshotAndDefensiveCopy() {
        byte[] b = {1,2,3}; var p = PreparedResourceBundle.prepare(b); String hash=p.hash();
        b[0]=4; assertFalse(p.matches(b)); p.copyArchive()[0]=9;
        assertArrayEquals(new byte[]{1,2,3},p.copyArchive()); assertEquals(hash,p.hash());
        assertThrows(IllegalArgumentException.class,()->PreparedResourceBundle.prepare(new byte[0]));
        assertThrows(IllegalArgumentException.class,()->PreparedResourceBundle.prepare(new byte[PreparedResourceBundle.MAX_BYTES+1]));
    }
    @Test void workerPreparationPortableButInstallConfined() throws Exception {
        var service=new ServerVisuals(id->true,(id,b)->{},()->1000); UUID id=UUID.randomUUID(); service.negotiate(id,1,15);
        try (var executor=Executors.newSingleThreadExecutor()) {
            var prepared=executor.submit(()->service.prepareResourceBundle(new byte[]{1,2,3})).get(5,TimeUnit.SECONDS);
            assertTrue(service.installPreparedResourceBundle(id,"test",prepared));
            assertFalse(service.resourceReady(id,"test",prepared.hash()));
            var failure=assertThrows(ExecutionException.class,()->executor.submit(()->service.installPreparedResourceBundle(id,"test",prepared)).get());
            assertInstanceOf(IllegalStateException.class,failure.getCause());
            var second=new ServerVisuals(viewer->true,(viewer,b)->{},()->1000); second.negotiate(id,2,15);
            assertTrue(second.installPreparedResourceBundle(id,"test",prepared));
        }
    }
    @Test void callerMutationReplacesHashAndDoesNotReuseAcknowledgement() {
        var service=new ServerVisuals(id->true,(id,b)->{},()->1000); UUID id=UUID.randomUUID(); service.negotiate(id,1,15);
        byte[] b={1,2,3}; var old=PreparedResourceBundle.prepare(b); assertTrue(service.installResourceBundle(id,"test",b));
        service.resourceReady(id,1,"test",old.hash(),true);
        assertTrue(service.resourceReady(id,"test",old.hash()));
        b[0]=4; var fresh=PreparedResourceBundle.prepare(b); assertTrue(service.installResourceBundle(id,"test",b));
        assertFalse(service.resourceReady(id,"test",old.hash())); assertFalse(service.resourceReady(id,"test",fresh.hash()));
        service.resourceReady(id,1,"test",old.hash(),true);
        assertFalse(service.resourceReady(id,"test",fresh.hash()));
        service.resourceReady(id,1,"test",fresh.hash(),true);
        assertTrue(service.resourceReady(id,"test",fresh.hash()));
        service.negotiate(id,2,15); assertFalse(service.resourceReady(id,"test",fresh.hash()));
    }
    @Test void unsupportedCapabilityRemainsRejectedOnBothPaths() throws Exception {
        var service=new ServerVisuals(id->true,(id,b)->{},()->1000); UUID id=UUID.randomUUID(); service.negotiate(id,1,13);
        byte[] gui=zip("assets/a"), media=zip("media/a");
        for(int i=0;i<20;i++) {
            assertFalse(service.installResourceBundle(id,"test",gui));
            assertFalse(service.installPreparedResourceBundle(id,"test",PreparedResourceBundle.prepare(media)));
        }
    }
    @Test void negativeAckBackoffThreeAttemptsAndEpochIsolation() {
        var clock=new java.util.concurrent.atomic.AtomicLong(1000);
        var service=new ServerVisuals(id->true,(id,b)->{},clock::get); UUID id=UUID.randomUUID(); service.negotiate(id,1,15);
        var p=PreparedResourceBundle.prepare(new byte[]{1,2,3});
        for(int attempt=0;attempt<3;attempt++) {
            assertTrue(service.installPreparedResourceBundle(id,"test",p));
            service.resourceReady(id,1,"test",p.hash(),false);
            assertFalse(service.resourceReady(id,"test",p.hash()));
            if(attempt<2) {
                assertTrue(service.installPreparedResourceBundle(id,"test",p)); // accepted deferral, not READY
                service.resourceReady(id,1,"test",p.hash(),true); // no advertised installation during backoff
                assertFalse(service.resourceReady(id,"test",p.hash()));
                clock.addAndGet(5000); service.tick();
            }
        }
        assertFalse(service.installPreparedResourceBundle(id,"test",p));
        service.negotiate(id,2,15); assertTrue(service.installPreparedResourceBundle(id,"test",p));
        service.resourceReady(id,1,"test",p.hash(),true); assertFalse(service.resourceReady(id,"test",p.hash()));
        service.resourceReady(id,2,"test",p.hash(),true); assertTrue(service.resourceReady(id,"test",p.hash()));
    }
    @SuppressWarnings("unchecked")
    private Map<Object,Object> cache(ServerVisuals service,String name) throws Exception {
        var f=ServerVisuals.class.getDeclaredField(name);f.setAccessible(true);return (Map<Object,Object>)f.get(service);
    }
    @Test void cachesBoundEntriesAndBytesWhileEvictedCallerCanInstallAgain() throws Exception {
        var service=new ServerVisuals(id->true,(id,b)->{},()->1000);UUID id=UUID.randomUUID();service.negotiate(id,1,15);
        byte[] first={1};
        for(int i=1;i<=12;i++) assertTrue(service.installResourceBundle(id,"test",new byte[]{(byte)i}));
        assertEquals(8,cache(service,"preparedBundles").size());assertEquals(8,cache(service,"bundles").size());
        assertTrue(service.installResourceBundle(id,"test",first));
        for(int i=1;i<=4;i++) {byte[] large=new byte[8*1024*1024];large[0]=(byte)i;assertTrue(service.installResourceBundle(id,"test",large));}
        assertEquals(2,cache(service,"preparedBundles").size());assertEquals(2,cache(service,"bundles").size());
        assertTrue(service.installResourceBundle(id,"test",first));
    }

    @Test void installedHandleUnderEvictionPressureDoesNotRepopulateOrCopyBundle() throws Exception {
        var service=new ServerVisuals(id->true,(id,b)->{},()->1000);UUID id=UUID.randomUUID();service.negotiate(id,1,15);
        var handles=new ArrayList<PreparedResourceBundle>();
        for(int n=0;n<4;n++) {byte[] b=new byte[8*1024*1024];b[0]=(byte)n;var h=PreparedResourceBundle.prepare(b);handles.add(h);assertTrue(service.installPreparedResourceBundle(id,"test"+n,h));}
        var before=new LinkedHashMap<>(cache(service,"bundles"));assertFalse(before.containsKey(handles.getFirst().hash()));
        for(int n=0;n<100;n++) assertTrue(service.installPreparedResourceBundle(id,"test0",handles.getFirst()));
        assertEquals(before,cache(service,"bundles"),"Already installed evicted bundles must not be copied or reinserted");
        service.resourceReady(id,1,"test3",handles.get(3).hash(),false);
        var waiting=new LinkedHashMap<>(cache(service,"bundles"));
        for(int n=0;n<100;n++) assertTrue(service.installPreparedResourceBundle(id,"test3",handles.get(3)));
        assertEquals(waiting,cache(service,"bundles"));
    }

    @Test void corruptAndInflationEntryLimitsStayConservative() throws Exception {
        String[] names=new String[2049];for(int n=0;n<names.length;n++)names[n]="entry"+n;
        var out=new ByteArrayOutputStream();try(var stream=new ZipOutputStream(out)) {
            stream.putNextEntry(new ZipEntry("large"));byte[] block=new byte[1024*1024];for(int n=0;n<33;n++)stream.write(block);stream.closeEntry();
        }
        for(byte[] b:List.of(zip(names),out.toByteArray(),Arrays.copyOf(zip("manifest.json"),50))) {
            var p=PreparedResourceBundle.prepare(b);
            assertEquals(ResourceBundleFormat.requiresPcmResources(b),p.requiresPcmResources());
            assertEquals(ResourceBundleFormat.requiresGuiResources(b),p.requiresGuiResources());
            assertTrue(p.requiresPcmResources());assertTrue(p.requiresGuiResources());
        }
    }
    @Test void capabilityGatesRemainIndependentOnV14() throws Exception {
        var service=new ServerVisuals(id->true,(id,b)->{},()->1000);UUID id=UUID.randomUUID();service.negotiate(id,1,14);
        var gui=PreparedResourceBundle.prepare(zip("assets/a"));var media=PreparedResourceBundle.prepare(zip("media/a"));
        assertTrue(service.installPreparedResourceBundle(id,"gui",gui));
        assertFalse(service.installPreparedResourceBundle(id,"media",media));
        assertFalse(service.resourceReady(id,"gui",gui.hash()));
    }

    @Test void evictedNegativeAcknowledgementStillHonorsBackoff() throws Exception {
        var clock=new java.util.concurrent.atomic.AtomicLong(1000);
        var service=new ServerVisuals(id->true,(id,b)->{},clock::get);UUID id=UUID.randomUUID();service.negotiate(id,1,15);
        var first=PreparedResourceBundle.prepare(new byte[]{99});assertTrue(service.installPreparedResourceBundle(id,"first",first));
        for(int n=0;n<10;n++)assertTrue(service.installPreparedResourceBundle(id,"other",PreparedResourceBundle.prepare(new byte[]{(byte)n})));
        assertFalse(cache(service,"bundles").containsKey(first.hash()));
        service.resourceReady(id,1,"first",first.hash(),false);
        for(int n=0;n<100;n++)assertTrue(service.installPreparedResourceBundle(id,"first",first));
        assertFalse(cache(service,"bundles").containsKey(first.hash()),"Backoff cannot resurrect an evicted archive before its deadline");
        service.resourceReady(id,1,"first",first.hash(),true);assertFalse(service.resourceReady(id,"first",first.hash()));
        clock.addAndGet(4999);assertTrue(service.installPreparedResourceBundle(id,"first",first));assertFalse(cache(service,"bundles").containsKey(first.hash()));
        clock.incrementAndGet();assertTrue(service.installPreparedResourceBundle(id,"first",first));assertTrue(cache(service,"bundles").containsKey(first.hash()));
        service.resourceReady(id,1,"first",first.hash(),true);assertTrue(service.resourceReady(id,"first",first.hash()));
    }

}
