package dev.halo3mc.motion;

import java.util.HashMap;
import java.util.Map;

/** The bones a pose is made of: names, parents and the pose the models were built in. */
public final class HaloSkeleton {
    public final String[] names;
    public final int[] parents;
    /** Bones with every parent before its children. */
    final int[] order;
    final float[] bindTurn;
    final float[] bindMove;
    private final Map<String, Integer> index = new HashMap<>();
    private final Map<HaloMotions, int[]> maps = new java.util.concurrent.ConcurrentHashMap<>();

    private HaloSkeleton(String[] names, int[] parents, float[] bindTurn, float[] bindMove) {
        this.names = names;
        this.parents = parents;
        this.bindTurn = bindTurn;
        this.bindMove = bindMove;
        for (int i = 0; i < names.length; i++) {
            index.putIfAbsent(names[i], i);
        }
        order = new int[names.length];
        boolean[] done = new boolean[names.length];
        int count = 0;
        while (count < order.length) {
            int before = count;
            for (int i = 0; i < names.length; i++) {
                if (!done[i] && (parents[i] < 0 || done[parents[i]])) {
                    order[count++] = i;
                    done[i] = true;
                }
            }
            if (before == count) {
                throw new IllegalArgumentException("bones hang off each other in a circle");
            }
        }
    }

    /** Every parent before its children. */
    public int[] order() {
        return order;
    }

    /** A model's own bones. */
    public static HaloSkeleton of(HaloBones model) {
        int n = model.nodes.length;
        String[] names = new String[n];
        int[] parents = new int[n];
        float[] turn = new float[n * 4];
        float[] move = new float[n * 3];
        for (int i = 0; i < n; i++) {
            names[i] = model.nodes[i].name();
            parents[i] = model.nodes[i].parent();
            put(model.nodes[i], i, turn, move);
        }
        return new HaloSkeleton(names, parents, turn, move);
    }

    /** The bones of a graph that moves several models at once: first-person arms with a weapon in them. */
    public static HaloSkeleton of(HaloMotions graph, HaloBones... models) {
        int n = graph.nodeNames.length;
        float[] turn = new float[n * 4];
        float[] move = new float[n * 3];
        for (int i = 0; i < n; i++) {
            turn[i * 4 + 3] = 1.0f;
        }
        HaloSkeleton out = new HaloSkeleton(graph.nodeNames.clone(), graph.nodeParents.clone(), turn, move);
        for (HaloBones model : models) {
            for (HaloBones.Node node : model.nodes) {
                int at = out.bone(node.name());
                if (at >= 0) {
                    put(node, at, turn, move);
                }
            }
        }
        return out;
    }

    private static void put(HaloBones.Node node, int at, float[] turn, float[] move) {
        turn[at * 4] = node.rotation().x;
        turn[at * 4 + 1] = node.rotation().y;
        turn[at * 4 + 2] = node.rotation().z;
        turn[at * 4 + 3] = node.rotation().w;
        move[at * 3] = node.translation().x;
        move[at * 3 + 1] = node.translation().y;
        move[at * 3 + 2] = node.translation().z;
    }

    public int size() {
        return names.length;
    }

    /** A bone's number, or -1. */
    public int bone(String name) {
        return index.getOrDefault(name, -1);
    }

    /** For each node of a graph, the bone it moves here (-1 when this skeleton lacks it). */
    int[] map(HaloMotions graph) {
        return maps.computeIfAbsent(graph, g -> {
            int[] map = new int[g.nodeNames.length];
            for (int i = 0; i < map.length; i++) {
                map[i] = bone(g.nodeNames[i]);
            }
            return map;
        });
    }
}
