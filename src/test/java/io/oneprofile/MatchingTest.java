package io.oneprofile;

import io.oneprofile.cluster.UnionFind;
import io.oneprofile.model.CustomerRecord;
import io.oneprofile.model.MatchResult.Decision;
import io.oneprofile.model.NormalizedRecord;
import io.oneprofile.match.MatchScorer;
import io.oneprofile.normalize.Normalizer;
import io.oneprofile.similarity.Similarity;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MatchingTest {

    private static NormalizedRecord rec(String first, String last, String email, String phone, String street, String zip) {
        return Normalizer.normalize(new CustomerRecord("R" + System.nanoTime(), "test", first, last, email, phone,
                street, "Harrisburg", "PA", zip, LocalDate.of(2026, 1, 1), null));
    }

    // ------------------------------------------------------------ similarity

    @Test
    void jaroWinklerMatchesPublishedValues() {
        assertEquals(0.961, Similarity.jaroWinkler("martha", "marhta"), 0.001);
        assertEquals(0.840, Similarity.jaroWinkler("dwayne", "duane"), 0.001);
        assertEquals(0.813, Similarity.jaroWinkler("dixon", "dicksonx"), 0.001);
        assertEquals(1.0, Similarity.jaroWinkler("patel", "patel"), 1e-9);
        assertEquals(0.0, Similarity.jaroWinkler("", "patel"), 1e-9);
    }

    @Test
    void soundexMatchesPublishedCodes() {
        assertEquals("R163", Similarity.soundex("Robert"));
        assertEquals("R163", Similarity.soundex("Rupert"));
        assertEquals("A261", Similarity.soundex("Ashcraft"));
        assertEquals("T522", Similarity.soundex("Tymczak"));
        assertEquals("P236", Similarity.soundex("Pfister"));
        assertEquals(Similarity.soundex("Patel"), Similarity.soundex("Patell"));
    }

    // --------------------------------------------------------- normalisation

    @Test
    void normalisesEmailsPhonesNamesAndStreets() {
        assertEquals("krishnapatel@gmail.com", Normalizer.email("Krishna.Patel+promo@GMAIL.com"));
        assertEquals("k.patel@outlook.com", Normalizer.email("K.Patel+news@outlook.com"));
        assertEquals("7175550101", Normalizer.phone("+1 (717) 555-0101"));
        assertEquals(Normalizer.phone("717.555.0101"), Normalizer.phone("7175550101"));
        assertEquals("robert", Normalizer.normalize(new CustomerRecord("x", null, "BOB", "Smith", null, null, null,
                null, null, null, LocalDate.now(), null)).first());
        assertEquals("jose", Normalizer.name("José"));
        assertEquals("12 n market st apt 4", Normalizer.street("12 North Market Street, Apartment 4"));
        assertEquals(Normalizer.street("12 N. Market St. #4"), Normalizer.street("12 North Market Street Apartment 4"));
    }

    // --------------------------------------------------------------- scoring

    @Test
    void messyDuplicateIsAMatch() {
        var a = rec("Robert", "Smith", "rob.smith@gmail.com", "(717) 555-0101", "12 Market Street", "17101");
        var b = rec("BOB", "SMITH", "robsmith+shop@gmail.com", "717.555.0101", "12 Market St.", "17101");
        assertEquals(Decision.MATCH, MatchScorer.score(a, b).decision());
    }

    @Test
    void familyMembersSharingPhoneAndAddressAreNotMerged() {
        var dad = rec("Rajesh", "Patel", "rajesh@gmail.com", "717-555-0199", "4 Oak Lane", "17102");
        var daughter = rec("Ananya", "Patel", "ananya.p@yahoo.com", "717-555-0199", "4 Oak Lane", "17102");
        assertNotEquals(Decision.MATCH, MatchScorer.score(dad, daughter).decision());
    }

    @Test
    void sameCommonNameDifferentPeopleIsNotAMatch() {
        var a = rec("John", "Smith", "john1@yahoo.com", "212-555-0100", "1 Park Ave", "10001");
        var b = rec("John", "Smith", "jsmith@outlook.com", "512-555-0177", "9 Lake Rd", "78701");
        assertEquals(Decision.NO_MATCH, MatchScorer.score(a, b).decision());
    }

    @Test
    void swappedFirstAndLastNameStillMatches() {
        var a = rec("Krishna", "Patel", "kp@gmail.com", "717-555-0123", null, null);
        var b = rec("Patel", "Krishna", null, "7175550123", null, null);
        var m = MatchScorer.score(a, b);
        assertEquals(Decision.MATCH, m.decision());
        assertTrue(m.reasons().contains("first and last name were swapped"));
    }

    @Test
    void initialMatchesFullFirstName() {
        var a = rec("Katherine", "Moore", "kmoore@icloud.com", null, "7 Elm Ct", "60601");
        var b = rec("K.", "Moore", "kmoore@icloud.com", null, "7 Elm Court", "60601");
        assertEquals(Decision.MATCH, MatchScorer.score(a, b).decision());
    }

    // ------------------------------------------------------------ clustering

    @Test
    void unionFindIsTransitiveAndCanIsolate() {
        UnionFind uf = new UnionFind();
        List.of("a", "b", "c", "d").forEach(uf::add);
        uf.union("a", "b");
        uf.union("b", "c");
        assertEquals(uf.find("a"), uf.find("c"));
        assertNotEquals(uf.find("a"), uf.find("d"));
        uf.isolate("b", List.of("a", "b", "c", "d"));
        assertNotEquals(uf.find("a"), uf.find("b"));
        assertEquals(uf.find("a"), uf.find("c"));
        assertEquals(3, uf.groups().size());
    }
}
