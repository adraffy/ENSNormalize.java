package io.github.adraffy.ens;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Map.Entry;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assertions;

class Tests {

    static final ENSIP15 ENS = ENSNormalize.ENSIP15;

    @Test void codepointCoding() {
        StringBuilder sb = new StringBuilder();
        for (int cp = 0; cp < 0x110000; cp++) {
            sb.setLength(0);
            StringUtils.appendCodepoint(sb, cp);
            StringUtils.appendCodepoint(sb, cp);
            int[] cps = StringUtils.explode(sb.toString());
            if (cps.length != 2 || cps[0] != cp || cps[1] != cp) {
                Assertions.fail(String.format("Expect[%s] vs Got[%s]", StringUtils.toHex(cp), StringUtils.toHexSequence(cps)));
            }
        }
    }

    @Test void readme() {

        Assertions.assertEquals("raffy🚴‍♂.eth", ENS.normalize("RaFFY🚴‍♂️.eTh"));
        Assertions.assertEquals("1️⃣2️⃣.eth", ENS.beautify("1⃣2⃣.eth"));

        List<Label> labels = ENS.split("💩Raffy.eth_");
        Assertions.assertEquals(2, labels.size());
        Assertions.assertArrayEquals(new int[]{ 128169, 82, 97, 102, 102, 121 }, labels.get(0).input);
        Assertions.assertEquals(2, labels.get(0).tokens.size());
        Assertions.assertNotNull(labels.get(0).tokens.get(0).emoji);
        Assertions.assertArrayEquals(new int[]{ 128169, 114, 97, 102, 102, 121 }, labels.get(0).normalized);
        Assertions.assertEquals("Latin", labels.get(0).group.name);
        Assertions.assertArrayEquals(new int[]{ 101, 116, 104, 95 }, labels.get(1).tokens.get(0).cps);
        Assertions.assertNotNull(labels.get(1).error);

        Assertions.assertThrows(InvalidLabelException.class, () -> ENS.normalize("AB--"));
        Assertions.assertEquals("ab--", ENS.normalizeFragment("AB--"));
        Assertions.assertThrows(InvalidLabelException.class, () -> ENS.normalize("..̀"));
        Assertions.assertEquals("..̀", ENS.normalizeFragment("..̀"));
        Assertions.assertThrows(InvalidLabelException.class, () -> ENS.normalize("οо"));
        Assertions.assertEquals("οо", ENS.normalizeFragment("οо"));

        Assertions.assertEquals("\"◌̃‎\" {303}", ENS.safeCodepoint(0x303));
        Assertions.assertEquals("{FE0F}", ENS.safeCodepoint(0xFE0F));
        Assertions.assertEquals("◌̃{FE0F}‎", ENS.safeImplode(0x303, 0xFE0F));

        Assertions.assertTrue(ENS.shouldEscape.contains(0x202E));
        Assertions.assertTrue(ENS.combiningMarks.contains(0x20E3));

        Assertions.assertEquals("è", ENSNormalize.NF.NFC("è"));
        Assertions.assertEquals("è", ENSNormalize.NF.NFD("è"));

        Assertions.assertArrayEquals(new int[]{ 0xE8 }, ENSNormalize.NF.NFC(0x65, 0x300));
        Assertions.assertArrayEquals(new int[]{ 0x65, 0x300 }, ENSNormalize.NF.NFD(0xE8));
    }

    @Test void commonGroup() {
        // Unicode 18: Common is the first group and names labels without letters
        Assertions.assertEquals("Common", ENS.groups.get(0).name);
        Assertions.assertTrue(ENS.groups.get(0).CMWhitelisted);
        Assertions.assertEquals("Common", ENS.split("€100").get(0).group.name);
        Assertions.assertEquals("Common", ENS.split("💎€").get(0).group.name);
        Assertions.assertEquals("Latin", ENS.split("€a").get(0).group.name);
        Assertions.assertEquals("ASCII", ENS.split("100").get(0).group.name);
        Assertions.assertEquals("Emoji", ENS.split("💎").get(0).group.name);
        IllegalMixtureException e = (IllegalMixtureException)assertError("$٠٠", ENSIP15.ILLEGAL_MIXTURE);
        Assertions.assertEquals("Common", e.group.name);
        Assertions.assertEquals("Arabic", e.other.name);
    }

    @Test void combiningMarkBase() {
        // Unicode 18: in a group without a CM whitelist, a mark must follow a primary character
        CombiningMarkException e = (CombiningMarkException)assertError("ب-ًب", ENSIP15.CM_INVALID_BASE);
        Assertions.assertEquals(0x64B, e.cp);
        Assertions.assertEquals('-', e.base);
        Assertions.assertEquals("Arabic", e.group.name);
        Assertions.assertEquals("non-Arabic \"-‎ + ◌ً‎\"", e.reason);
        assertError("א₪ּ", ENSIP15.CM_INVALID_BASE); // Hebrew mark on ₪
        assertError("ก฿ั", ENSIP15.CM_INVALID_BASE); // Thai mark on ฿
        // marks on primary characters are still fine
        Assertions.assertEquals("بً-ب", ENS.normalize("بً-ب"));
        Assertions.assertEquals("กั฿", ENS.normalize("กั฿"));
    }

    @Test void unsupportedCombiningMark() {
        // Unicode 18: name the mark's base instead of an unrelated group
        CombiningMarkException e = (CombiningMarkException)assertError("x̂", ENSIP15.CM_UNSUPPORTED);
        Assertions.assertEquals(0x302, e.cp);
        Assertions.assertEquals('x', e.base);
        Assertions.assertEquals("Latin", e.group.name);
        Assertions.assertEquals("\"x‎ + ◌̂‎\"", e.reason);
        e = (CombiningMarkException)assertError("İzmir", ENSIP15.CM_UNSUPPORTED); // İ => i + U+0307
        Assertions.assertEquals('i', e.base);
        Assertions.assertEquals(0x307, e.cp);
        // the base is found when the group was already settled
        e = (CombiningMarkException)assertError("abً", ENSIP15.CM_UNSUPPORTED);
        Assertions.assertEquals('b', e.base);
        // earlier marks on the same base are skipped
        e = (CombiningMarkException)assertError("ã̃", ENSIP15.CM_UNSUPPORTED); // ã + U+0303
        Assertions.assertEquals(0xE3, e.base);
    }

    @Test void wholes() {
        Assertions.assertFalse(ENS.wholes.isEmpty());
        // the other group is the first in the reference order
        ConfusableException e = (ConfusableException)assertError("ⲕ", ENSIP15.WHOLE_CONFUSABLE); // ⲕ
        Assertions.assertEquals("Restricted[Copt]", e.group.toString());
        Assertions.assertEquals("Greek", e.other.toString());
    }

    static NormException assertError(String name, String kind) {
        InvalidLabelException e = Assertions.assertThrows(InvalidLabelException.class, () -> ENS.normalize(name));
        Assertions.assertEquals(kind, e.getError().kind, e.getMessage());
        return e.getError();
    }

    @Test void NFTests() {
        int errors = 0;
        for (Entry<String,Object> section: new JSONObject(readUTF8("data/nf-tests.json")).toMap().entrySet()) {
            for (Object test: (List<?>)section.getValue()) {
                List<?> list = (List<?>)test;
                String input = (String)list.get(0);
                String nfd0 = (String)list.get(1);
                String nfc0 = (String)list.get(2);
                String nfd = ENSNormalize.NF.NFD(input);
                String nfc = ENSNormalize.NF.NFC(input);
                if (!nfd.equals(nfd0)) {
                    errors++;
                    System.out.println(String.format("Wrong NFD: Expect[%s] Got[%s]", StringUtils.toHexSequence(nfd0), StringUtils.toHexSequence(nfd)));
                }
                if (!nfc.equals(nfc0)) {
                    errors++;
                    System.out.println(String.format("Wrong NFC: Expect[%s] Got[%s]", StringUtils.toHexSequence(nfc0), StringUtils.toHexSequence(nfc)));
                }
            }
        }
        Assertions.assertEquals(0, errors);
    }

    @Test void dataVersion() {
        // tests.json was made from this spec.json and nf.json
        JSONObject version = new JSONArray(readUTF8("data/tests.json")).getJSONObject(0);
        Assertions.assertEquals("version", version.getString("name"));
        Assertions.assertEquals(version.getString("spec_hash"), sha256(readFile("data/spec.json")));
        Assertions.assertEquals(version.getString("nf_hash"), sha256(readFile("data/nf.json")));
        Assertions.assertEquals(version.getString("unicode").split(" ")[0], ENSNormalize.NF.unicodeVersion);
    }

    @Test void validationTests() {
        int errors = 0;
        JSONArray tests = new JSONArray(readUTF8("data/tests.json"));
        for (int i = 1; i < tests.length(); i++) { // skip version
            JSONObject obj = tests.getJSONObject(i);
            String name = obj.getString("name");
            String norm0 = obj.optString("norm", name);
            boolean shouldError = obj.optBoolean("error", false);
            try {
                String norm = ENS.normalize(name);
                if (shouldError) {
                    errors++;
                    System.out.println(String.format("Expected Error: [%s] Got[%s]", StringUtils.toHexSequence(name), StringUtils.toHexSequence(norm)));
                } else if (!norm.equals(norm0)) {
                    errors++;
                    System.out.println(String.format("Wrong Norm: [%s] Expect[%s] Got[%s]", StringUtils.toHexSequence(name), StringUtils.toHexSequence(norm0), StringUtils.toHexSequence(norm)));
                }
            } catch (InvalidLabelException err) {
                if (!shouldError) {
                    errors++;
                    System.out.println(String.format("Unexpected Error: [%s] Expect[%s] %s", StringUtils.toHexSequence(name), StringUtils.toHexSequence(norm0), err.getMessage()));
                }
            }
        }
        Assertions.assertEquals(0, errors);
    }

    static byte[] readFile(String path) {
        try {
            return Files.readAllBytes(Paths.get(path));
        } catch (IOException err) {
            throw new UncheckedIOException(err);
        }
    }

    static String readUTF8(String path) {
        return new String(readFile(path), StandardCharsets.UTF_8);
    }

    static String sha256(byte[] v) {
        try {
            StringBuilder sb = new StringBuilder(64);
            for (byte b: MessageDigest.getInstance("SHA-256").digest(v)) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (NoSuchAlgorithmException err) {
            throw new IllegalStateException(err);
        }
    }

}
