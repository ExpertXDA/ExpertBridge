package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.ResourceProfiles.AudioBank;
import dev.expertbridge.api.ResourceProfiles.Bundle;
import dev.expertbridge.api.ResourceProfiles.Entry;
import dev.expertbridge.api.ResourceProfiles.OrdinaryPack;
import dev.expertbridge.api.ResourceProfiles.Profile;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;

/** Validated publication data. Viewer preparation and leases belong to the coordinator. */
record ResourceProfilePlan(Profile profile, List<Step> evaluation, List<Entry> preparation,
                           List<Bundle> declaredBundles, List<Bundle> requiredBundles) {
    record Step(Entry entry, int[] dependencies, boolean required) {}

    private static final long MAX_ESTIMATED_CPU = 256L << 20;
    private static final long MAX_ESTIMATED_GPU = 256L << 20;

    static ResourceProfilePlan compile(Profile profile, String namespace) {
        var entries = new LinkedHashMap<ActionId, Entry>();
        long cpu = 0, gpu = 0;
        for (Entry entry : profile.entries()) {
            if (!entry.id().value().startsWith(namespace + ":") || entries.putIfAbsent(entry.id(), entry) != null)
                throw new IllegalArgumentException("Resource graph requires unique owned IDs");
            if (entry.cpuBytes() > MAX_ESTIMATED_CPU - cpu || entry.gpuBytes() > MAX_ESTIMATED_GPU - gpu)
                throw new IllegalArgumentException("Resource profile estimated residency budget");
            cpu += entry.cpuBytes();
            gpu += entry.gpuBytes();
        }

        var consumers = new HashMap<ActionId, List<ActionId>>();
        var remaining = new HashMap<ActionId, Integer>();
        var roots = new ArrayDeque<ActionId>();
        var required = new HashSet<ActionId>();
        for (Entry entry : entries.values()) {
            if (entry.required()) required.add(entry.id());
            var dependencies = new HashSet<>(entry.dependencies());
            if (dependencies.size() != entry.dependencies().size() || !entries.keySet().containsAll(dependencies))
                throw new IllegalArgumentException("Resource graph has absent or repeated dependencies");
            remaining.put(entry.id(), dependencies.size());
            if (dependencies.isEmpty()) roots.add(entry.id());
            for (var dependency : entry.dependencies())
                consumers.computeIfAbsent(dependency, ignored -> new ArrayList<>()).add(entry.id());
        }
        if (required.isEmpty()) throw new IllegalArgumentException("Resource profile has no required path");
        var order = new ArrayList<Entry>(entries.size());
        while (!roots.isEmpty()) {
            ActionId entry = roots.removeFirst();
            order.add(entries.get(entry));
            for (ActionId consumer : consumers.getOrDefault(entry, List.of()))
                if (remaining.merge(consumer, -1, Integer::sum) == 0) roots.addLast(consumer);
        }
        if (order.size() != entries.size()) throw new IllegalArgumentException("Cyclic resource graph");
        for (Entry entry : order.reversed())
            if (required.contains(entry.id())) required.addAll(entry.dependencies());
        var preparation = order.stream()
                .filter(entry -> required.contains(entry.id())
                        && !(entry.artifact() instanceof OrdinaryPack || entry.artifact() instanceof AudioBank))
                .toList();
        // Each dependency comes before its consumer, so viewer state can be evaluated in a single array.
        var indices = new HashMap<ActionId, Integer>();
        var evaluation = new ArrayList<Step>(order.size());
        for (Entry entry : order) {
            var dependencies = new int[entry.dependencies().size()];
            for (int i = 0; i < dependencies.length; i++) dependencies[i] = indices.get(entry.dependencies().get(i));
            indices.put(entry.id(), evaluation.size());
            evaluation.add(new Step(entry, dependencies, required.contains(entry.id())));
        }
        return new ResourceProfilePlan(profile, List.copyOf(evaluation), preparation,
                bundles(order), bundles(preparation));
    }

    private static List<Bundle> bundles(List<Entry> entries) {
        return entries.stream().map(Entry::artifact).filter(Bundle.class::isInstance).map(Bundle.class::cast).toList();
    }
}
