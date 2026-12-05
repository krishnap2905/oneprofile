package io.oneprofile.model;

import java.util.List;

/** The outcome of comparing two records: a total score, a decision and the evidence behind it. */
public record MatchResult(String leftId, String rightId, double score, Decision decision, List<String> reasons) {

    public enum Decision { MATCH, REVIEW, NO_MATCH }
}
