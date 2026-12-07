package io.github.adraffy.ens.compress;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Compresses {@code spec.json} and {@code nf.json} from
 * <a href="https://github.com/adraffy/ens-normalize-derive">ens-normalize-derive</a>
 * into the binary resources read by {@code io.github.adraffy.ens.ENSNormalize}.
 * <p>
 * Usage: {@code Compress <spec.json> <nf.json> <output-dir>}
 * <p>
 * The symbol layout must match {@code ENSIP15(NF, Decoder)} and {@code NF(Decoder)}.
 * Every encoding is decoded again and compared before it is written.
 */
public final class Compress {

    // group flags
    static final int FLAG_RESTRICTED = 1;
    static final int FLAG_CM_WHITELIST = 2;

    public static void main(String[] args) throws IOException {
        if (args.length != 3) {
            System.err.println("usage: Compress <spec.json> <nf.json> <output-dir>");
            System.exit(2);
        }
        byte[] specBytes = Files.readAllBytes(Paths.get(args[0]));
        byte[] nfBytes = Files.readAllBytes(Paths.get(args[1]));
        Path outDir = Paths.get(args[2]);
        JSONObject spec = new JSONObject(new String(specBytes, StandardCharsets.UTF_8));
        JSONObject nf = new JSONObject(new String(nfBytes, StandardCharsets.UTF_8));
        System.out.printf("Unicode: %s%n", spec.getString("unicode"));
        System.out.printf("   CLDR: %s%n", spec.getString("cldr"));
        System.out.printf("Created: %s%n", spec.getString("created"));
        System.out.printf("   Spec: %s%n", sha256(specBytes));
        System.out.printf("     NF: %s%n", sha256(nfBytes));
        Files.createDirectories(outDir);
        write(outDir.resolve("nf.bin"), "NF", encodeNF(nf));
        write(outDir.resolve("spec.bin"), "Spec", encodeSpec(spec));
    }

    static void write(Path path, String label, int[] symbols) throws IOException {
        Magic magic = Magic.optimize(symbols);
        byte[] bytes = magic.encode(symbols);
        if (!Arrays.equals(symbols, Magic.decode(bytes, symbols.length))) {
            throw new IllegalStateException(label + ": decode mismatch");
        }
        Files.write(path, bytes);
        System.out.printf("%7s: %d bytes (%d symbols) using %s%n", label, bytes.length, symbols.length, Arrays.toString(magic.widths));
    }

    static int[] encodeNF(JSONObject nf) {
        Encoder enc = new Encoder();
        enc.str(nf.getString("unicode").split(" ")[0]);
        enc.unique(sortedSet(nf.getJSONArray("exclusions")));
        enc.unique(sortedSet(nf.getJSONArray("qc")));

        // decomp: [cp, [a]] or [cp, [a, b]]
        List<int[]> decomp1 = new ArrayList<>();
        List<int[]> decomp2 = new ArrayList<>();
        for (Object x : nf.getJSONArray("decomp")) {
            JSONArray pair = (JSONArray) x;
            int[] v = ints(pair.getJSONArray(1));
            int[] row = new int[v.length + 1];
            row[0] = pair.getInt(0);
            System.arraycopy(v, 0, row, 1, v.length);
            switch (v.length) {
                case 1: decomp1.add(row); break;
                case 2: decomp2.add(row); break;
                default: throw new IllegalArgumentException("unexpected decomposition length: " + v.length);
            }
        }
        decomp1.sort((a, b) -> Integer.compare(a[0], b[0]));
        decomp2.sort((a, b) -> Integer.compare(a[0], b[0]));
        enc.unique(column(decomp1, 0));
        enc.unsortedDeltas(column(decomp1, 1));
        enc.unique(column(decomp2, 0));
        enc.unsortedDeltas(column(decomp2, 1));
        enc.unsortedDeltas(column(decomp2, 2));

        // ranks: ordered list of sets
        for (Object x : nf.getJSONArray("ranks")) {
            int[] v = sortedSet((JSONArray) x);
            if (v.length == 0) throw new IllegalArgumentException("empty rank");
            enc.unique(v);
        }
        enc.unique(new int[0]);
        return enc.symbols();
    }

    static int[] encodeSpec(JSONObject spec) {
        Encoder enc = new Encoder();
        enc.unique(sortedSet(spec.getJSONArray("escape")));
        enc.unique(sortedSet(spec.getJSONArray("ignored")));
        enc.unique(sortedSet(spec.getJSONArray("cm")));
        enc.symbol(spec.getInt("nsm_max"));
        enc.unique(sortedSet(spec.getJSONArray("nsm")));
        enc.unique(sortedSet(spec.getJSONArray("nfc_check")));

        // fenced: [cp, name]
        List<int[]> fenced = new ArrayList<>();
        Map<Integer, String> fencedNames = new LinkedHashMap<>();
        for (Object x : spec.getJSONArray("fenced")) {
            JSONArray pair = (JSONArray) x;
            fencedNames.put(pair.getInt(0), pair.getString(1));
            fenced.add(new int[]{pair.getInt(0)});
        }
        fenced.sort((a, b) -> Integer.compare(a[0], b[0]));
        int[] fencedCps = column(fenced, 0);
        enc.symbol(fencedCps.length);
        enc.sortedAscending(fencedCps);
        for (int cp : fencedCps) enc.str(fencedNames.get(cp));

        // mapped: [cp, [cps...]], bucketed by mapping length, columns as deltas
        Map<Integer, List<int[]>> byWidth = new LinkedHashMap<>();
        for (Object x : spec.getJSONArray("mapped")) {
            JSONArray pair = (JSONArray) x;
            int[] v = ints(pair.getJSONArray(1));
            if (v.length == 0) throw new IllegalArgumentException("empty mapping");
            int[] row = new int[v.length + 1];
            row[0] = pair.getInt(0);
            System.arraycopy(v, 0, row, 1, v.length);
            byWidth.computeIfAbsent(v.length, k -> new ArrayList<>()).add(row);
        }
        for (Map.Entry<Integer, List<int[]>> e : byWidth.entrySet()) {
            List<int[]> rows = e.getValue();
            rows.sort((a, b) -> Integer.compare(a[0], b[0]));
            int w = e.getKey();
            enc.symbol(w);
            enc.unique(column(rows, 0));
            for (int j = 1; j <= w; j++) enc.unsortedDeltas(column(rows, j));
        }
        enc.symbol(0);

        // groups: in priority order
        for (Object x : spec.getJSONArray("groups")) {
            JSONObject g = (JSONObject) x;
            String name = g.getString("name");
            if (name.isEmpty()) throw new IllegalArgumentException("empty group name");
            enc.str(name);
            enc.symbol((g.optBoolean("restricted") ? FLAG_RESTRICTED : 0) | (g.has("cm") ? FLAG_CM_WHITELIST : 0));
            enc.unique(sortedSet(g.getJSONArray("primary")));
            enc.unique(sortedSet(g.optJSONArray("secondary", new JSONArray())));
        }
        enc.str("");

        // emoji: fully-qualified sequences
        List<int[]> emoji = new ArrayList<>();
        for (Object x : spec.getJSONArray("emoji")) emoji.add(ints((JSONArray) x));
        enc.tree(emoji);

        // wholes: confused (non-empty) then valid
        for (Object x : spec.getJSONArray("wholes")) {
            JSONObject w = (JSONObject) x;
            int[] confused = sortedSet(w.getJSONArray("confused"));
            if (confused.length == 0) throw new IllegalArgumentException("whole without confused");
            enc.unique(confused);
            enc.unique(sortedSet(w.getJSONArray("valid")));
        }
        enc.unique(new int[0]);
        return enc.symbols();
    }

    static int[] ints(JSONArray a) {
        int[] v = new int[a.length()];
        for (int i = 0; i < v.length; i++) v[i] = a.getInt(i);
        return v;
    }

    static int[] sortedSet(JSONArray a) {
        int[] v = ints(a);
        Arrays.sort(v);
        Encoder.requireStrictlyAscending(v); // no duplicates
        return v;
    }

    static int[] column(List<int[]> rows, int j) {
        int[] v = new int[rows.size()];
        for (int i = 0; i < v.length; i++) v[i] = rows.get(i)[j];
        return v;
    }

    static String sha256(byte[] v) {
        try {
            StringBuilder sb = new StringBuilder(64);
            for (byte b : MessageDigest.getInstance("SHA-256").digest(v)) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (NoSuchAlgorithmException err) {
            throw new IllegalStateException(err);
        }
    }

}
