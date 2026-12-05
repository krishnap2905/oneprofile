package io.oneprofile.similarity;

/**
 * String similarity measures, implemented from scratch.
 *
 * <ul>
 *   <li><b>Jaro-Winkler</b> rewards strings that share characters in roughly the same order, with a bonus
 *       for a common prefix. It is the standard choice for person names because typos rarely hit the
 *       first letters.</li>
 *   <li><b>Soundex</b> encodes how a surname sounds, so "Patel" and "Patell" share a code.</li>
 *   <li><b>Token similarity</b> compares multi-word strings such as street addresses word by word.</li>
 * </ul>
 */
public final class Similarity {

    private Similarity() {
    }

    public static double jaro(String a, String b) {
        if (a.isEmpty() && b.isEmpty()) return 1.0;
        if (a.isEmpty() || b.isEmpty()) return 0.0;
        if (a.equals(b)) return 1.0;

        int window = Math.max(0, Math.max(a.length(), b.length()) / 2 - 1);
        boolean[] aMatched = new boolean[a.length()];
        boolean[] bMatched = new boolean[b.length()];

        int matches = 0;
        for (int i = 0; i < a.length(); i++) {
            int from = Math.max(0, i - window);
            int to = Math.min(b.length() - 1, i + window);
            for (int j = from; j <= to; j++) {
                if (!bMatched[j] && a.charAt(i) == b.charAt(j)) {
                    aMatched[i] = bMatched[j] = true;
                    matches++;
                    break;
                }
            }
        }
        if (matches == 0) return 0.0;

        int transpositions = 0;
        int k = 0;
        for (int i = 0; i < a.length(); i++) {
            if (!aMatched[i]) continue;
            while (!bMatched[k]) k++;
            if (a.charAt(i) != b.charAt(k)) transpositions++;
            k++;
        }
        double m = matches;
        return (m / a.length() + m / b.length() + (m - transpositions / 2.0) / m) / 3.0;
    }

    public static double jaroWinkler(String a, String b) {
        double jaro = jaro(a, b);
        int prefix = 0;
        for (int i = 0; i < Math.min(4, Math.min(a.length(), b.length())); i++) {
            if (a.charAt(i) == b.charAt(i)) prefix++;
            else break;
        }
        return jaro + prefix * 0.1 * (1 - jaro);
    }

    /** American Soundex: first letter plus three digits, e.g. "Robert" and "Rupert" -> R163. */
    public static String soundex(String s) {
        if (s == null || s.isEmpty()) return "";
        String in = s.toUpperCase();
        StringBuilder out = new StringBuilder().append(in.charAt(0));
        char lastCode = code(in.charAt(0));
        for (int i = 1; i < in.length() && out.length() < 4; i++) {
            char c = in.charAt(i);
            char code = code(c);
            if (code != '0' && code != lastCode) out.append(code);
            if (c != 'H' && c != 'W') lastCode = code;
        }
        while (out.length() < 4) out.append('0');
        return out.toString();
    }

    private static char code(char c) {
        return switch (c) {
            case 'B', 'F', 'P', 'V' -> '1';
            case 'C', 'G', 'J', 'K', 'Q', 'S', 'X', 'Z' -> '2';
            case 'D', 'T' -> '3';
            case 'L' -> '4';
            case 'M', 'N' -> '5';
            case 'R' -> '6';
            default -> '0';
        };
    }

    /** Average of each token's best Jaro-Winkler match in the other string (symmetric). */
    public static double tokenSimilarity(String a, String b) {
        if (a.isEmpty() || b.isEmpty()) return 0.0;
        String[] ta = a.split(" ");
        String[] tb = b.split(" ");
        return (directional(ta, tb) + directional(tb, ta)) / 2.0;
    }

    private static double directional(String[] from, String[] to) {
        double total = 0;
        for (String x : from) {
            double best = 0;
            for (String y : to) best = Math.max(best, jaroWinkler(x, y));
            total += best;
        }
        return total / from.length;
    }
}
