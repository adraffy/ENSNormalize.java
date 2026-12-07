package io.github.adraffy.ens.compress;

import java.util.Arrays;

/**
 * Variable-length code for unsigned integers.
 * <p>
 * A code is a list of strictly increasing bit widths {@code w[0] < w[1] < ...}.
 * Bucket {@code i} holds the next {@code 2^w[i]} values: it is written as {@code i} one-bits,
 * a zero-bit (omitted for the last bucket), then {@code w[i]} bits of offset.
 * The widths are stored up front as unary deltas, terminated by {@code 0}.
 * <p>
 * Must match {@code io.github.adraffy.ens.Decoder}.
 */
final class Magic {

    static final int MAX_WIDTH = 24;

    final int[] widths;

    Magic(int... widths) {
        if (widths.length == 0) throw new IllegalArgumentException("expected widths");
        for (int i = 0, prev = 0; i < widths.length; prev = widths[i++]) {
            if (widths[i] <= prev || widths[i] > MAX_WIDTH) {
                throw new IllegalArgumentException("invalid widths: " + Arrays.toString(widths));
            }
        }
        this.widths = widths.clone();
    }

    /** largest encodable value */
    long max() {
        long n = 0;
        for (int w : widths) n += 1L << w;
        return n - 1;
    }

    void write(BitWriter out, int x) {
        if (x < 0) throw new IllegalArgumentException("expected unsigned: " + x);
        for (int i = 0, last = widths.length - 1; i <= last; i++) {
            int n = 1 << widths[i];
            if (x < n) {
                out.repeat(i, true);
                if (i < last) out.bit(false);
                out.binary(x, widths[i]);
                return;
            }
            x -= n;
        }
        throw new IllegalArgumentException("too big for " + Arrays.toString(widths));
    }

    byte[] encode(int[] symbols) {
        BitWriter out = new BitWriter();
        for (int i = 0, prev = 0; i < widths.length; prev = widths[i++]) {
            out.unary(widths[i] - prev);
        }
        out.unary(0);
        for (int x : symbols) write(out, x);
        return out.toBytes(4); // decoder reads 32-bit words
    }

    static int[] decode(byte[] bytes, int count) {
        BitReader r = new BitReader(bytes);
        int[] widths = new int[MAX_WIDTH];
        int n = 0;
        for (int w = 0, dw; (dw = r.unary()) > 0; ) widths[n++] = w += dw;
        widths = Arrays.copyOf(widths, n);
        int[] v = new int[count];
        for (int k = 0; k < count; k++) {
            int i = 0, a = 0;
            while (i < n - 1 && r.bit()) a += 1 << widths[i++];
            v[k] = a + r.binary(widths[i]);
        }
        return v;
    }

    /**
     * Finds the widths that encode {@code symbols} in the fewest bits.
     * Exhaustive branch-and-bound over the bucket layout (fast: the cost of a
     * bucket only depends on how many symbols fall into it).
     */
    static Magic optimize(int[] symbols) {
        return new Optimizer(symbols).solve();
    }

    private static final class Optimizer {

        final int[] values; // distinct symbols, ascending
        final long[] below; // below[i] = # of symbols < values[i]
        final long total;
        final int max;
        final int[] path = new int[MAX_WIDTH];
        int[] best;
        long bestCost = Long.MAX_VALUE;

        Optimizer(int[] symbols) {
            int[] sorted = symbols.clone();
            Arrays.sort(sorted);
            int[] values = new int[sorted.length];
            long[] below = new long[sorted.length + 1];
            int n = 0;
            for (int i = 0; i < sorted.length; i++) {
                if (i == 0 || sorted[i] != sorted[i - 1]) {
                    values[n] = sorted[i];
                    below[n++] = i;
                }
            }
            this.values = Arrays.copyOf(values, n);
            this.below = Arrays.copyOf(below, n + 1);
            this.below[n] = sorted.length;
            this.total = sorted.length;
            this.max = n == 0 ? 0 : sorted[sorted.length - 1];
        }

        /** # of symbols less than x */
        long countBelow(long x) {
            if (x > max) return total;
            int i = Arrays.binarySearch(values, (int) x);
            return below[i < 0 ? ~i : i];
        }

        Magic solve() {
            search(0, 0, 0, 0L);
            return new Magic(Arrays.copyOf(best, bestCost == Long.MAX_VALUE ? 0 : best.length));
        }

        /**
         * @param depth number of buckets chosen
         * @param prev  width of the previous bucket
         * @param start first value of the next bucket
         * @param cost  bits for the symbols below {@code start} (and the header)
         */
        void search(int depth, int prev, long start, long cost) {
            long rest = total - countBelow(start);
            // the next bucket costs at least: depth prefix bits + (prev + 1) data bits
            if (cost + rest * (depth + prev + 1) >= bestCost) return;
            for (int w = prev + 1; w <= MAX_WIDTH; w++) {
                long end = start + (1L << w);
                long header = w - prev + 1;
                if (end > max) {
                    // last bucket: no terminator bit (+1 for the header's 0)
                    long c = cost + header + 1 + rest * (depth + w);
                    if (c < bestCost) {
                        bestCost = c;
                        path[depth] = w;
                        best = Arrays.copyOf(path, depth + 1);
                    }
                    return; // wider last buckets only cost more
                }
                if (depth + 1 < MAX_WIDTH) {
                    path[depth] = w;
                    long inside = countBelow(end) - (total - rest);
                    search(depth + 1, w, end, cost + header + inside * (depth + 1 + w));
                }
            }
        }

    }

}
