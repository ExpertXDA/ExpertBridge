package dev.expertbridge.core;
import dev.expertbridge.api.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.io.*;
import static org.junit.jupiter.api.Assertions.*;
class PlayerSlotDataTest {
 @Test void fullBytesAndBeforeEvidenceSurviveAndCannotBeMutatedByCaller()throws Exception{
  UUID player=UUID.randomUUID();byte[] item={1,0,2,3};var group=new PlayerSlotData.Group("Сумка",ItemStores.DeathPolicy.KEEP,ItemStores.ClosePolicy.RECOVERY,Map.of("one",item));item[0]=9;var state=new PlayerSlotData.State(player,"server",PlayerSlotData.Phase.OPEN,7,Map.of(new ActionId("test:bag"),group),List.of(new byte[]{4,5}),new byte[]{6,7});byte[] data=PlayerSlotData.encode(state);var read=PlayerSlotData.decode(data,player,"server");assertArrayEquals(new byte[]{1,0,2,3},read.groups().get(new ActionId("test:bag")).items().get("one"));assertEquals(PlayerSlotData.Phase.OPEN,read.phase());assertArrayEquals(new byte[]{6,7},read.before());var copy=read.groups().get(new ActionId("test:bag")).items();copy.get("one")[0]=99;assertArrayEquals(data,PlayerSlotData.encode(read));
 }
 @Test void corruptionIdentityAndEveryTruncationAreRejected()throws Exception{UUID player=UUID.randomUUID();byte[] data=PlayerSlotData.encode(PlayerSlotData.empty(player,"server"));for(int i=0;i<data.length;i++){byte[] cut=Arrays.copyOf(data,i);assertThrows(IOException.class,()->PlayerSlotData.decode(cut,player,"server"));}assertThrows(IOException.class,()->PlayerSlotData.decode(data,UUID.randomUUID(),"server"));assertThrows(IOException.class,()->PlayerSlotData.decode(data,player,"other"));data[data.length-1]^=1;assertThrows(IOException.class,()->PlayerSlotData.decode(data,player,"server"));}
}
