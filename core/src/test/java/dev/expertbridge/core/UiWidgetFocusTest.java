package dev.expertbridge.core;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** The same production retention helper is used by styled and scene-overlay rebuilds. */
class UiWidgetFocusTest {
    @Test void initialAbsentFocusOnNonemptyImmutableWidgetsDoesNotThrow() {
        var a = new Object(); var b = new Object(); var c = new Object();
        assertNull(UiWidgetFocus.retain(null, List.of(a)));
        assertNull(UiWidgetFocus.retain(null, List.of(a, b, c)));
        assertNull(UiWidgetFocus.retain(null, List.copyOf(List.of(a, b, c))));
    }
    @Test void emptyImmutableWidgetsClearBothAbsentAndStaleFocus() {
        assertNull(UiWidgetFocus.retain(null, List.of()));
        assertNull(UiWidgetFocus.retain(new Object(), List.of()));
    }
    @Test void retainedInstanceSurvivesReorderingAndRemovedInstanceIsCleared() {
        var a = new Object(); var b = new Object(); var c = new Object();
        assertSame(b, UiWidgetFocus.retain(b, List.of(a, b, c)));
        assertSame(b, UiWidgetFocus.retain(b, List.of(c, b, a)));
        assertNull(UiWidgetFocus.retain(b, List.of(a, c)));
    }
    @Test void equalReplacementIsNotTheFocusedNativeWidget() {
        record Widget(String id) {}
        var old = new Widget("same"); var replacement = new Widget("same");
        assertEquals(old, replacement);
        assertNull(UiWidgetFocus.retain(old, List.of(replacement)));
        assertSame(old, UiWidgetFocus.retain(old, List.of(replacement, old)));
    }
    @Test void repeatedRebuildCloseReopenAndUpdateNeverRestoreStaleFocus() {
        Object a = new Object(), b = new Object(), c = new Object(), focused = null;
        for (int cycle = 0; cycle < 10; cycle++) {
            focused = UiWidgetFocus.retain(focused, List.of(a, b, c));
            assertNull(focused); // first open / reopen has no focus
            focused = b; // explicit native focus event
            for (int refresh = 0; refresh < 5; refresh++) {
                focused = UiWidgetFocus.retain(focused, List.copyOf(List.of(c, a, b)));
                assertSame(b, focused);
            }
            focused = UiWidgetFocus.retain(focused, List.of(a, c));
            assertNull(focused); // live update removed focused widget
            focused = UiWidgetFocus.retain(focused, List.of(a, b, c));
            assertNull(focused); // reappearance is not an implicit focus event
            focused = a;
            focused = UiWidgetFocus.retain(focused, List.of());
            assertNull(focused); // closed / cleared widgets
        }
    }
}
