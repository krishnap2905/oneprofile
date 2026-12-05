package io.oneprofile.eval;

import io.oneprofile.blocking.Blocker;
import io.oneprofile.model.CustomerRecord;
import io.oneprofile.model.NormalizedRecord;
import io.oneprofile.normalize.Normalizer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Measures accuracy against the ground truth that only synthetic data has.
 *
 * <p>Uses pairwise metrics, the standard for entity resolution: every pair of records the engine put
 * together is a "predicted match"; every pair that really belongs to one person is a "true match".
 * Precision = how many merges were right; recall = how many real duplicates were found.
 */
public final class Evaluator {

    public record Report(int records, int trueCustomers, int predictedCustomers, long truePairs,
                         long predictedPairs, long correctPairs, double precision, double recall, double f1,
                         double blockingRecall) {
    }

    private Evaluator() {
    }

    public static Report evaluate(List<CustomerRecord> records, Map<String, String> predictedClusterOf) {
        Map<String, List<String>> truth = new HashMap<>();
        Map<String, List<String>> predicted = new HashMap<>();
        Map<String, String> personOf = new HashMap<>();
        for (CustomerRecord r : records) {
            truth.computeIfAbsent(r.truePersonId(), k -> new ArrayList<>()).add(r.recordId());
            predicted.computeIfAbsent(predictedClusterOf.get(r.recordId()), k -> new ArrayList<>()).add(r.recordId());
            personOf.put(r.recordId(), r.truePersonId());
        }

        long truePairs = truth.values().stream().mapToLong(g -> (long) g.size() * (g.size() - 1) / 2).sum();
        long predictedPairs = 0;
        long correct = 0;
        for (List<String> g : predicted.values()) {
            predictedPairs += (long) g.size() * (g.size() - 1) / 2;
            Map<String, Integer> perPerson = new HashMap<>();
            for (String id : g) perPerson.merge(personOf.get(id), 1, Integer::sum);
            for (int c : perPerson.values()) correct += (long) c * (c - 1) / 2;
        }
        double precision = predictedPairs == 0 ? 1.0 : (double) correct / predictedPairs;
        double recall = truePairs == 0 ? 1.0 : (double) correct / truePairs;
        double f1 = precision + recall == 0 ? 0 : 2 * precision * recall / (precision + recall);

        return new Report(records.size(), truth.size(), predicted.size(), truePairs, predictedPairs, correct,
                precision, recall, f1, blockingRecall(records, truePairs));
    }

    /** Share of true duplicate pairs that blocking puts in at least one shared block (the ceiling on recall). */
    static double blockingRecall(List<CustomerRecord> records, long truePairs) {
        List<NormalizedRecord> norm = records.stream().map(Normalizer::normalize).toList();
        Map<String, String> personOf = new HashMap<>();
        for (CustomerRecord r : records) personOf.put(r.recordId(), r.truePersonId());
        Set<String> found = new HashSet<>();
        for (NormalizedRecord[] p : Blocker.candidatePairs(Blocker.index(norm))) {
            if (personOf.get(p[0].id()).equals(personOf.get(p[1].id()))) found.add(p[0].id() + "|" + p[1].id());
        }
        return truePairs == 0 ? 1.0 : (double) found.size() / truePairs;
    }
}
