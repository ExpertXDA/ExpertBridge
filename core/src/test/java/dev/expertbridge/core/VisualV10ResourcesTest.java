package dev.expertbridge.core;

import dev.expertbridge.api.*;
import dev.expertbridge.api.Visuals.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VisualV10ResourcesTest {
    @Test void proxyRelaysMoreThanSixtyFourDefinitionsForModernClient() {
        UUID viewer=UUID.randomUUID();
        var service=new ServerVisuals(id->true,(id,bytes)->{},()->1000L);
        service.negotiate(viewer,1,11);
        var relay=new BackendVisualRelay(service);
        for(int i=0;i<100;i++) relay.accept(viewer,"arena",new VisualWire.Define(asset(i)));
        assertEquals(100L,service.diagnostics().get("assets"));
        relay.clear(viewer);
        assertEquals(0L,service.diagnostics().get("assets"));
    }
    @Test void proxyRelaysMoreThanSixtyFourMeshesForModernClient() throws Exception {
        UUID viewer=UUID.randomUUID();
        var service=new ServerVisuals(id->true,(id,bytes)->{},()->1000L);
        service.negotiate(viewer,1,11);var relay=new BackendVisualRelay(service);
        var image=new java.awt.image.BufferedImage(1,1,java.awt.image.BufferedImage.TYPE_INT_ARGB);
        var out=new java.io.ByteArrayOutputStream();assertTrue(javax.imageio.ImageIO.write(image,"png",out));
        var texture=new VisualMesh.Png(1,1,out.toByteArray());
        for(int i=0;i<70;i++) {
            var mesh=new VisualMesh.Asset(new ActionId("test:mesh"+i),List.of(new VisualMesh.Part("core",List.of(
                new VisualMesh.Vertex(0,0,0,0,0),new VisualMesh.Vertex(1,0,0,1,0),new VisualMesh.Vertex(0,1,0,0,1)),
                List.of(new VisualMesh.Triangle(0,1,2)))),texture);
            for(var chunk:VisualMeshAssembly.chunks(mesh)) relay.accept(viewer,"arena",chunk);
        }
        relay.clear(viewer);
    }
    @Test void completeAudioBankRoundTripsWithinTheTransportFrameBudget() {
        var keys=java.util.stream.IntStream.range(0,256).mapToObj(i->"expertmagic:arcane.event_"+i).toList();
        var packet=new Wire.AudioBankReady(7,new AudioBank("expertmagic","a".repeat(64),keys),true);
        var bytes=Wire.encode(packet);assertTrue(bytes.length<Wire.MAX_BYTES);assertEquals(packet,Wire.decode(bytes));
        var excessive=new ArrayList<>(keys);excessive.add("expertmagic:arcane.extra");
        assertThrows(IllegalArgumentException.class,()->new AudioBank("expertmagic","a".repeat(64),excessive));
        var longKeys=java.util.stream.IntStream.range(0,256).mapToObj(i->"expertmagic:"+"a".repeat(150)+i).toList();
        assertThrows(IllegalArgumentException.class,()->new AudioBank("expertmagic","a".repeat(64),longKeys));
        assertThrows(IllegalArgumentException.class,()->new AudioBank("a".repeat(65),"a".repeat(64),List.of("a".repeat(65)+":event")));
    }
    private static Asset asset(int index) { return new Asset(new ActionId("test:a"+index),List.of(
            new Part("core","",Bone.INHERIT,Kind.MODEL,Transform.IDENTITY,
                    List.of(new Model("minecraft:paper",1,Vec.ZERO)),1,View.ALWAYS,0,0))); }
    @Test void legacyRefusesSixtyFifthQueuedAssetWhileV10RetainsAllDefinitions() {
        var service=new ServerVisuals(id->true,(id,bytes)->{},()->1000);UUID old=UUID.randomUUID(),next=UUID.randomUUID();
        service.negotiate(old,1,9);service.negotiate(next,2,10);
        for(int i=0;i<256;i++) {
            service.register(asset(i));assertTrue(service.prepare(next,asset(i).id()));
            assertEquals(i<64,service.prepare(old,asset(i).id()));
        }
        // The server registry has its own bounded capacity, independent of each viewer's
        // 64/256-resource session budget. Newer bundles can contain over 256 definitions.
        for (int i=256;i<1024;i++) service.register(asset(i));
        assertThrows(IllegalStateException.class,()->service.register(asset(1024)));
        assertFalse(service.prepare(next,asset(256).id()));
        assertEquals(64,VisualMeshAssembly.assetLimit(9));assertEquals(256,VisualMeshAssembly.assetLimit(10));
        assertEquals(4*1024*1024,VisualMeshAssembly.byteLimit(9));assertEquals(16*1024*1024,VisualMeshAssembly.byteLimit(10));
    }
    @Test void staleOrLegacyAudioAcknowledgementCannotEnableCustomSoundAndReloadCanRevokeIt() {
        var service=new ServerVisuals(id->true,(id,bytes)->{},()->1000);UUID viewer=UUID.randomUUID();
        var bank=new AudioBank("expertmagic","a".repeat(64),List.of("expertmagic:arcane.ignis.release"));
        var ack=new Wire.AudioBankReady(5,bank,true);
        assertEquals(ack,Wire.decode(Wire.encode(ack)));
        var request=new Wire.AudioBankRequest(5);assertEquals(request,Wire.decode(Wire.encode(request)));
        service.negotiate(viewer,5,9);service.audioBankReady(viewer,ack);assertFalse(service.soundReady(viewer,bank.events().getFirst()));
        service.negotiate(viewer,5,10);service.audioBankReady(viewer,new Wire.AudioBankReady(4,bank,true));assertTrue(service.audioBanks(viewer).isEmpty());
        service.audioBankReady(viewer,ack);assertTrue(service.soundReady(viewer,bank.events().getFirst()));
        assertFalse(service.soundReady(viewer,"expertmagic:arcane.unknown"));
        service.audioBankReady(viewer,new Wire.AudioBankReady(5,bank,false));assertTrue(service.audioBanks(viewer).isEmpty());
    }

    @Test void queuedEncodedBytesRespectLegacyBudgetBeforeResourcePacketsAreSent() throws Exception {
        var image=new java.awt.image.BufferedImage(180,180,java.awt.image.BufferedImage.TYPE_INT_ARGB);
        var random=new Random(73);for(int y=0;y<180;y++) for(int x=0;x<180;x++) image.setRGB(x,y,random.nextInt());
        var output=new java.io.ByteArrayOutputStream();assertTrue(javax.imageio.ImageIO.write(image,"png",output));
        var png=new VisualMesh.Png(180,180,output.toByteArray());
        var service=new ServerVisuals(id->true,(id,bytes)->{},()->1000);UUID old=UUID.randomUUID(),next=UUID.randomUUID();
        service.negotiate(old,1,9);service.negotiate(next,2,10);long queued=0;int refused=0;
        for(int i=0;i<40;i++) {
            var id=new ActionId("test:mesh"+i);
            var mesh=new VisualMesh.Asset(id,List.of(new VisualMesh.Part("core",List.of(
                    new VisualMesh.Vertex(0,0,0,0,0),new VisualMesh.Vertex(1,0,0,1,0),new VisualMesh.Vertex(0,1,0,0,1)),
                    List.of(new VisualMesh.Triangle(0,1,2)))),png);
            service.registerMesh(mesh);
            var asset=new Asset(new ActionId("test:resource"+i),List.of(new Part("core","",Bone.INHERIT,Kind.MODEL,Transform.IDENTITY,
                    List.of(new Model(id.value(),1,Vec.ZERO,"core")),1,View.ALWAYS,0,0)));
            service.register(asset);int size=VisualMeshCodec.encode(mesh).length;
            boolean fits=queued+size<=VisualMeshAssembly.byteLimit(9);
            assertEquals(fits,service.prepare(old,asset.id()));assertTrue(service.prepare(next,asset.id()));
            if(fits) queued+=size;else refused++;
        }
        assertTrue(refused>0,"Fixture must cross the actual encoded 4 MiB boundary");
    }
}
