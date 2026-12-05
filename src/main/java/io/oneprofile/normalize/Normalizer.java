package io.oneprofile.normalize;

import io.oneprofile.model.CustomerRecord;
import io.oneprofile.model.NormalizedRecord;

import java.text.Normalizer.Form;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Cleans raw fields so that equal things look equal before any comparison happens.
 * Most duplicate-detection errors in practice come from formatting, not from typos.
 */
public final class Normalizer {

    private static final Pattern NON_LETTERS = Pattern.compile("[^a-z]");
    private static final Pattern NON_ALNUM_SPACE = Pattern.compile("[^a-z0-9 ]");
    private static final Pattern SPACES = Pattern.compile("\\s+");
    private static final Pattern DIACRITICS = Pattern.compile("\\p{M}");

    /** Common English and South Asian nicknames mapped to a canonical form. */
    private static final Map<String, String> NICKNAMES = Map.ofEntries(
            Map.entry("bob", "robert"), Map.entry("rob", "robert"), Map.entry("bobby", "robert"),
            Map.entry("bill", "william"), Map.entry("will", "william"), Map.entry("billy", "william"),
            Map.entry("mike", "michael"), Map.entry("mick", "michael"),
            Map.entry("liz", "elizabeth"), Map.entry("beth", "elizabeth"), Map.entry("lizzie", "elizabeth"),
            Map.entry("jim", "james"), Map.entry("jimmy", "james"),
            Map.entry("kate", "katherine"), Map.entry("katie", "katherine"), Map.entry("kathy", "katherine"),
            Map.entry("dan", "daniel"), Map.entry("danny", "daniel"),
            Map.entry("chris", "christopher"), Map.entry("matt", "matthew"),
            Map.entry("tony", "anthony"), Map.entry("nick", "nicholas"), Map.entry("alex", "alexander"),
            Map.entry("sam", "samuel"), Map.entry("jen", "jennifer"), Map.entry("jenny", "jennifer"),
            Map.entry("dave", "david"), Map.entry("steve", "steven"), Map.entry("joe", "joseph"),
            Map.entry("tom", "thomas"), Map.entry("ben", "benjamin"), Map.entry("andy", "andrew"),
            Map.entry("kris", "krishna"), Map.entry("raj", "rajesh"), Map.entry("priya", "priyanka"),
            Map.entry("abhi", "abhishek"), Map.entry("adi", "aditya"), Map.entry("sid", "siddharth"),
            Map.entry("ash", "ashish"), Map.entry("vicky", "vikram"));

    /** USPS-style street suffix and unit abbreviations. */
    private static final Map<String, String> STREET_WORDS = Map.ofEntries(
            Map.entry("street", "st"), Map.entry("str", "st"), Map.entry("avenue", "ave"), Map.entry("av", "ave"),
            Map.entry("road", "rd"), Map.entry("boulevard", "blvd"), Map.entry("drive", "dr"),
            Map.entry("lane", "ln"), Map.entry("court", "ct"), Map.entry("place", "pl"),
            Map.entry("apartment", "apt"), Map.entry("suite", "ste"), Map.entry("unit", "apt"),
            Map.entry("north", "n"), Map.entry("south", "s"), Map.entry("east", "e"), Map.entry("west", "w"));

    private Normalizer() {
    }

    public static NormalizedRecord normalize(CustomerRecord r) {
        String first = name(r.firstName());
        String last = name(r.lastName());
        return new NormalizedRecord(r, NICKNAMES.getOrDefault(first, first), last,
                email(r.email()), phone(r.phone()), street(r.street()), zip(r.zip()));
    }

    static String foldAccents(String s) {
        return DIACRITICS.matcher(java.text.Normalizer.normalize(s, Form.NFD)).replaceAll("");
    }

    public static String name(String s) {
        if (s == null) return "";
        return NON_LETTERS.matcher(foldAccents(s).toLowerCase()).replaceAll("");
    }

    /** Lower-case; drop "+tag" aliases; drop dots in Gmail local parts (Gmail ignores them). */
    public static String email(String s) {
        if (s == null || !s.contains("@")) return "";
        String e = s.trim().toLowerCase();
        String local = e.substring(0, e.indexOf('@'));
        String domain = e.substring(e.indexOf('@') + 1);
        int plus = local.indexOf('+');
        if (plus >= 0) local = local.substring(0, plus);
        if (domain.equals("gmail.com") || domain.equals("googlemail.com")) {
            local = local.replace(".", "");
            domain = "gmail.com";
        }
        return local + "@" + domain;
    }

    /** Digits only, keeping the last 10 so "+1 (717) 555-0101" and "717.555.0101" compare equal. */
    public static String phone(String s) {
        if (s == null) return "";
        String digits = s.replaceAll("\\D", "");
        return digits.length() >= 10 ? digits.substring(digits.length() - 10) : "";
    }

    public static String street(String s) {
        if (s == null) return "";
        String cleaned = NON_ALNUM_SPACE.matcher(foldAccents(s).toLowerCase().replace("#", " apt ")).replaceAll(" ");
        StringBuilder out = new StringBuilder();
        for (String w : SPACES.split(cleaned.trim())) {
            if (w.isEmpty()) continue;
            if (!out.isEmpty()) out.append(' ');
            out.append(STREET_WORDS.getOrDefault(w, w));
        }
        return out.toString();
    }

    public static String zip(String s) {
        if (s == null) return "";
        String digits = s.replaceAll("\\D", "");
        return digits.length() >= 5 ? digits.substring(0, 5) : "";
    }
}
