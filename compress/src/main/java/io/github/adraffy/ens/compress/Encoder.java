package io.github.adraffy.ens.compress;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Turns structured data into a stream of unsigned symbols.
 * <p>
 * Must match {@code io.github.adraffy.ens.Decoder}.
 */
final class Encoder {

    private int[] symbols = new int[1024];
    private int count;

    int[] symbols() {
        return Arrays.copyOf(symbols, count);
    }

    void symbol(int x) {
        if (x < 0) throw new IllegalArgumentException("expected unsigned: " + x);
        if (count == symbols.length) symbols = Arrays.copyOf(symbols, count << 1);
        symbols[count++] = x;
    }

    /** length, then codepoints as deltas */
    void str(String s) {
        int[] cps = s.codePoints().toArray();
        symbol(cps.length);
        unsortedDeltas(cps);
    }

    /** strictly ascending values: singles, then runs as (start, length) */
    void unique(int[] v) {
        requireStrictlyAscending(v);
        List<Integer> singles = new ArrayList<>();
        List<Integer> starts = new ArrayList<>();
        List<Integer> lengths = new ArrayList<>();
        for (int i = 0, n = v.length; i < n; ) {
            int j = i + 1;
            while (j < n && v[j] == v[j - 1] + 1) j++;
            if (j - i == 1) {
                singles.add(v[i]);
            } else {
                starts.add(v[i]);
                lengths.add(j - i);
            }
            i = j;
        }
        symbol(singles.size());
        sortedAscending(toArray(singles));
        symbol(starts.size());
        sortedAscending(toArray(starts));
        unsortedDeltas(toArray(lengths));
    }

    /** strictly ascending values as gaps (no length) */
    void sortedAscending(int[] v) {
        for (int i = 0, prev = -1; i < v.length; prev = v[i++]) {
            symbol(v[i] - prev - 1);
        }
    }

    /** any values as zigzag deltas (no length) */
    void unsortedDeltas(int[] v) {
        for (int i = 0, prev = -1; i < v.length; prev = v[i++]) {
            symbol(fromSigned(v[i] - prev));
        }
    }

    /** a set of unique sequences as a prefix tree */
    void tree(List<int[]> seqs) {
        tree(seqs, 0);
    }

    private void tree(List<int[]> seqs, int depth) {
        List<Integer> leaves = new ArrayList<>();
        TreeMap<Integer, List<int[]>> buckets = new TreeMap<>();
        for (int[] v : seqs) {
            int key = v[depth];
            if (depth == v.length - 1) {
                leaves.add(key);
            } else {
                buckets.computeIfAbsent(key, k -> new ArrayList<>()).add(v);
            }
        }
        int[] sorted = toArray(leaves);
        Arrays.sort(sorted);
        symbol(sorted.length);
        sortedAscending(sorted);
        symbol(buckets.size());
        sortedAscending(toArray(new ArrayList<>(buckets.keySet())));
        for (Map.Entry<Integer, List<int[]>> e : buckets.entrySet()) {
            tree(e.getValue(), depth + 1);
        }
    }

    static int fromSigned(int i) {
        return i < 0 ? ~(i << 1) : (i << 1);
    }

    static int[] toArray(List<Integer> list) {
        int[] v = new int[list.size()];
        for (int i = 0; i < v.length; i++) v[i] = list.get(i);
        return v;
    }

    static void requireStrictlyAscending(int[] v) {
        for (int i = 1; i < v.length; i++) {
            if (v[i] <= v[i - 1]) throw new IllegalArgumentException("expected strictly ascending at " + i);
        }
    }

}
