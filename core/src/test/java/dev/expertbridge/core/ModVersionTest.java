package dev.expertbridge.core;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ModVersionTest {
 @Test void ordersBuildsNumerically(){assertTrue(ModVersion.older("1.1.0-dev.5","1.1.0-dev.10"));assertTrue(ModVersion.older("1.1.0-dev.10","1.1.0"));assertFalse(ModVersion.older("1.2.0","1.1.0"));assertEquals(0,ModVersion.compare("1.1.0+abc","1.1.0+xyz"));}
 @Test void malformedIsNotAdvertisedAsOutdated(){assertFalse(ModVersion.older("garbage","1.1.0"));assertThrows(IllegalArgumentException.class,()->ModVersion.compare("1.01.0","1.1.0"));}
 @Test void reportsCurrentReleaseWithoutBreakingTheVersionTwoAdmissionFloor() {
     String version = "3.0.0-dev.1";
     String hello = ModVersion.clientHelloVersion(version);
     assertEquals(0, ModVersion.compare("2.1.0", hello));
     assertEquals(version, ModVersion.clientReleaseVersion(hello));
     assertEquals("2.1.0-dev.6", ModVersion.clientReleaseVersion("2.1.0-dev.6"));
 }
 @Test void fifthMajorRetainsMultimediaAndReportsItsActualRelease() {
     String release = "5.0.0";
     String hello = ModVersion.clientHelloVersion(release);
     assertEquals(0, ModVersion.compare("2.1.0", hello));
     assertEquals(release, ModVersion.clientReleaseVersion(hello));
     assertTrue(ModVersion.supportsCatalog(release));
     assertTrue(ModVersion.supportsMultimedia(release));
 }
 @Test void reportsHelloAndClearsOnDisconnect(){var player=java.util.UUID.randomUUID();var server=new BridgeServer("n","b","1.0.0",128,40,5000,new BridgeServer.Transport(){public void send(java.util.UUID p,byte[] d){}public void warn(java.util.UUID p,dev.expertbridge.api.ClientState s){}},()->0L,e->{throw e;});server.connect(player);assertTrue(server.clientVersion(player).isEmpty());server.receive(player,Wire.encode(new Wire.Hello(1,"1.1.0-dev.5")));assertEquals("1.1.0-dev.5",server.clientVersion(player).orElseThrow());server.disconnect(player);assertTrue(server.clientVersion(player).isEmpty());}
}
