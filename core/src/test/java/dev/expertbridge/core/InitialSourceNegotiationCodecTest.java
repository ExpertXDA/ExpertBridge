package dev.expertbridge.core;
import dev.expertbridge.api.*;import java.util.*;import org.junit.jupiter.api.Test;import static org.junit.jupiter.api.Assertions.*;
/** Actual preserved46 decoder, not a model of decoder permissiveness. No JVM has run this held test yet. */
class InitialSourceNegotiationCodecTest {
 @Test void oldDecoderAcceptsWholeOfferAndOriginalClientFeatures(){
  var offer=new AvatarWire.Features(7,new Avatars.Support(AvatarWire.INITIAL_SOURCE_OFFER_VERSION,Set.of()));
  byte[] raw=AvatarWire.encode(offer);var decoded=assertInstanceOf(LegacyAvatarWire46.Features.class,LegacyAvatarWire46.decode(raw));assertEquals(8,decoded.support().version());assertTrue(decoded.support().capabilities().isEmpty());assertEquals(7,Avatars.VERSION);
  var legacy=new AvatarWire.Features(7,new Avatars.Support(7,EnumSet.allOf(Avatars.Capability.class)));var previous=LegacyAvatarWire46.decode(AvatarWire.encode(legacy));assertInstanceOf(LegacyAvatarWire46.Features.class,previous);
  assertArrayEquals(LegacyAvatarWire46.encode((LegacyAvatarWire46.Features)previous),AvatarWire.encode(legacy));
  assertThrows(IllegalArgumentException.class,()->LegacyAvatarWire46.decode(Arrays.copyOf(raw,raw.length+1)));
  var streamOffer=new AvatarWire.Features(7,new Avatars.Support(AvatarWire.INITIAL_STREAM_OFFER_VERSION,Set.of()));var oldStreamOffer=assertInstanceOf(LegacyAvatarWire46.Features.class,LegacyAvatarWire46.decode(AvatarWire.encode(streamOffer)));assertEquals(AvatarWire.INITIAL_STREAM_OFFER_VERSION,oldStreamOffer.support().version());assertTrue(oldStreamOffer.support().capabilities().isEmpty());
  byte[] unknown=raw.clone();unknown[10]=(byte)0x80;assertThrows(IllegalArgumentException.class,()->LegacyAvatarWire46.decode(unknown));
 }
 @Test void responseWithoutOfferNeverEnablesAndDuplicateOfferIsBounded(){
  List<AvatarWire.Message> sent=new ArrayList<>();var server=new ServerAvatars(v->true,(v,b)->sent.add(AvatarWire.decode(((Wire.AvatarData)Wire.decode(b)).payload())),()->0L);UUID v=UUID.randomUUID();var support=new Avatars.Support(7,Set.of());
  server.negotiate(v,3,support);server.initialSourceFeatures(v,3);assertFalse(server.initialSourceSupported(v));server.offerInitialSource(v,2);assertTrue(sent.isEmpty());server.offerInitialSource(v,3);server.offerInitialSource(v,3);assertEquals(1,sent.size());server.initialSourceFeatures(v,2);assertFalse(server.initialSourceSupported(v));server.initialSourceFeatures(v,3);assertTrue(server.initialSourceSupported(v));assertEquals(support,server.support(v));server.disconnect(v);assertFalse(server.initialSourceSupported(v));server.negotiate(v,4,support);server.initialSourceFeatures(v,3);server.initialSourceFeatures(v,4);assertFalse(server.initialSourceSupported(v));
 }
}
