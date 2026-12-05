package io.oneprofile.match;

import io.oneprofile.model.MatchResult;
import io.oneprofile.model.MatchResult.Decision;
import io.oneprofile.model.NormalizedRecord;
import io.oneprofile.similarity.Similarity;

import java.util.ArrayList;
import java.util.List;

/**
 * Scores how likely two records are the same person, in the style of the Fellegi-Sunter model used in
 * record linkage: every field adds evidence for (positive weight) or against (negative weight) a match,
 * and the weights reflect how rare an accidental agreement is. Sharing an email is strong evidence;
 * sharing a ZIP code is weak. Missing fields add nothing either way.
 *
 * <p>The first-name penalty is deliberately heavy: family members often share a surname, phone and
 * address, and they must not be merged.
 */
public final class MatchScorer {

    public static final double MATCH_THRESHOLD = 6.0;
    public static final double REVIEW_THRESHOLD = 4.0;

    private MatchScorer() {
    }

    public static MatchResult score(NormalizedRecord a, NormalizedRecord b) {
        double score = 0;
        List<String> reasons = new ArrayList<>();

        if (!a.email().isEmpty() && !b.email().isEmpty()) {
            if (a.email().equals(b.email())) {
                score += 6.0;
                reasons.add("+6.0 same email");
            } else {
                score -= 1.0;
                reasons.add("-1.0 different email");
            }
        }

        if (!a.phone().isEmpty() && !b.phone().isEmpty()) {
            if (a.phone().equals(b.phone())) {
                score += 5.0;
                reasons.add("+5.0 same phone");
            } else {
                score -= 1.0;
                reasons.add("-1.0 different phone");
            }
        }

        // Compare names in both orders, in case first and last were swapped on entry.
        // If swapped, a's first field holds a surname and a's last field holds a given name.
        double straight = nameScore(a.first(), b.first()) + lastScore(a.last(), b.last());
        double swapped = lastScore(a.first(), b.last()) + nameScore(a.last(), b.first());
        boolean isSwapped = swapped > straight + 0.5;
        String fa = isSwapped ? a.last() : a.first();
        String fb = b.first();
        String la = isSwapped ? a.first() : a.last();
        String lb = b.last();

        if (!la.isEmpty() && !lb.isEmpty()) {
            double jw = Similarity.jaroWinkler(la, lb);
            double w = lastScore(la, lb);
            score += w;
            reasons.add(String.format("%+.1f last name %s (JW %.2f)", w, w > 0 ? "matches" : "differs", jw));
        }
        if (!fa.isEmpty() && !fb.isEmpty()) {
            double w = nameScore(fa, fb);
            score += w;
            String how = (fa.length() == 1 || fb.length() == 1) && w > 0 ? "initial matches"
                    : w > 0 ? "matches" : "differs";
            reasons.add(String.format("%+.1f first name %s (JW %.2f)", w, how, Similarity.jaroWinkler(fa, fb)));
        }
        if (isSwapped) reasons.add("first and last name were swapped");

        if (!a.zip().isEmpty() && !b.zip().isEmpty()) {
            boolean same = a.zip().equals(b.zip());
            score += same ? 1.0 : -1.0;
            reasons.add(same ? "+1.0 same ZIP" : "-1.0 different ZIP");
        }
        if (!a.street().isEmpty() && !b.street().isEmpty()) {
            double sim = Similarity.tokenSimilarity(a.street(), b.street());
            double w = sim >= 0.9 ? 2.0 : -0.5;
            score += w;
            reasons.add(String.format("%+.1f street %s (%.2f)", w, w > 0 ? "matches" : "differs", sim));
        }

        Decision decision = score >= MATCH_THRESHOLD ? Decision.MATCH
                : score >= REVIEW_THRESHOLD ? Decision.REVIEW : Decision.NO_MATCH;
        return new MatchResult(a.id(), b.id(), Math.round(score * 10) / 10.0, decision, reasons);
    }

    static double lastScore(String a, String b) {
        if (a.isEmpty() || b.isEmpty()) return 0;
        double jw = Similarity.jaroWinkler(a, b);
        return jw >= 0.95 ? 3.0 : jw >= 0.88 ? 1.5 : -4.0;
    }

    static double nameScore(String a, String b) {
        if (a.isEmpty() || b.isEmpty()) return 0;
        if (a.length() == 1 || b.length() == 1) return a.charAt(0) == b.charAt(0) ? 1.5 : -8.0;
        double jw = Similarity.jaroWinkler(a, b);
        return jw >= 0.95 ? 2.5 : jw >= 0.85 ? 1.0 : jw >= 0.78 ? -2.0 : -8.0;
    }
}
