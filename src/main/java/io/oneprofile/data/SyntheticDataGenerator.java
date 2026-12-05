package io.oneprofile.data;

import io.oneprofile.model.CustomerRecord;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Generates realistic, messy customer data with a known answer key.
 *
 * <p>Each synthetic person gets one or more records, as if they had signed up on the website, bought in a
 * store and called support. Later records are corrupted the way real CRM data is: nicknames, initials,
 * typos, reformatted phones, Gmail dot and +tag variants, abbreviated addresses, missing fields, new
 * emails after moving, and the occasional swapped first and last name.
 *
 * <p>It also plants the cases that make deduplication hard: different people who share a common name,
 * and family members who share a surname, phone and home address but must stay separate.
 */
public final class SyntheticDataGenerator {

    private static final String[] FIRST = {
            "Robert", "William", "Michael", "Elizabeth", "James", "Katherine", "Daniel", "Christopher",
            "Matthew", "Anthony", "Nicholas", "Alexander", "Samuel", "Jennifer", "David", "Steven", "Joseph",
            "Thomas", "Benjamin", "Andrew", "Krishna", "Rajesh", "Priyanka", "Abhishek", "Aditya", "Siddharth",
            "Ashish", "Vikram", "Ananya", "Meera", "Aisha", "Fatima", "Omar", "Layla", "Maria", "Sofia",
            "Lucas", "Mateo", "Olivia", "Emma", "Ava", "Mia", "Noah", "Liam", "Ethan", "Chloe", "Grace",
            "Hannah", "Zara", "Arjun", "Rohan", "Neha", "Kavya", "Yusuf", "Elena", "Diego", "Wei", "Mei",
            "Hiroshi", "Yuki"};
    private static final String[] LAST = {
            "Patel", "Shah", "Smith", "Johnson", "Williams", "Brown", "Jones", "Garcia", "Miller", "Davis",
            "Rodriguez", "Martinez", "Hernandez", "Lopez", "Gonzalez", "Wilson", "Anderson", "Thomas", "Taylor",
            "Moore", "Jackson", "Martin", "Lee", "Thompson", "White", "Harris", "Clark", "Lewis", "Robinson",
            "Walker", "Sharma", "Gupta", "Mehta", "Desai", "Iyer", "Reddy", "Khan", "Ahmed", "Ali", "Hassan",
            "Nguyen", "Chen", "Wang", "Kim", "Tanaka", "Sato", "Rossi", "Muller", "Schmidt", "OBrien",
            "Murphy", "Kelly", "Cohen", "Novak", "Silva", "Santos", "Fernandes", "Kapoor", "Malhotra", "Joshi"};
    private static final String[][] CITIES = {
            {"Harrisburg", "PA", "171"}, {"Philadelphia", "PA", "191"}, {"Pittsburgh", "PA", "152"},
            {"New York", "NY", "100"}, {"Brooklyn", "NY", "112"}, {"Jersey City", "NJ", "073"},
            {"Boston", "MA", "021"}, {"Chicago", "IL", "606"}, {"Austin", "TX", "787"}, {"Houston", "TX", "770"},
            {"San Jose", "CA", "951"}, {"Seattle", "WA", "981"}, {"Atlanta", "GA", "303"}, {"Denver", "CO", "802"},
            {"Columbus", "OH", "432"}, {"Edison", "NJ", "088"}};
    private static final String[] STREETS = {
            "Market", "Main", "Oak", "Maple", "Cedar", "Pine", "Walnut", "Chestnut", "Park", "Lake", "Hill",
            "Washington", "Lincoln", "Jefferson", "Highland", "Sunset", "River", "Spring", "Elm", "Front"};
    private static final String[][] SUFFIX = {
            {"Street", "St"}, {"Avenue", "Ave"}, {"Road", "Rd"}, {"Drive", "Dr"}, {"Lane", "Ln"},
            {"Boulevard", "Blvd"}, {"Court", "Ct"}};
    private static final String[] PROVIDERS = {"gmail.com", "yahoo.com", "outlook.com", "icloud.com", "hotmail.com"};
    private static final String[] SOURCES = {"Website", "Mobile app", "Store POS", "Support desk", "Email signup",
            "Facebook lead ad"};
    private static final String[][] NICKS = {
            {"Robert", "Bob"}, {"William", "Bill"}, {"Michael", "Mike"}, {"Elizabeth", "Liz"}, {"James", "Jim"},
            {"Katherine", "Kate"}, {"Daniel", "Dan"}, {"Christopher", "Chris"}, {"Matthew", "Matt"},
            {"Anthony", "Tony"}, {"Nicholas", "Nick"}, {"Alexander", "Alex"}, {"Samuel", "Sam"},
            {"Jennifer", "Jen"}, {"David", "Dave"}, {"Steven", "Steve"}, {"Joseph", "Joe"}, {"Thomas", "Tom"},
            {"Benjamin", "Ben"}, {"Andrew", "Andy"}, {"Krishna", "Kris"}, {"Rajesh", "Raj"},
            {"Priyanka", "Priya"}, {"Abhishek", "Abhi"}, {"Aditya", "Adi"}, {"Siddharth", "Sid"}};

    private final Random rnd;
    private final java.util.Set<String> usedEmails = new java.util.HashSet<>();
    private int recordSeq = 0;

    public SyntheticDataGenerator(long seed) {
        this.rnd = new Random(seed);
    }

    private record Person(String id, String first, String last, String email, String phone, String houseNo,
                          String streetName, String[] suffix, String[] city, String zip) {
    }

    /** Generates about {@code targetRecords} records. */
    public List<CustomerRecord> generate(int targetRecords) {
        List<CustomerRecord> out = new ArrayList<>();
        int personSeq = 0;
        Person lastPerson = null;
        while (out.size() < targetRecords) {
            Person p;
            if (lastPerson != null && rnd.nextDouble() < 0.08) {
                // family member: same surname, phone and home, different first name and email
                String first = pickDifferent(FIRST, lastPerson.first());
                p = new Person("P" + (++personSeq), first, lastPerson.last(), email(first, lastPerson.last()),
                        lastPerson.phone(), lastPerson.houseNo(), lastPerson.streetName(), lastPerson.suffix(),
                        lastPerson.city(), lastPerson.zip());
            } else {
                p = newPerson("P" + (++personSeq));
            }
            lastPerson = p;

            int copies = copies();
            for (int i = 0; i < copies && out.size() < targetRecords; i++) out.add(record(p, i == 0));
        }
        return out;
    }

    private int copies() {
        double x = rnd.nextDouble();
        return x < 0.55 ? 1 : x < 0.83 ? 2 : x < 0.95 ? 3 : 4;
    }

    private Person newPerson(String id) {
        String first = pick(FIRST);
        String last = pick(LAST);
        String[] city = pick(CITIES);
        return new Person(id, first, last, email(first, last), phone(), String.valueOf(10 + rnd.nextInt(9890)),
                pick(STREETS), pick(SUFFIX), city, city[2] + String.format("%02d", rnd.nextInt(100)));
    }

    private CustomerRecord record(Person p, boolean original) {
        String first = p.first();
        String last = p.last();
        String email = p.email();
        String phone = p.phone();
        String street = p.houseNo() + " " + p.streetName() + " " + p.suffix()[0];
        String[] city = p.city();
        String zip = p.zip();

        if (!original) {
            double r = rnd.nextDouble();
            if (r < 0.15) first = nickname(first);
            else if (r < 0.25) first = first.charAt(0) + ".";
            else if (r < 0.35) first = typo(first);
            if (rnd.nextDouble() < 0.10) last = typo(last);
            if (rnd.nextDouble() < 0.20) {
                first = first.toUpperCase();
                last = last.toUpperCase();
            }
            if (rnd.nextDouble() < 0.02) {
                String t = first;
                first = last;
                last = t;
            }

            r = rnd.nextDouble();
            if (r < 0.20) email = email(p.first(), p.last());              // a second address
            else if (r < 0.35) email = emailVariant(email);
            else if (r < 0.45) email = email.toUpperCase();
            else if (r < 0.60) email = null;

            r = rnd.nextDouble();
            if (r < 0.10) phone = phone();                                // new number
            else if (r < 0.25) phone = null;
            else phone = formatPhone(phone);

            r = rnd.nextDouble();
            if (r < 0.15) {                                               // moved house
                city = pick(CITIES);
                street = (10 + rnd.nextInt(9890)) + " " + pick(STREETS) + " " + pick(SUFFIX)[0];
                zip = city[2] + String.format("%02d", rnd.nextInt(100));
            } else if (r < 0.25) {
                street = null;
                zip = null;
            } else if (r < 0.65) {
                street = p.houseNo() + " " + p.streetName() + " " + p.suffix()[1] + (rnd.nextBoolean() ? "." : "");
            }
        } else {
            phone = formatPhone(phone);
        }

        LocalDate created = LocalDate.of(2023, 1, 1).plusDays(rnd.nextInt(1400));
        return new CustomerRecord(String.format("R%05d", ++recordSeq), pick(SOURCES), first, last, email, phone,
                street, street == null ? null : city[0], street == null ? null : city[1], zip, created, p.id());
    }

    // ---------------------------------------------------------------- helpers

    /** Emails are unique per person, as in real life: regenerate on collision. */
    private String email(String first, String last) {
        String e;
        do {
            e = rawEmail(first, last);
        } while (!usedEmails.add(io.oneprofile.normalize.Normalizer.email(e)));
        return e;
    }

    private String rawEmail(String first, String last) {
        String f = first.toLowerCase();
        String l = last.toLowerCase();
        String local = switch (rnd.nextInt(5)) {
            case 0 -> f + "." + l;
            case 1 -> f + l + rnd.nextInt(100);
            case 2 -> f.charAt(0) + l;
            case 3 -> f + "_" + l.charAt(0) + rnd.nextInt(1000);
            default -> l + "." + f + rnd.nextInt(10);
        };
        return local + "@" + pick(PROVIDERS);
    }

    private String emailVariant(String email) {
        String local = email.substring(0, email.indexOf('@'));
        String domain = email.substring(email.indexOf('@') + 1);
        if (domain.equals("gmail.com") && local.length() > 3 && rnd.nextBoolean()) {
            int i = 1 + rnd.nextInt(local.length() - 2);
            return local.replace(".", "").substring(0, i) + "." + local.replace(".", "").substring(i) + "@" + domain;
        }
        return local + "+" + pick(new String[] {"shop", "promo", "news", "orders"}) + "@" + domain;
    }

    private String phone() {
        int area = 201 + rnd.nextInt(780);
        return String.format("%03d%03d%04d", area, 200 + rnd.nextInt(799), rnd.nextInt(10000));
    }

    private String formatPhone(String d) {
        if (d == null) return null;
        return switch (rnd.nextInt(5)) {
            case 0 -> "(" + d.substring(0, 3) + ") " + d.substring(3, 6) + "-" + d.substring(6);
            case 1 -> d.substring(0, 3) + "-" + d.substring(3, 6) + "-" + d.substring(6);
            case 2 -> "+1 " + d.substring(0, 3) + " " + d.substring(3, 6) + " " + d.substring(6);
            case 3 -> d.substring(0, 3) + "." + d.substring(3, 6) + "." + d.substring(6);
            default -> d;
        };
    }

    private String nickname(String first) {
        for (String[] n : NICKS) if (n[0].equals(first)) return n[1];
        return first;
    }

    private String typo(String s) {
        if (s.length() < 4) return s;
        char[] c = s.toCharArray();
        int i = 1 + rnd.nextInt(c.length - 2);  // keep the first letter: real typos rarely hit it
        return switch (rnd.nextInt(3)) {
            case 0 -> { char t = c[i]; c[i] = c[i + 1]; c[i + 1] = t; yield new String(c); }   // swap
            case 1 -> s.substring(0, i) + s.substring(i + 1);                                       // drop
            default -> s.substring(0, i) + s.charAt(i) + s.substring(i);                            // double
        };
    }

    private <T> T pick(T[] arr) {
        return arr[rnd.nextInt(arr.length)];
    }

    private String pickDifferent(String[] arr, String not) {
        String v;
        do {
            v = pick(arr);
        } while (v.equals(not) || v.charAt(0) == not.charAt(0));
        return v;
    }
}
