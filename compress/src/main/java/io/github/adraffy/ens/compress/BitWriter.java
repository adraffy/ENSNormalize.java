package io.github.adraffy.ens.compress;

import java.io.ByteArrayOutputStream;

/** Writes bits LSB-first into bytes. */
final class BitWriter {

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private int value;
    private int width;

    void bit(boolean x) {
        if (x) value |= 1 << width;
        if (++width == 8) {
            out.write(value);
            value = width = 0;
        }
    }

    void repeat(int n, boolean x) {
        while (n-- > 0) bit(x);
    }

    void unary(int n) {
        repeat(n, true);
        bit(false);
    }

    /** {@code w} bits of {@code x}, most significant first */
    void binary(int x, int w) {
        for (int b = 1 << (w - 1); b > 0; b >>>= 1) bit((x & b) != 0);
    }

    /** pads with zero bits to {@code align} bytes */
    byte[] toBytes(int align) {
        while (width > 0) bit(false);
        while (out.size() % align != 0) out.write(0);
        return out.toByteArray();
    }

}
