package dev.expertbridge.core;

import dev.expertbridge.api.*;

import java.util.*;
import java.util.function.ToIntBiFunction;

/** Pure opt-in window reflow. Measurements are logical pixels supplied by the client's font. */
public final class UiResponsiveLayout {
    private static final int COMPACT_VIDEO_MIN_HEIGHT = 40;

    private UiResponsiveLayout() {}

    private static boolean actor(UiDocument.Node node) {
        return node.kind() == UiDocument.Kind.ENTITY_PREVIEW
                || node.kind() == UiDocument.Kind.ACTOR_SCENE;
    }

    public static boolean illustrated(UiDocument.Node node) {
        return actor(node)
                || node.kind() == UiDocument.Kind.CARD
                || node.children().stream().anyMatch(UiResponsiveLayout::illustrated);
    }

    public static boolean adaptive(UiDocument.Node node) {
        return viewport(node) || node.control() instanceof UiInsets
                || node.kind() == UiDocument.Kind.ADAPTIVE
                || node.children().stream().anyMatch(UiResponsiveLayout::adaptive);
    }

    public static List<String> visible(UiDocument.Node node, int logicalWidth) {
        var policy = (UiDocument.Adaptive) node.control();
        return node.children().stream()
                .filter(
                        child ->
                                logicalWidth >= policy.threeColumnsAt()
                                        || child.key().equals(policy.primary())
                                        || logicalWidth >= policy.twoColumnsAt()
                                                && child.key().equals(policy.secondary()))
                .map(UiDocument.Node::key)
                .toList();
    }

    public static UiDocument.Node window(
            UiDocument.Node root,
            int logicalWidth,
            int logicalHeight,
            ToIntBiFunction<String, Integer> textHeight) {
        Objects.requireNonNull(textHeight);
        if (viewport(root)) return viewportFlow(root, Math.max(1, logicalWidth - 32),
                Math.max(1, logicalHeight - 48));
        if (illustrated(root))
            return illustratedWindow(root, logicalWidth, logicalHeight, textHeight);
        if (!adaptive(root)) return root;
        int width = Math.max(1, Math.min((int) root.bounds().width(), logicalWidth - 16));
        int height = Math.max(1, logicalHeight - 64);
        var pad = root.control() instanceof UiInsets insets ? insets : new UiInsets(0, 0, 4, 0, 4);
        int contentWidth = Math.max(1, width - pad.left() - pad.right()),
                fixed = pad.top() + pad.bottom();
        var measured = new ArrayList<UiDocument.Node>();
        int adaptiveCount = 0;
        for (var child : root.children()) {
            if (child.kind() == UiDocument.Kind.ACTION_FEEDBACK) continue;
            if (child.kind() == UiDocument.Kind.ADAPTIVE) {
                adaptiveCount++;
                measured.add(child);
            } else {
                int childWidth =
                        child.kind() == UiDocument.Kind.BUTTON
                                ? Math.min(contentWidth, (int) child.bounds().width())
                                : contentWidth;
                var placed =
                        reflow(
                                child,
                                childWidth,
                                (int) child.bounds().height(),
                                logicalWidth,
                                textHeight);
                measured.add(placed);
                fixed += (int) placed.bounds().height();
            }
        }
        fixed += Math.max(0, measured.size() - 1) * pad.gap();
        int remaining = Math.max(16, (height - fixed) / Math.max(1, adaptiveCount));
        var children = new ArrayList<UiDocument.Node>();
        for (var child : measured)
            children.add(
                    child.kind() == UiDocument.Kind.ADAPTIVE
                            ? reflow(child, contentWidth, remaining, logicalWidth, textHeight)
                            : child);
        return copy(root, root.kind(), width, height, children, root.control());
    }

    public static boolean viewport(UiDocument.Node node) {
        return node.kind() == UiDocument.Kind.COLUMN && node.tooltip().equals(UiDocument.VIEWPORT_WINDOW);
    }

    /** Fits absolute compact layouts by reclaiming the bottom of a video viewport. */
    public static UiDocument.Node fitCompactWindow(UiDocument.Node root, int availableHeight) {
        var bounds = root.bounds();
        int remaining = Math.max(0, (int) bounds.height() - availableHeight);
        if (remaining == 0 || root.kind() != UiDocument.Kind.PANEL
                || root.control() instanceof UiInsets || root.control() instanceof UiDocument.Selection) return root;
        for (int i = 0; i < root.children().size() && remaining > 0; i++) {
            var video = root.children().get(i);
            if (!(video.control() instanceof UiLiveVideo)
                    || video.tooltip().equals(UiLiveVideo.SHARE_BUTTON) || !video.children().isEmpty()) continue;
            var frame = video.bounds();
            int cut = Math.min(remaining, Math.max(0, (int) frame.height() - COMPACT_VIDEO_MIN_HEIGHT));
            if (cut == 0) continue;
            double end = frame.y() + frame.height();
            var children = new ArrayList<UiDocument.Node>(root.children().size());
            for (var child : root.children()) {
                var fitted = child == video
                        ? verticalBounds(child, frame.y(), frame.height() - cut, child.children())
                        : removeVerticalBand(child, end - cut, end);
                if (fitted == null) break;
                children.add(fitted);
            }
            if (children.size() == root.children().size()) {
                root = verticalBounds(root, bounds.y(), root.bounds().height() - cut, children);
                remaining -= cut;
            }
        }
        return root;
    }

    private static UiDocument.Node removeVerticalBand(UiDocument.Node node, double start, double end) {
        var bounds = node.bounds();
        double top = bounds.y(), bottom = top + bounds.height(), cut = end - start;
        if (bottom <= start) return node;
        if (top >= end) return verticalBounds(node, top - cut, bounds.height(), node.children());
        // Plain positioning wrappers can span the band without drawing anything in it.
        if (node.kind() != UiDocument.Kind.PANEL || !(node.control() instanceof UiDocument.Plain)
                || top > start || bottom < end) return null;
        var children = new ArrayList<UiDocument.Node>(node.children().size());
        for (var child : node.children()) {
            var fitted = removeVerticalBand(child, start - top, end - top);
            if (fitted == null) return null;
            children.add(fitted);
        }
        return verticalBounds(node, top, bounds.height() - cut, children);
    }

    private static UiDocument.Node verticalBounds(UiDocument.Node node, double y, double height,
                                                   List<UiDocument.Node> children) {
        var bounds = node.bounds();
        return new UiDocument.Node(node.key(), node.kind(),
                new UiDocument.Bounds(bounds.x(), y, bounds.width(), height),
                node.text(), node.action(), node.enabled(), children, node.control(), node.tooltip());
    }

    private static UiDocument.Node viewportFlow(UiDocument.Node node, int width, int height) {
        var kind = node.kind();
        width = Math.max(width, viewportMinimum(node, true));
        height = Math.max(height, viewportMinimum(node, false));
        if (kind != UiDocument.Kind.COLUMN && kind != UiDocument.Kind.ROW)
            return copy(node, kind, width, height, node.children(), node.control());

        var pad = node.control() instanceof UiInsets insets ? insets : new UiInsets(0, 0, 0, 0, 4);
        boolean horizontal = kind == UiDocument.Kind.ROW;
        int innerWidth = Math.max(1, width - pad.left() - pad.right());
        int innerHeight = Math.max(1, height - pad.top() - pad.bottom());
        var children = node.children().stream()
                .filter(child -> child.kind() != UiDocument.Kind.ACTION_FEEDBACK).toList();
        int slots = (horizontal ? innerWidth : innerHeight)
                - Math.max(0, children.size() - 1) * (horizontal ? 4 : pad.gap());
        int reserved = children.stream().mapToInt(child -> viewportMinimum(child, horizontal)).sum();
        int fixed = children.stream().filter(child -> !grows(child, horizontal))
                .mapToInt(child -> Math.max(0, authored(child, horizontal) - viewportMinimum(child, horizontal))).sum();
        int flexible = (int) children.stream().filter(child -> grows(child, horizontal)).count();
        int minimum = horizontal ? Math.min(72, Math.max(1, slots / 2)) : 20;
        int available = Math.max(0, slots - reserved);
        int fixedBudget = Math.max(0, available - (flexible == 0 ? 0 : minimum));
        var placed = new ArrayList<UiDocument.Node>();
        for (var child : children) {
            boolean grows = grows(child, horizontal);
            int base = viewportMinimum(child, horizontal);
            int desired = Math.max(0, authored(child, horizontal) - base);
            int extra = grows ? (available - Math.min(fixed, fixedBudget)) / flexible
                    : fixed == 0 ? 0 : (int) ((long) desired * Math.min(fixedBudget, fixed) / fixed);
            int axis = Math.max(1, base + extra);
            int childWidth = horizontal ? axis : innerWidth;
            int childHeight = horizontal
                    ? node.tooltip().equals(UiDocument.GROW) ? innerHeight
                    : Math.min(innerHeight, authored(child, false))
                    : axis;
            placed.add(viewportFlow(child, childWidth, childHeight));
        }
        return copy(node, kind, width, height, placed, node.control());
    }

    private static int viewportMinimum(UiDocument.Node node, boolean horizontal) {
        if (node.kind() == UiDocument.Kind.ATTACHMENT_INPUT) return horizontal ? 84 : 44;
        if (node.kind() != UiDocument.Kind.ROW && node.kind() != UiDocument.Kind.COLUMN) return 0;
        var pad = node.control() instanceof UiInsets insets ? insets : new UiInsets(0, 0, 0, 0, 4);
        boolean sameAxis = horizontal == (node.kind() == UiDocument.Kind.ROW);
        int required = 0;
        int children = 0;
        for (var child : node.children()) {
            if (child.kind() == UiDocument.Kind.ACTION_FEEDBACK) continue;
            children++;
            int size = viewportMinimum(child, horizontal);
            required = sameAxis ? required + Math.max(1, size) : Math.max(required, size);
        }
        if (required == 0 || sameAxis && required == children) return 0;
        int padding = horizontal ? pad.left() + pad.right() : pad.top() + pad.bottom();
        return required + padding + (sameAxis ? Math.max(0, children - 1) * (horizontal ? 4 : pad.gap()) : 0);
    }

    private static boolean grows(UiDocument.Node node, boolean horizontal) {
        return node.tooltip().equals(UiDocument.GROW)
                || (horizontal ? node.kind() == UiDocument.Kind.LOCAL_DRAFT
                : node.kind() == UiDocument.Kind.MEASURED_LIST || node.kind() == UiDocument.Kind.SCROLL
                        || node.kind() == UiDocument.Kind.MAP);
    }

    private static int authored(UiDocument.Node node, boolean horizontal) {
        return Math.max(1, (int) (horizontal ? node.bounds().width() : node.bounds().height()));
    }

    private static UiDocument.Node illustratedWindow(
            UiDocument.Node root,
            int viewport,
            int screenHeight,
            ToIntBiFunction<String, Integer> measure) {
        int width = Math.max(80, Math.min((int) root.bounds().width(), viewport - 48)),
                availableHeight = Math.max(80, screenHeight - 60),
                fixed = 0;
        // An authored window height is a preference, not permission to hide fixed actions.
        // The default/unspecified height retains the historical viewport-filling policy.
        int preferredHeight = (int) root.bounds().height();
        int height =
                preferredHeight >= 80
                        ? Math.min(preferredHeight, availableHeight)
                        : availableHeight;
        var pad = root.control() instanceof UiInsets insets ? insets : new UiInsets(0, 0, 0, 0, 4);
        int contentWidth = Math.max(1, width - pad.left() - pad.right());
        fixed = pad.top() + pad.bottom();
        var children = new ArrayList<UiDocument.Node>();
        for (var child : root.children()) {
            if (child.kind() == UiDocument.Kind.ACTION_FEEDBACK) {
                children.add(child);
                continue;
            }
            if (child.kind() == UiDocument.Kind.SCROLL
                    || child.kind() == UiDocument.Kind.ADAPTIVE) {
                children.add(child);
                continue;
            }
            var placed =
                    reflow(child, contentWidth, (int) child.bounds().height(), viewport, measure);
            children.add(placed);
            fixed += (int) placed.bounds().height();
        }
        long flexible =
                children.stream()
                        .filter(
                                child ->
                                        child.kind() == UiDocument.Kind.SCROLL
                                                || child.kind() == UiDocument.Kind.ADAPTIVE)
                        .count();
        long visible =
                children.stream()
                        .filter(child -> child.kind() != UiDocument.Kind.ACTION_FEEDBACK)
                        .count();
        fixed += Math.max(0, (int) visible - 1) * pad.gap();
        height = Math.min(availableHeight, Math.max(height, fixed + 16 * (int) flexible));
        int remaining = Math.max(16, (height - fixed) / Math.max(1, (int) flexible));
        for (int i = 0; i < children.size(); i++) {
            var child = children.get(i);
            if (child.kind() == UiDocument.Kind.SCROLL || child.kind() == UiDocument.Kind.ADAPTIVE)
                children.set(i, reflow(child, contentWidth, remaining, viewport, measure));
        }
        return copy(root, root.kind(), width, height, children, root.control());
    }

    private static UiDocument.Node reflow(
            UiDocument.Node node,
            int width,
            int height,
            int viewport,
            ToIntBiFunction<String, Integer> measure) {
        width = Math.max(1, width);
        height = Math.max(1, height);
        var children = new ArrayList<UiDocument.Node>();
        var kind = node.kind();
        var control = node.control();
        if (actor(node)) {
            height = viewport < 400 ? 1 : Math.min(height, viewport < 600 ? 128 : 220);
        } else if (kind == UiDocument.Kind.CARD) {
            height = Math.max(32, Math.min(height, viewport < 600 ? 96 : 126));
        } else if (kind == UiDocument.Kind.ADAPTIVE) {
            var keys = visible(node, viewport);
            int available = Math.max(keys.size(), width - Math.max(0, keys.size() - 1) * 4);
            for (var child : node.children())
                if (keys.contains(child.key())) {
                    int paneWidth =
                            available / keys.size()
                                    + (children.size() < available % keys.size() ? 1 : 0);
                    children.add(reflow(child, paneWidth, height, viewport, measure));
                }
            kind = UiDocument.Kind.ROW;
            control = new UiDocument.Plain();
        } else if (kind == UiDocument.Kind.SCROLL) {
            for (var child : node.children()) {
                boolean sceneRow =
                        child.kind() == UiDocument.Kind.ROW
                                && child.children().stream().anyMatch(n -> actor(n));
                int availableWidth = Math.max(1, width - 4);
                var placed =
                        reflow(
                                child,
                                availableWidth,
                                sceneRow || child.kind() == UiDocument.Kind.CANVAS
                                        ? Math.min(height, (int) child.bounds().height())
                                        : (int) child.bounds().height(),
                                viewport,
                                measure);
                if (child.kind() == UiDocument.Kind.CANVAS && !child.children().isEmpty()) {
                    var b = placed.bounds();
                    placed =
                            new UiDocument.Node(
                                    placed.key(),
                                    placed.kind(),
                                    new UiDocument.Bounds(
                                            Math.max(0, (availableWidth - b.width()) / 2),
                                            b.y(),
                                            b.width(),
                                            b.height()),
                                    placed.text(),
                                    placed.action(),
                                    placed.enabled(),
                                    placed.children(),
                                    placed.control(),
                                    placed.tooltip());
                }
                children.add(placed);
            }
        } else if (kind == UiDocument.Kind.ROW && width < 360 && compactCollection(node)) {
            int sum = 0;
            for (var child : node.children()) {
                var placed = reflow(child, width, (int) child.bounds().height(), viewport, measure);
                children.add(placed);
                sum += (int) placed.bounds().height() + 4;
            }
            height = Math.max(1, sum - 4);
            kind = UiDocument.Kind.COLUMN;
        } else if (kind == UiDocument.Kind.ROW) {
            int sceneHeight = height;
            var row =
                    node.children().stream()
                            .filter(child -> viewport >= 400 && sceneHeight >= 64 || !actor(child))
                            .toList();
            int gaps = Math.max(0, row.size() - 1) * 4,
                    available = Math.max(row.size(), width - gaps);
            double weights = row.stream().mapToDouble(n -> Math.max(1, n.bounds().width())).sum();
            int used = 0, maxHeight = illustrated(node) ? 0 : height;
            for (int i = 0; i < row.size(); i++) {
                var child = row.get(i);
                int childWidth =
                        i == row.size() - 1
                                ? available - used
                                : Math.max(
                                        1,
                                        (int)
                                                Math.floor(
                                                        available
                                                                * Math.max(
                                                                        1, child.bounds().width())
                                                                / Math.max(1, weights)));
                used += childWidth;
                var placed =
                        reflow(
                                child,
                                childWidth,
                                actor(child)
                                        ? Math.min(height, (int) child.bounds().height())
                                        : (int) child.bounds().height(),
                                viewport,
                                measure);
                children.add(placed);
                maxHeight = Math.max(maxHeight, (int) placed.bounds().height());
            }
            height = maxHeight;
        } else if (kind == UiDocument.Kind.COLUMN || kind == UiDocument.Kind.PANEL) {
            var pad = control instanceof UiInsets insets ? insets : new UiInsets(0, 0, 0, 0, 4);
            int sum = pad.top() + pad.bottom();
            for (var child : node.children()) {
                if (child.kind() == UiDocument.Kind.ACTION_FEEDBACK) continue;
                var placed =
                        reflow(
                                child,
                                Math.max(1, width - pad.left() - pad.right()),
                                (int) child.bounds().height(),
                                viewport,
                                measure);
                children.add(placed);
                sum += (int) placed.bounds().height() + pad.gap();
            }
            height = Math.max(1, sum - (children.isEmpty() ? 0 : pad.gap()));
        } else if (kind == UiDocument.Kind.CANVAS && !node.children().isEmpty()) {
            // Canvas children are authored hit areas in the same coordinate plane as normalized
            // marks. Preserve the aspect ratio and their centres when responsive width changes.
            double scale =
                    Math.min(
                            1,
                            Math.min(
                                    width / Math.max(1, node.bounds().width()),
                                    height / Math.max(1, node.bounds().height())));
            width = Math.max(1, (int) Math.round(node.bounds().width() * scale));
            height = Math.max(1, (int) Math.round(node.bounds().height() * scale));
            for (var child : node.children()) {
                var bounds = child.bounds();
                boolean button = child.kind() == UiDocument.Kind.BUTTON;
                int cw =
                        button
                                ? (int) bounds.width()
                                : Math.max(1, (int) Math.round(bounds.width() * scale));
                int ch =
                        button
                                ? (int) bounds.height()
                                : Math.max(1, (int) Math.round(bounds.height() * scale));
                var placed = button ? child : reflow(child, cw, ch, viewport, measure);
                double x =
                        button
                                ? (bounds.x() + bounds.width() / 2) * scale - cw / 2d
                                : bounds.x() * scale;
                double y =
                        button
                                ? (bounds.y() + bounds.height() / 2) * scale - ch / 2d
                                : bounds.y() * scale;
                children.add(
                        new UiDocument.Node(
                                placed.key(),
                                placed.kind(),
                                new UiDocument.Bounds(x, y, cw, ch),
                                placed.text(),
                                placed.action(),
                                placed.enabled(),
                                placed.children(),
                                placed.control(),
                                placed.tooltip()));
            }
        } else if (kind == UiDocument.Kind.METRIC) {
            var metric = (UiMetric) control;
            height =
                    Math.clamp(
                            measure.applyAsInt(metric.label(node.text()), width)
                                    + measure.applyAsInt(metric.transition(metric.value()), width),
                            1,
                            32768);
        } else if (kind == UiDocument.Kind.TEXT) {
            height = Math.clamp(measure.applyAsInt(node.text(), width), 1, 32768);
        } else children.addAll(node.children());
        return copy(node, kind, width, height, children, control);
    }

    private static boolean compactCollection(UiDocument.Node row) {
        return !row.children().isEmpty()
                && row.children().stream()
                        .allMatch(
                                child ->
                                        child.kind() == UiDocument.Kind.COLUMN
                                                && !child.children().isEmpty()
                                                && child.children().getFirst().kind()
                                                        == UiDocument.Kind.CARD
                                                && child.children().getFirst().bounds().height()
                                                        <= 72);
    }

    private static UiDocument.Node copy(
            UiDocument.Node node,
            UiDocument.Kind kind,
            int width,
            int height,
            List<UiDocument.Node> children,
            UiDocument.Control control) {
        return new UiDocument.Node(
                node.key(),
                kind,
                new UiDocument.Bounds(0, 0, width, height),
                node.text(),
                node.action(),
                node.enabled(),
                children,
                control,
                node.tooltip());
    }
}
