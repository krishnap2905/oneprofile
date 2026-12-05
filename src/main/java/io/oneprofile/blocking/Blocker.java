package io.oneprofile.blocking;

import io.oneprofile.model.NormalizedRecord;
import io.oneprofile.similarity.Similarity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Blocking: only compare records that share at least one cheap "blocking key".
 *
 * <p>Comparing every record with every other is O(n²): 10,000 records means ~50 million pairs. Real
 * duplicates almost always share something exact (email, phone) or nearly exact (how the surname sounds),
 * so grouping by those keys keeps almost all true matches while skipping over 99% of the work.
 * Keys are designed to overlap, so a duplicate missed by one key is usually caught by another.
 */
public final class Blocker {

    /** Blocks bigger than this are too generic to be useful (e.g. a shared office phone). */
    public static final int MAX_BLOCK_SIZE = 250;

    private Blocker() {
    }

    public static Set<String> keys(NormalizedRecord r) {
        Set<String> keys = new LinkedHashSet<>();
        if (!r.email().isEmpty()) keys.add("email:" + r.email());
        if (!r.phone().isEmpty()) keys.add("phone:" + r.phone());
        if (!r.last().isEmpty() && !r.first().isEmpty()) {
            keys.add("name:" + Similarity.soundex(r.last()) + ":" + r.first().charAt(0));
            // catches records where first and last name were entered the wrong way round
            keys.add("name:" + Similarity.soundex(r.first()) + ":" + r.last().charAt(0));
        }
        if (!r.zip().isEmpty() && !r.street().isEmpty()) {
            String houseNumber = r.street().split(" ")[0];
            keys.add("addr:" + r.zip() + ":" + houseNumber);
        }
        return keys;
    }

    /** Builds an inverted index from key to records. */
    public static Map<String, List<NormalizedRecord>> index(List<NormalizedRecord> records) {
        Map<String, List<NormalizedRecord>> blocks = new HashMap<>();
        for (NormalizedRecord r : records) {
            for (String key : keys(r)) blocks.computeIfAbsent(key, k -> new ArrayList<>()).add(r);
        }
        return blocks;
    }

    /** All distinct candidate pairs (each pair once, ordered by record id). */
    public static List<NormalizedRecord[]> candidatePairs(Map<String, List<NormalizedRecord>> blocks) {
        Set<String> seen = new HashSet<>();
        List<NormalizedRecord[]> pairs = new ArrayList<>();
        for (List<NormalizedRecord> block : blocks.values()) {
            if (block.size() < 2 || block.size() > MAX_BLOCK_SIZE) continue;
            for (int i = 0; i < block.size(); i++) {
                for (int j = i + 1; j < block.size(); j++) {
                    NormalizedRecord a = block.get(i);
                    NormalizedRecord b = block.get(j);
                    if (a.id().compareTo(b.id()) > 0) {
                        NormalizedRecord t = a;
                        a = b;
                        b = t;
                    }
                    if (seen.add(a.id() + "|" + b.id())) pairs.add(new NormalizedRecord[] {a, b});
                }
            }
        }
        return pairs;
    }
}
