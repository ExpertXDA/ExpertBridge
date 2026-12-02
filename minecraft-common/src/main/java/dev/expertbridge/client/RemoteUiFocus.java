package dev.expertbridge.client;

import dev.expertbridge.mixin.EditBoxAccessor;
import dev.expertbridge.mixin.MultiLineEditBoxAccessor;
import dev.expertbridge.mixin.MultilineTextFieldAccessor;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.Whence;
import net.minecraft.client.gui.components.events.GuiEventListener;

import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Restores the focused widget and text selection when a remote screen is rebuilt. */
final class RemoteUiFocus {
    private RemoteUiFocus() {}

    record FocusState(
            String key, String graph, int cursor, int highlight, int display, double scroll) {}

    static FocusState capture(
            Map<String, AbstractWidget> controls,
            Map<String, String> graphParents,
            Supplier<GuiEventListener> focused) {
        for (var entry : controls.entrySet())
            if (entry.getValue() == focused.get() || entry.getValue().isFocused()) {
                int cursor = 0, highlight = 0, display = 0;
                double scroll = 0;
                if (entry.getValue() instanceof EditBox field) {
                    cursor = field.getCursorPosition();
                    var access = (EditBoxAccessor) (Object) field;
                    highlight = access.bridge$highlight();
                    display = access.bridge$display();
                }
                if (entry.getValue() instanceof MultiLineEditBox field) {
                    var text = ((MultiLineEditBoxAccessor) (Object) field).bridge$field();
                    cursor = text.cursor();
                    highlight = ((MultilineTextFieldAccessor) (Object) text).bridge$anchor();
                    scroll = field.scrollAmount();
                }
                return new FocusState(
                        entry.getKey(),
                        graphParents.get(entry.getKey()),
                        cursor,
                        highlight,
                        display,
                        scroll);
            }
        return null;
    }

    static void restore(
            FocusState state,
            Map<String, AbstractWidget> controls,
            Set<String> enabled,
            Consumer<AbstractWidget> focus) {
        if (state == null) return;
        String target = state.key();
        var widget = controls.get(target);
        if (widget == null && state.graph() != null) {
            target = state.graph();
            widget = controls.get(target);
        }
        if (widget == null || !enabled.contains(target) && !target.equals("$close")) return;
        focus.accept(widget);
        if (widget instanceof EditBox field) {
            field.setCursorPosition(Math.min(state.cursor(), field.getValue().length()));
            field.setHighlightPos(Math.min(state.highlight(), field.getValue().length()));
            ((EditBoxAccessor) (Object) field)
                    .bridge$display(Math.min(state.display(), field.getValue().length()));
        } else if (widget instanceof MultiLineEditBox field) {
            var text = ((MultiLineEditBoxAccessor) (Object) field).bridge$field();
            text.setSelecting(false);
            text.seekCursor(
                    Whence.ABSOLUTE, Math.min(state.highlight(), field.getValue().length()));
            text.setSelecting(true);
            text.seekCursor(Whence.ABSOLUTE, Math.min(state.cursor(), field.getValue().length()));
            text.setSelecting(false);
            field.setScrollAmount(state.scroll());
        }
    }
}
