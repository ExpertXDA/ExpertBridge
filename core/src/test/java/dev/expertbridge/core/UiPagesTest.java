package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class UiPagesTest {
 UUID player=UUID.randomUUID();ServerUis service=new ServerUis(p->true,(p,b)->{},()->0L,e->{throw e;});Uis.Owner owner;UUID session;long sequence;Queue<Runnable> platform=new ConcurrentLinkedQueue<>();List<Throwable> errors=new ArrayList<>();UiPages.Limits limits=UiPages.Limits.DEFAULT;List<CompletableFuture<List<UiDocument.Node>>> work=new ArrayList<>();AtomicBoolean permitted=new AtomicBoolean(true);java.util.function.Predicate<UiPages.Request> access=r->permitted.get();
 List<UiDocument.Node> rows(int start){var list=new ArrayList<UiDocument.Node>();for(int i=start;i<start+4;i++)list.add(UiNodes.node("row-"+i,UiDocument.Kind.BUTTON).size(100,18).text("Row "+i).action(new ActionId("demo:select")).build());return list;}
 Subscription setup(){service.negotiate(player,1);owner=service.register("demo");var list=UiNodes.node("records",UiDocument.Kind.LIST).size(110,40).page(20,0,4,18).action(new ActionId("demo:page")).add(rows(0).toArray(UiDocument.Node[]::new)).build();session=owner.open(player,new UiDocument(new ActionId("demo:catalog"),UiDocument.SCHEMA,list));service.receive(player,new Wire.UiReady(1,session,1));return UiPages.bind(owner,"records",limits,access,request->{var future=new CompletableFuture<List<UiDocument.Node>>();work.add(future);return future;},platform::add,errors::add);}
 void request(int start){service.receive(player,new Wire.UiAction(1,session,1,sequence++,"records",new Uis.PageRequest(0,start).value()));}
 void finish(){while(!platform.isEmpty())platform.remove().run();}
 UiDocument.VirtualPage page(){return (UiDocument.VirtualPage)owner.document(player,session).orElseThrow().root().control();}
 @Test void latestViewportCoalescesAndOldProviderResultCannotReplaceIt(){try(var binding=setup()){request(4);request(8);request(12);assertEquals(1,work.size());work.get(0).complete(rows(4));finish();assertEquals(0,page().start());assertEquals(2,work.size());work.get(1).complete(rows(12));finish();assertEquals(12,page().start());assertTrue(errors.isEmpty());}}
 @Test void returningToLoadedPageCancelsAnOutstandingRequest(){try(var binding=setup()){request(4);request(0);work.getFirst().complete(rows(4));finish();assertEquals(0,page().start());assertEquals(1,work.size());assertTrue(errors.isEmpty());}}
 @Test void permissionsAreRecheckedBeforePublishingAndCloseDoesNotReopen(){try(var binding=setup()){request(4);permitted.set(false);work.getFirst().complete(rows(4));finish();assertTrue(owner.document(player,session).isEmpty());}try(var binding=setupFresh()){request(4);owner.close(player,session);work.getLast().complete(rows(4));finish();assertTrue(owner.document(player,session).isEmpty());}}
 Subscription setupFresh(){service=new ServerUis(p->true,(p,b)->{},()->0L,e->{throw e;});sequence=0;permitted.set(true);return setup();}
 @Test void providerFailureKeepsPreviousRowsAndPublishesAnErrorState(){try(var binding=setup()){request(4);work.getFirst().completeExceptionally(new IllegalStateException("source unavailable"));finish();assertTrue(page().failed());assertEquals(0,page().start());assertEquals("row-0",owner.document(player,session).orElseThrow().root().children().getFirst().key());assertEquals(1,errors.size());}}
 @Test void timeoutDoesNotReleaseUnsettledProviderAndOnlyLatestRetryStarts()throws Exception{limits=new UiPages.Limits(1,100);try(var binding=setup()){request(4);for(int i=0;i<200&&platform.isEmpty();i++)Thread.sleep(10);assertFalse(platform.isEmpty(),"Timeout callback was not scheduled");finish();assertTrue(page().failed());assertEquals(1,errors.size());assertInstanceOf(TimeoutException.class,errors.getFirst());request(8);request(12);assertEquals(1,work.size());work.getFirst().complete(rows(4));finish();assertEquals(0,page().start(),"Expired result must not become visible");assertEquals(2,work.size());work.getLast().complete(rows(12));finish();assertEquals(12,page().start());assertFalse(page().failed());assertEquals(1,errors.size());}}
 @Test void closedWindowsKeepAdmissionUntilTheirProviderSettles(){limits=new UiPages.Limits(1,5000);try(var binding=setup()){var original=owner.document(player,session).orElseThrow();request(4);owner.close(player,session);session=owner.open(player,original);service.receive(player,new Wire.UiReady(1,session,1));request(4);assertEquals(1,work.size());assertTrue(page().failed());assertInstanceOf(RejectedExecutionException.class,errors.getFirst());work.getFirst().complete(rows(4));finish();assertEquals(0,page().start());request(8);assertEquals(2,work.size());work.getLast().complete(rows(8));finish();assertEquals(8,page().start());}}
 void disableParent(){var old=owner.document(player,session).orElseThrow();var root=UiNodes.node("disabled-parent",UiDocument.Kind.PANEL).size(110,40).enabled(false).add(old.root()).build();assertTrue(owner.update(player,session,new UiDocument(old.template(),old.schema(),root)));}
 @Test void ancestorDisabledDuringFetchPreventsPublishing(){try(var binding=setup()){request(4);disableParent();work.getFirst().complete(rows(4));finish();var current=owner.document(player,session).orElseThrow();assertFalse(current.enabled("records"));assertEquals(0,((UiDocument.VirtualPage)current.index().get("records").control()).start());assertTrue(errors.isEmpty());}}
 @Test void ancestorDisabledWhileCoalescingPreventsStartingNextProvider(){try(var binding=setup()){request(4);request(8);disableParent();work.getFirst().complete(rows(4));finish();assertEquals(1,work.size());assertTrue(errors.isEmpty());}}
 @Test void closingBindingDropsPendingCompletionAndFurtherRequests(){var binding=setup();request(4);binding.close();work.getFirst().complete(rows(4));finish();request(8);assertEquals(1,work.size());assertEquals(0,page().start());assertTrue(errors.isEmpty());binding.close();}
 @Test void providerLimitsHaveValidatedBounds(){assertEquals(64,UiPages.Limits.DEFAULT.maximumConcurrentRequests());assertEquals(5000,UiPages.Limits.DEFAULT.timeoutMillis());assertThrows(IllegalArgumentException.class,()->new UiPages.Limits(0,5000));assertThrows(IllegalArgumentException.class,()->new UiPages.Limits(257,5000));assertThrows(IllegalArgumentException.class,()->new UiPages.Limits(1,99));assertThrows(IllegalArgumentException.class,()->new UiPages.Limits(1,60001));assertDoesNotThrow(()->new UiPages.Limits(256,60000));}
 @Test void accessCallbackClosingWindowPreventsStartingProvider(){var calls=new java.util.concurrent.atomic.AtomicInteger();access=r->{if(calls.incrementAndGet()==2)owner.close(player,session);return true;};try(var binding=setup()){request(4);assertTrue(work.isEmpty());assertTrue(owner.document(player,session).isEmpty());}}
 @Test void accessCallbackDisablingParentCannotPublishAnEarlierEnabledTree(){var calls=new java.util.concurrent.atomic.AtomicInteger();access=r->{if(calls.incrementAndGet()==3)disableParent();return true;};try(var binding=setup()){request(4);work.getFirst().complete(rows(4));finish();var current=owner.document(player,session).orElseThrow();assertFalse(current.enabled("records"));assertEquals(0,((UiDocument.VirtualPage)current.index().get("records").control()).start());assertTrue(errors.isEmpty());}}

 @Test
 void aNewGenerationCanLoadBeforeTheOldProviderSettles() {
     try (var binding = setup()) {
         request(4);
         requestNewGeneration();
         assertEquals(2, work.size(), "The obsolete provider must not block a new data set when capacity is available");

         work.get(1).complete(rows(8));
         finish();
         assertEquals(8, page().start());
         assertEquals(1, page().generation());

         work.getFirst().complete(rows(4));
         finish();
         assertEquals(8, page().start());
         assertEquals("row-8", owner.document(player, session).orElseThrow().root().children().getFirst().key());
         assertTrue(errors.isEmpty());
     }
 }

 @Test
 void aSupersededGenerationStillHoldsItsProviderCapacity() {
     limits = new UiPages.Limits(1, 5000);
     try (var binding = setup()) {
         request(4);
         requestNewGeneration();
         assertEquals(1, work.size());
         work.getFirst().complete(rows(4));
         finish();
         assertEquals(2, work.size());
         assertEquals(0, page().start());
         work.get(1).complete(rows(8));
         finish();
         assertEquals(8, page().start());
         assertTrue(errors.isEmpty());
     }
 }

 private void requestNewGeneration() {
     var document = owner.document(player, session).orElseThrow();
     var list = UiNodes.node("records", UiDocument.Kind.LIST).size(110, 40)
             .page(20, 0, 4, 18, 1).action(new ActionId("demo:page"))
             .add(rows(0).toArray(UiDocument.Node[]::new)).build();
     assertTrue(owner.update(player, session, UiTrees.replace(document, "records", list)));
     service.receive(player, new Wire.UiReady(1, session, 2));
     service.receive(player, new Wire.UiAction(1, session, 2, sequence++, "records", new Uis.PageRequest(1, 8).value()));
 }
}
