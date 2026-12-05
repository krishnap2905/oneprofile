package io.oneprofile.api;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.oneprofile.engine.ResolutionEngine;
import io.oneprofile.engine.ResolutionEngine.Cluster;
import io.oneprofile.eval.Evaluator;
import io.oneprofile.json.Json;
import io.oneprofile.model.CustomerRecord;
import io.oneprofile.model.MatchResult;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * REST API and web UI, built on the JDK's own HTTP server (no framework).
 *
 * <pre>
 * GET  /api/stats                     totals, accuracy, score distribution
 * GET  /api/customers?q=&dupes=true   search customers (golden records)
 * GET  /api/customers/{id}            one customer: golden record, source records, match evidence
 * POST /api/customers/check           would this new record be a duplicate? (does not save)
 * POST /api/customers                 save a record, merging it if it matches
 * POST /api/records/{id}/unmerge      split a wrongly merged record out
 * GET  /api/review                    borderline pairs waiting for a human decision
 * POST /api/dedupe/run                re-run the full batch
 * </pre>
 */
public final class ApiServer {

    private final ResolutionEngine engine;
    private final int port;
    private final AtomicInteger newIds = new AtomicInteger(90000);
    private volatile Evaluator.Report report;
    private HttpServer server;

    public ApiServer(ResolutionEngine engine, int port) {
        this.engine = engine;
        this.port = port;
        refreshReport();
    }

    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(port), 0);
        server.setExecutor(Executors.newFixedThreadPool(8));
        server.createContext("/", this::handle);
        server.start();
        System.out.printf("%nOneProfile running at http://localhost:%d  (API under /api)%n", port);
    }

    public void stop() {
        if (server != null) server.stop(0);
    }

    // --------------------------------------------------------------- routing

    private void handle(HttpExchange ex) throws IOException {
        String method = ex.getRequestMethod();
        String path = ex.getRequestURI().getPath();
        try {
            if (method.equals("GET") && (path.equals("/") || path.equals("/index.html"))) {
                staticFile(ex, "/static/index.html", "text/html; charset=utf-8");
            } else if (method.equals("GET") && path.equals("/api/stats")) {
                send(ex, 200, stats());
            } else if (method.equals("GET") && path.equals("/api/customers")) {
                send(ex, 200, search(query(ex)));
            } else if (method.equals("GET") && path.startsWith("/api/customers/")) {
                Cluster c = engine.cluster(path.substring("/api/customers/".length()));
                if (c == null) send(ex, 404, Map.of("error", "Customer not found"));
                else send(ex, 200, c);
            } else if (method.equals("POST") && path.equals("/api/customers/check")) {
                send(ex, 200, engine.check(recordFromBody(ex, "CHECK")));
            } else if (method.equals("POST") && path.equals("/api/customers")) {
                CustomerRecord r = recordFromBody(ex, String.format("R%05d", newIds.incrementAndGet()));
                send(ex, 201, engine.add(r));
            } else if (method.equals("POST") && path.matches("/api/records/[^/]+/unmerge")) {
                String id = path.split("/")[3];
                engine.unmerge(id);
                send(ex, 200, Map.of("recordId", id, "customerId", engine.customerId(id)));
            } else if (method.equals("GET") && path.equals("/api/review")) {
                send(ex, 200, review());
            } else if (method.equals("POST") && path.equals("/api/dedupe/run")) {
                engine.run(engine.records());
                refreshReport();
                send(ex, 200, stats());
            } else {
                send(ex, 404, Map.of("error", "Not found: " + method + " " + path));
            }
        } catch (IllegalArgumentException e) {
            send(ex, 400, Map.of("error", e.getMessage()));
        } catch (Exception e) {
            e.printStackTrace();
            send(ex, 500, Map.of("error", "Internal error"));
        }
    }

    // -------------------------------------------------------------- handlers

    private Map<String, Object> stats() {
        ResolutionEngine.Stats s = engine.stats();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("records", s.records());
        out.put("customers", s.clusters());
        out.put("duplicatesMerged", s.duplicatesMerged());
        out.put("candidatePairs", s.candidatePairs());
        out.put("allPairs", s.allPairs());
        out.put("comparisonsAvoided", s.reductionRatio());
        out.put("pendingReview", engine.reviewQueue().size());
        out.put("millis", s.millis());
        out.put("accuracy", report);

        Map<Integer, Integer> hist = new TreeMap<>();
        for (MatchResult m : engine.allScoredPairs()) hist.merge((int) Math.floor(Math.min(m.score(), 20)), 1, Integer::sum);
        out.put("scoreHistogram", hist);
        Map<Integer, Integer> sizes = new TreeMap<>();
        for (Cluster c : engine.clusters()) sizes.merge(Math.min(c.records().size(), 6), 1, Integer::sum);
        out.put("clusterSizes", sizes);
        Map<String, Integer> sources = new TreeMap<>();
        for (CustomerRecord r : engine.records()) sources.merge(r.source() == null ? "Unknown" : r.source(), 1, Integer::sum);
        out.put("sources", sources);
        return out;
    }

    private Map<String, Object> search(Map<String, String> q) {
        String term = q.getOrDefault("q", "").toLowerCase(Locale.ROOT).trim();
        boolean dupesOnly = !"false".equals(q.get("dupes"));
        int limit = Math.min(200, Integer.parseInt(q.getOrDefault("limit", "50")));
        List<Map<String, Object>> rows = new ArrayList<>();
        int total = 0;
        for (Cluster c : engine.clusters()) {
            if (dupesOnly && c.records().size() < 2) continue;
            if (!term.isEmpty() && !matches(c, term)) continue;
            total++;
            if (rows.size() >= limit) continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("customerId", c.customerId());
            row.put("name", (c.golden().firstName() + " " + c.golden().lastName()).trim());
            row.put("email", c.golden().email());
            row.put("phone", c.golden().phone());
            row.put("city", c.golden().city());
            row.put("records", c.records().size());
            row.put("sources", c.golden().sources());
            row.put("confidence", c.golden().confidence());
            rows.add(row);
        }
        return Map.of("total", total, "customers", rows);
    }

    private static boolean matches(Cluster c, String term) {
        for (CustomerRecord r : c.records()) {
            String hay = (r.fullName() + " " + r.email() + " " + r.phone() + " " + r.recordId()).toLowerCase(Locale.ROOT);
            if (hay.contains(term)) return true;
        }
        return c.customerId().toLowerCase(Locale.ROOT).contains(term);
    }

    private List<Map<String, Object>> review() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (MatchResult m : engine.reviewQueue()) {
            if (out.size() >= 50) break;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("match", m);
            row.put("left", engine.record(m.leftId()));
            row.put("right", engine.record(m.rightId()));
            out.add(row);
        }
        return out;
    }

    // --------------------------------------------------------------- helpers

    private void refreshReport() {
        List<CustomerRecord> rs = engine.records();
        boolean hasTruth = !rs.isEmpty() && rs.stream().allMatch(r -> r.truePersonId() != null);
        report = hasTruth ? Evaluator.evaluate(rs, engine.assignments()) : null;
    }

    private CustomerRecord recordFromBody(HttpExchange ex, String id) throws IOException {
        String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        Map<String, Object> m = Json.parseObject(body.isBlank() ? "{}" : body);
        String first = str(m, "firstName");
        String last = str(m, "lastName");
        if (first == null && last == null) throw new IllegalArgumentException("firstName or lastName is required");
        if (str(m, "email") == null && str(m, "phone") == null && str(m, "street") == null) {
            throw new IllegalArgumentException("Provide at least one of email, phone or street");
        }
        return new CustomerRecord(id, str(m, "source") == null ? "API" : str(m, "source"), first, last,
                str(m, "email"), str(m, "phone"), str(m, "street"), str(m, "city"), str(m, "state"), str(m, "zip"),
                LocalDate.now(), null);
    }

    private static String str(Map<String, Object> m, String k) {
        Object v = m.get(k);
        return v == null || v.toString().isBlank() ? null : v.toString().trim();
    }

    private static Map<String, String> query(HttpExchange ex) {
        Map<String, String> out = new HashMap<>();
        String raw = ex.getRequestURI().getRawQuery();
        if (raw == null) return out;
        for (String part : raw.split("&")) {
            int eq = part.indexOf('=');
            if (eq < 0) continue;
            out.put(URLDecoder.decode(part.substring(0, eq), StandardCharsets.UTF_8),
                    URLDecoder.decode(part.substring(eq + 1), StandardCharsets.UTF_8));
        }
        return out;
    }

    private void staticFile(HttpExchange ex, String resource, String type) throws IOException {
        try (InputStream in = ApiServer.class.getResourceAsStream(resource)) {
            if (in == null) {
                send(ex, 404, Map.of("error", "UI not found"));
                return;
            }
            byte[] bytes = in.readAllBytes();
            ex.getResponseHeaders().set("Content-Type", type);
            ex.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(bytes);
            }
        }
    }

    private static void send(HttpExchange ex, int status, Object body) throws IOException {
        byte[] bytes = Json.write(body).getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }
}
