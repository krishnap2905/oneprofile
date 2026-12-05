package io.oneprofile.cluster;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Disjoint-set (union-find) with path compression and union by size.
 *
 * <p>Turns pairwise matches into groups: if A matches B and B matches C, all three end up in one
 * cluster, even though A and C were never compared. Both operations run in near-constant
 * amortised time (inverse Ackermann).
 */
public final class UnionFind {

    private final Map<String, String> parent = new HashMap<>();
    private final Map<String, Integer> size = new HashMap<>();

    public void add(String x) {
        parent.putIfAbsent(x, x);
        size.putIfAbsent(x, 1);
    }

    public String find(String x) {
        add(x);
        String root = x;
        while (!parent.get(root).equals(root)) root = parent.get(root);
        // path compression: point every node on the path straight at the root
        while (!parent.get(x).equals(root)) {
            String next = parent.get(x);
            parent.put(x, root);
            x = next;
        }
        return root;
    }

    /** Returns true if the two elements were in different sets. */
    public boolean union(String a, String b) {
        String ra = find(a);
        String rb = find(b);
        if (ra.equals(rb)) return false;
        if (size.get(ra) < size.get(rb)) {
            String t = ra;
            ra = rb;
            rb = t;
        }
        parent.put(rb, ra);
        size.put(ra, size.get(ra) + size.get(rb));
        return true;
    }

    /** Detaches one element into its own singleton set (used by "unmerge"). */
    public void isolate(String x, Iterable<String> all) {
        String root = find(x);
        List<String> members = new ArrayList<>();
        for (String y : all) if (find(y).equals(root)) members.add(y);
        for (String y : members) {
            parent.put(y, y);
            size.put(y, 1);
        }
        String newRoot = null;
        for (String y : members) {
            if (y.equals(x)) continue;
            if (newRoot == null) newRoot = y;
            else union(newRoot, y);
        }
    }

    public Map<String, List<String>> groups() {
        Map<String, List<String>> out = new HashMap<>();
        for (String x : parent.keySet()) out.computeIfAbsent(find(x), k -> new ArrayList<>()).add(x);
        return out;
    }
}
