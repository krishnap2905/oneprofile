package io.oneprofile.golden;

import io.oneprofile.model.CustomerRecord;
import io.oneprofile.model.GoldenRecord;
import io.oneprofile.normalize.Normalizer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Survivorship rules: decide which value "survives" into the golden record for each field.
 *
 * <ul>
 *   <li>Names: the most common full spelling, preferring full names over initials.</li>
 *   <li>Email: the most recently seen (people move to new addresses); older ones are kept as alternates.</li>
 *   <li>Phone: the most common value, then the most recent.</li>
 *   <li>Address: the most recent complete address, so city, state and ZIP stay consistent.</li>
 * </ul>
 */
public final class Survivorship {

    private Survivorship() {
    }

    public static GoldenRecord build(String customerId, List<CustomerRecord> records, double confidence) {
        List<CustomerRecord> newestFirst = new ArrayList<>(records);
        newestFirst.sort(Comparator.comparing(CustomerRecord::createdAt).reversed());

        String first = mostCommon(newestFirst, CustomerRecord::firstName, v -> v.replace(".", "").length() > 1);
        String last = mostCommon(newestFirst, CustomerRecord::lastName, v -> true);
        String phone = mostCommon(newestFirst, CustomerRecord::phone, v -> !Normalizer.phone(v).isEmpty());

        LinkedHashSet<String> emails = new LinkedHashSet<>();
        for (CustomerRecord r : newestFirst) {
            if (r.email() != null && !r.email().isBlank()) emails.add(r.email().trim().toLowerCase());
        }
        List<String> emailList = new ArrayList<>(emails);
        String email = emailList.isEmpty() ? null : emailList.get(0);
        List<String> otherEmails = emailList.size() > 1 ? emailList.subList(1, emailList.size()) : List.of();

        CustomerRecord addr = newestFirst.stream()
                .filter(r -> notBlank(r.street()) && notBlank(r.zip()) && notBlank(r.city()))
                .findFirst().orElse(newestFirst.get(0));

        List<String> sources = newestFirst.stream().map(CustomerRecord::source).distinct().sorted().toList();
        List<String> ids = records.stream().map(CustomerRecord::recordId).sorted().toList();

        return new GoldenRecord(customerId, titleCase(first), titleCase(last), email, otherEmails, formatPhone(phone),
                addr.street(), addr.city(), addr.state(), addr.zip(), sources, ids, confidence);
    }

    private static String mostCommon(List<CustomerRecord> newestFirst, Function<CustomerRecord, String> field,
                                     java.util.function.Predicate<String> preferred) {
        Map<String, Integer> counts = new HashMap<>();
        Map<String, String> display = new HashMap<>();
        for (CustomerRecord r : newestFirst) {
            String v = field.apply(r);
            if (!notBlank(v)) continue;
            String key = v.trim().toLowerCase();
            counts.merge(key, preferred.test(v.trim()) ? 10 : 1, Integer::sum);
            display.putIfAbsent(key, v.trim());
        }
        // ties go to the most recent value, because newestFirst order is preserved by putIfAbsent
        String best = null;
        int bestCount = -1;
        for (CustomerRecord r : newestFirst) {
            String v = field.apply(r);
            if (!notBlank(v)) continue;
            String key = v.trim().toLowerCase();
            if (counts.get(key) > bestCount) {
                best = display.get(key);
                bestCount = counts.get(key);
            }
        }
        return best;
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    /** Displays a phone in one consistent format: (717) 555-0101. */
    static String formatPhone(String raw) {
        String d = Normalizer.phone(raw);
        if (d.isEmpty()) return raw;
        return "(" + d.substring(0, 3) + ") " + d.substring(3, 6) + "-" + d.substring(6);
    }

    private static String titleCase(String s) {
        if (s == null || s.isEmpty()) return s;
        String lower = s.toLowerCase();
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }
}
