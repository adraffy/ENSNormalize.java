package io.github.adraffy.ens.compress;

/** Reads bits LSB-first from bytes (inverse of {@link BitWriter}). */
final class BitReader {

    private final byte[] bytes;
    private int pos;
    private int value;
    private int width;

    BitReader(byte[] bytes) {
        this.bytes = bytes;
    }

    boolean bit() {
        if (width == 0) {
            value = bytes[pos++] & 0xFF;
            width = 8;
        }
        boolean x = (value & 1) != 0;
        value >>= 1;
        width--;
        return x;
    }

    int unary() {
        int n = 0;
        while (bit()) n++;
        return n;
    }

    int binary(int w) {
        int x = 0;
        while (w-- > 0) {
            if (bit()) x |= 1 << w;
        }
        return x;
    }

}
