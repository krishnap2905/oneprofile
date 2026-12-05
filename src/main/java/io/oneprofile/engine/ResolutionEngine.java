package io.oneprofile.engine;

import io.oneprofile.blocking.Blocker;
import io.oneprofile.cluster.UnionFind;
import io.oneprofile.golden.Survivorship;
import io.oneprofile.match.MatchScorer;
import io.oneprofile.model.CustomerRecord;
import io.oneprofile.model.GoldenRecord;
import io.oneprofile.model.MatchResult;
import io.oneprofile.model.MatchResult.Decision;
import io.oneprofile.model.NormalizedRecord;
import io.oneprofile.normalize.Normalizer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Orchestrates entity resolution: normalise, block, score, cluster, build golden records.
 *
 * <p>Supports both a full batch run and real-time checks of a single incoming record against
 * the existing customer base, which is how a CRM would stop duplicates at the point of entry.
 */
public final class ResolutionEngine {

    private final Map<String, CustomerRecord> records = new LinkedHashMap<>();
    private final Map<String, NormalizedRecord> normalized = new HashMap<>();
    private Map<String, List<NormalizedRecord>> blocks = new HashMap<>();
    private UnionFind clusters = new UnionFind();
    private final Map<String, MatchResult> scored = new HashMap<>();
    private Stats stats = Stats.empty();

    public record Stats(int records, int clusters, int duplicatesMerged, long candidatePairs, long allPairs,
                        int matches, int reviews, long millis) {
        static Stats empty() {
            return new Stats(0, 0, 0, 0, 0, 0, 0, 0);
        }

        public double reductionRatio() {
            return allPairs == 0 ? 0 : 1.0 - (double) candidatePairs / allPairs;
        }
    }

    public record Cluster(String customerId, List<CustomerRecord> records, GoldenRecord golden,
                          List<MatchResult> links) {
    }

    public record CheckResult(Decision decision, String customerId, List<Candidate> candidates) {
    }

    public record Candidate(String customerId, CustomerRecord record, MatchResult match) {
    }

    // ----------------------------------------------------------------- batch

    public synchronized Stats run(List<CustomerRecord> input) {
        long start = System.currentTimeMillis();
        records.clear();
        normalized.clear();
        scored.clear();
        clusters = new UnionFind();
        for (CustomerRecord r : input) {
            records.put(r.recordId(), r);
            normalized.put(r.recordId(), Normalizer.normalize(r));
            clusters.add(r.recordId());
        }
        blocks = Blocker.index(new ArrayList<>(normalized.values()));
        List<NormalizedRecord[]> pairs = Blocker.candidatePairs(blocks);

        int matches = 0;
        int reviews = 0;
        for (NormalizedRecord[] p : pairs) {
            MatchResult m = MatchScorer.score(p[0], p[1]);
            if (m.decision() == Decision.NO_MATCH) continue;
            scored.put(key(p[0].id(), p[1].id()), m);
            if (m.decision() == Decision.MATCH) {
                clusters.union(p[0].id(), p[1].id());
                matches++;
            } else {
                reviews++;
            }
        }
        long n = input.size();
        int groups = clusters.groups().size();
        stats = new Stats(input.size(), groups, input.size() - groups, pairs.size(), n * (n - 1) / 2, matches,
                reviews, System.currentTimeMillis() - start);
        return stats;
    }

    // -------------------------------------------------------------- real time

    /** Checks a new record against existing customers without saving it. */
    public synchronized CheckResult check(CustomerRecord incoming) {
        NormalizedRecord n = Normalizer.normalize(incoming);
        Map<String, Candidate> best = new HashMap<>();
        for (String k : Blocker.keys(n)) {
            List<NormalizedRecord> block = blocks.getOrDefault(k, List.of());
            if (block.size() > Blocker.MAX_BLOCK_SIZE) continue;
            for (NormalizedRecord other : block) {
                MatchResult m = MatchScorer.score(n, other);
                if (m.decision() == Decision.NO_MATCH) continue;
                String cid = customerId(other.id());
                Candidate prev = best.get(cid);
                if (prev == null || m.score() > prev.match().score()) {
                    best.put(cid, new Candidate(cid, other.raw(), m));
                }
            }
        }
        List<Candidate> ranked = best.values().stream()
                .sorted(Comparator.comparingDouble((Candidate c) -> c.match().score()).reversed())
                .limit(5).toList();
        if (ranked.isEmpty()) return new CheckResult(Decision.NO_MATCH, null, List.of());
        Candidate top = ranked.get(0);
        return new CheckResult(top.match().decision(), top.customerId(), ranked);
    }

    /** Adds a record, merging it into the matching customer if there is a confident match. */
    public synchronized CheckResult add(CustomerRecord incoming) {
        CheckResult result = check(incoming);
        NormalizedRecord n = Normalizer.normalize(incoming);
        records.put(incoming.recordId(), incoming);
        normalized.put(incoming.recordId(), n);
        clusters.add(incoming.recordId());
        for (String k : Blocker.keys(n)) blocks.computeIfAbsent(k, x -> new ArrayList<>()).add(n);
        for (Candidate c : result.candidates()) {
            scored.put(key(incoming.recordId(), c.record().recordId()), c.match());
            if (c.match().decision() == Decision.MATCH) clusters.union(incoming.recordId(), c.record().recordId());
        }
        refreshStats();
        return new CheckResult(result.decision(), customerId(incoming.recordId()), result.candidates());
    }

    /** Splits one record out of its customer, for when a human reviewer spots a wrong merge. */
    public synchronized void unmerge(String recordId) {
        if (!records.containsKey(recordId)) throw new IllegalArgumentException("Unknown record " + recordId);
        clusters.isolate(recordId, records.keySet());
        refreshStats();
    }

    // ---------------------------------------------------------------- queries

    public synchronized List<Cluster> clusters() {
        List<Cluster> out = new ArrayList<>();
        for (List<String> ids : clusters.groups().values()) out.add(buildCluster(ids));
        out.sort(Comparator.comparingInt((Cluster c) -> c.records().size()).reversed()
                .thenComparing(Cluster::customerId));
        return out;
    }

    public synchronized Cluster cluster(String customerId) {
        for (List<String> ids : clusters.groups().values()) {
            if (customerIdFor(ids).equals(customerId)) return buildCluster(ids);
        }
        return null;
    }

    public synchronized String customerId(String recordId) {
        String root = clusters.find(recordId);
        List<String> ids = new ArrayList<>();
        for (String id : records.keySet()) if (clusters.find(id).equals(root)) ids.add(id);
        return customerIdFor(ids);
    }

    public synchronized List<MatchResult> reviewQueue() {
        return scored.values().stream()
                .filter(m -> m.decision() == Decision.REVIEW)
                .filter(m -> !clusters.find(m.leftId()).equals(clusters.find(m.rightId())))
                .sorted(Comparator.comparingDouble(MatchResult::score).reversed()).toList();
    }

    public synchronized List<MatchResult> allScoredPairs() {
        return List.copyOf(scored.values());
    }

    public synchronized Map<String, String> assignments() {
        Map<String, String> out = new HashMap<>();
        for (String id : records.keySet()) out.put(id, clusters.find(id));
        return out;
    }

    public synchronized List<CustomerRecord> records() {
        return List.copyOf(records.values());
    }

    public synchronized CustomerRecord record(String id) {
        return records.get(id);
    }

    public synchronized Stats stats() {
        return stats;
    }

    // ---------------------------------------------------------------- helpers

    private Cluster buildCluster(List<String> ids) {
        List<CustomerRecord> rs = ids.stream().sorted().map(records::get).toList();
        List<MatchResult> links = new ArrayList<>();
        double total = 0;
        for (int i = 0; i < ids.size(); i++) {
            for (int j = i + 1; j < ids.size(); j++) {
                MatchResult m = scored.get(key(ids.get(i), ids.get(j)));
                if (m != null && m.decision() == Decision.MATCH) {
                    links.add(m);
                    total += m.score();
                }
            }
        }
        double confidence = links.isEmpty() ? 1.0 : Math.min(1.0, (total / links.size()) / 15.0);
        String cid = customerIdFor(ids);
        return new Cluster(cid, rs, Survivorship.build(cid, rs, Math.round(confidence * 100) / 100.0), links);
    }

    private static String customerIdFor(List<String> ids) {
        return "CUS-" + ids.stream().min(String::compareTo).orElse("").replace("R", "");
    }

    private void refreshStats() {
        int groups = clusters.groups().size();
        long n = records.size();
        stats = new Stats(records.size(), groups, records.size() - groups, stats.candidatePairs(), n * (n - 1) / 2,
                stats.matches(), stats.reviews(), stats.millis());
    }

    private static String key(String a, String b) {
        return a.compareTo(b) < 0 ? a + "|" + b : b + "|" + a;
    }
}
