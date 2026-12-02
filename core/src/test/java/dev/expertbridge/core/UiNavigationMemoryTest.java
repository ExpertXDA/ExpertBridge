package dev.expertbridge.core;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class UiNavigationMemoryTest {
    @Test void restoreIntersectsStableKeysAndRetainsOnlyVisualState() {
        var memory=new UiNavigationMemory();var offsets=new HashMap<>(Map.of("words.page1",81,"result",40));
        var focus=new UiNavigationMemory.Focus("search","pot",2,1,0,0);
        memory.remember("demo:composer",offsets,focus,100);offsets.clear();
        var restored=memory.restore("demo:composer",Set.of("words.page2","result","search"),200).orElseThrow();
        assertEquals(Map.of("result",40),restored.offsets());assertEquals(focus,restored.focus().orElseThrow());
        assertTrue(memory.restore("other:composer",Set.of("result"),200).isEmpty());
        assertTrue(memory.restore("demo:composer",Set.of("result"),200).orElseThrow().focus().isEmpty());
        assertThrows(UnsupportedOperationException.class,()->restored.offsets().clear());
        memory.clear();assertEquals(0,memory.size());
    }
    @Test void expiryConnectionResetAndBudgetsBoundMemory() {
        var memory=new UiNavigationMemory();var offsets=new LinkedHashMap<String,Integer>();
        for(int i=0;i<1000;i++)offsets.put("scroll"+i,i);
        for(int i=0;i<50;i++)memory.remember("demo:t"+i,offsets,null,100+i);
        assertEquals(32,memory.size());
        assertTrue(memory.restore("demo:t0",offsets.keySet(),150).isEmpty());
        assertEquals(128,memory.restore("demo:t49",offsets.keySet(),150).orElseThrow().offsets().size());
        assertTrue(memory.restore("demo:t49",offsets.keySet(),600150).isEmpty());
        assertEquals(0,memory.size());
        memory.remember("demo:new",Map.of(),null,200);assertTrue(memory.restore("demo:new",Set.of(),100).isEmpty());
        assertThrows(IllegalArgumentException.class,()->new UiNavigationMemory.Focus("search","",0,0,0,Double.NaN));
    }
}
