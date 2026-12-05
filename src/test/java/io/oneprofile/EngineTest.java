package io.oneprofile;

import io.oneprofile.data.Csv;
import io.oneprofile.data.SyntheticDataGenerator;
import io.oneprofile.engine.ResolutionEngine;
import io.oneprofile.eval.Evaluator;
import io.oneprofile.json.Json;
import io.oneprofile.model.CustomerRecord;
import io.oneprofile.model.GoldenRecord;
import io.oneprofile.model.MatchResult.Decision;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EngineTest {

    private static final List<CustomerRecord> DATA = new SyntheticDataGenerator(7).generate(4000);

    private static ResolutionEngine engine() {
        ResolutionEngine e = new ResolutionEngine();
        e.run(DATA);
        return e;
    }

    @Test
    void generatorIsReproducibleAndPlantsDuplicates() {
        List<CustomerRecord> again = new SyntheticDataGenerator(7).generate(4000);
        assertEquals(DATA, again);
        long people = DATA.stream().map(CustomerRecord::truePersonId).distinct().count();
        assertTrue(people < DATA.size() * 0.75, "expected a meaningful share of duplicates");
    }

    @Test
    void accuracyMeetsTargets() {
        ResolutionEngine e = engine();
        Evaluator.Report r = Evaluator.evaluate(DATA, e.assignments());
        assertTrue(r.precision() >= 0.98, "precision " + r.precision());
        assertTrue(r.recall() >= 0.93, "recall " + r.recall());
        assertTrue(r.blockingRecall() >= 0.99, "blocking recall " + r.blockingRecall());
        assertTrue(e.stats().reductionRatio() >= 0.99, "blocking should skip 99%+ of pairs");
    }

    @Test
    void realTimeCheckFindsAnExistingCustomer() {
        ResolutionEngine e = engine();
        ResolutionEngine.Cluster c = e.clusters().get(0);
        GoldenRecord g = c.golden();
        CustomerRecord incoming = new CustomerRecord("NEW1", "API", g.firstName().toUpperCase(), g.lastName(),
                g.email().replace("@", "+promo@"), g.phone(), null, null, null, null, LocalDate.now(), null);
        ResolutionEngine.CheckResult r = e.check(incoming);
        assertEquals(Decision.MATCH, r.decision());
        assertEquals(c.customerId(), r.customerId());
    }

    @Test
    void addMergesAndUnmergeSplits() {
        ResolutionEngine e = engine();
        ResolutionEngine.Cluster c = e.clusters().get(0);
        GoldenRecord g = c.golden();
        int before = e.stats().clusters();
        e.add(new CustomerRecord("NEW2", "API", g.firstName(), g.lastName(), g.email(), null, null, null, null,
                null, LocalDate.now(), null));
        assertEquals(before, e.stats().clusters(), "a duplicate should not create a new customer");
        assertEquals(e.customerId(c.records().get(0).recordId()), e.customerId("NEW2"));

        e.unmerge("NEW2");
        assertNotEquals(e.customerId(c.records().get(0).recordId()), e.customerId("NEW2"));
        assertEquals(before + 1, e.stats().clusters());
        assertThrows(IllegalArgumentException.class, () -> e.unmerge("does-not-exist"));
    }

    @Test
    void goldenRecordPrefersFullNamesAndKeepsAllSources() {
        ResolutionEngine e = engine();
        for (ResolutionEngine.Cluster c : e.clusters().subList(0, 50)) {
            GoldenRecord g = c.golden();
            assertTrue(g.firstName() == null || g.firstName().replace(".", "").length() > 1
                    || c.records().stream().allMatch(r -> r.firstName().replace(".", "").length() <= 1));
            assertEquals(c.records().size(), g.recordIds().size());
        }
    }

    @Test
    void csvRoundTripKeepsEveryField() throws Exception {
        Path tmp = Files.createTempFile("oneprofile", ".csv");
        CustomerRecord tricky = new CustomerRecord("R1", "Store, POS", "Mary-Jane", "O\"Neil", "mj@x.com",
                "717-555-0100", "1 Main St, Apt 2", "Harrisburg", "PA", "17101", LocalDate.of(2025, 5, 1), "P1");
        Csv.write(tmp, List.of(tricky, DATA.get(0)));
        List<CustomerRecord> back = Csv.read(tmp);
        assertEquals(tricky, back.get(0));
        assertEquals(DATA.get(0), back.get(1));
    }

    @Test
    void jsonRoundTrip() {
        Map<String, Object> m = Json.parseObject("{\"name\":\"Kris \\\"K\\\" Patel\",\"n\":3,\"x\":1.5,\"ok\":true,"
                + "\"tags\":[\"a\",null],\"nested\":{\"k\":\"v\"}}");
        assertEquals("Kris \"K\" Patel", m.get("name"));
        assertEquals(3L, m.get("n"));
        assertEquals(1.5, m.get("x"));
        assertEquals(Boolean.TRUE, m.get("ok"));
        assertEquals(m, Json.parseObject(Json.write(m)));
        assertThrows(IllegalArgumentException.class, () -> Json.parse("{bad"));
    }
}
