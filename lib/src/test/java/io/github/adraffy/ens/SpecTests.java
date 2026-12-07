package io.github.adraffy.ens;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/** The decoded binary resources match data/spec.json (checks the compressor and the decoder). */
class SpecTests {

    static final ENSIP15 ENS = ENSNormalize.ENSIP15;
    static final JSONObject SPEC = new JSONObject(Tests.readUTF8("data/spec.json"));

    static int[] sorted(JSONArray a) {
        int[] v = new int[a.length()];
        for (int i = 0; i < v.length; i++) v[i] = a.getInt(i);
        Arrays.sort(v);
        return v;
    }

    static void assertSet(JSONArray expect, ReadOnlyIntSet actual) {
        Assertions.assertArrayEquals(sorted(expect), actual.toArray());
    }

    @Test void sets() {
        assertSet(SPEC.getJSONArray("escape"), ENS.shouldEscape);
        assertSet(SPEC.getJSONArray("ignored"), ENS.ignored);
        assertSet(SPEC.getJSONArray("cm"), ENS.combiningMarks);
        assertSet(SPEC.getJSONArray("nsm"), ENS.nonSpacingMarks);
        assertSet(SPEC.getJSONArray("nfc_check"), ENS.NFCCheck);
        Assertions.assertEquals(SPEC.getInt("nsm_max"), ENS.maxNonSpacingMarks);
    }

    @Test void fenced() {
        Map<Integer,String> expect = new HashMap<>();
        for (Object x: SPEC.getJSONArray("fenced")) {
            JSONArray pair = (JSONArray)x;
            expect.put(pair.getInt(0), pair.getString(1));
        }
        Assertions.assertEquals(expect, ENS.fenced);
    }

    @Test void mapped() {
        JSONArray mapped = SPEC.getJSONArray("mapped");
        Assertions.assertEquals(mapped.length(), ENS.mapped.size());
        for (Object x: mapped) {
            JSONArray pair = (JSONArray)x;
            JSONArray cps = pair.getJSONArray(1);
            int[] expect = new int[cps.length()];
            for (int i = 0; i < expect.length; i++) expect[i] = cps.getInt(i);
            Assertions.assertArrayEquals(expect, ENS.mapped.get(pair.getInt(0)).toArray());
        }
    }

    @Test void groups() {
        JSONArray groups = SPEC.getJSONArray("groups");
        Assertions.assertEquals(groups.length(), ENS.groups.size());
        for (int i = 0; i < groups.length(); i++) {
            JSONObject expect = groups.getJSONObject(i);
            Group g = ENS.groups.get(i);
            Assertions.assertEquals(i, g.index);
            Assertions.assertEquals(expect.getString("name"), g.name);
            Assertions.assertEquals(expect.optBoolean("restricted"), g.isRestricted(), g.name);
            Assertions.assertEquals(expect.has("cm"), g.CMWhitelisted, g.name);
            assertSet(expect.getJSONArray("primary"), g.primary);
            assertSet(expect.optJSONArray("secondary", new JSONArray()), g.secondary);
        }
    }

    @Test void emoji() {
        Set<List<Integer>> expect = new HashSet<>();
        for (Object x: SPEC.getJSONArray("emoji")) {
            List<Integer> v = new ArrayList<>();
            for (Object cp: (JSONArray)x) v.add((Integer)cp);
            expect.add(v);
        }
        Set<List<Integer>> actual = new HashSet<>();
        for (EmojiSequence e: ENS.emojis) {
            List<Integer> v = new ArrayList<>();
            e.beautified.stream().forEach(v::add);
            actual.add(v);
        }
        Assertions.assertEquals(SPEC.getJSONArray("emoji").length(), ENS.emojis.size());
        Assertions.assertEquals(expect, actual);
    }

    @Test void wholes() {
        JSONArray wholes = SPEC.getJSONArray("wholes");
        Assertions.assertEquals(wholes.length(), ENS.wholes.size());
        for (int i = 0; i < wholes.length(); i++) {
            JSONObject expect = wholes.getJSONObject(i);
            Whole w = ENS.wholes.get(i);
            assertSet(expect.getJSONArray("valid"), w.valid);
            assertSet(expect.getJSONArray("confused"), w.confused);
        }
    }

}
