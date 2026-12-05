package io.oneprofile.data;

import io.oneprofile.model.CustomerRecord;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Minimal RFC 4180 CSV reader/writer, so you can run OneProfile on your own export. */
public final class Csv {

    public static final String[] HEADER = {"record_id", "source", "first_name", "last_name", "email", "phone",
            "street", "city", "state", "zip", "created_at", "true_person_id"};

    private Csv() {
    }

    public static void write(Path path, List<CustomerRecord> records) throws IOException {
        StringBuilder sb = new StringBuilder(String.join(",", HEADER)).append('\n');
        for (CustomerRecord r : records) {
            String[] row = {r.recordId(), r.source(), r.firstName(), r.lastName(), r.email(), r.phone(), r.street(),
                    r.city(), r.state(), r.zip(), r.createdAt() == null ? "" : r.createdAt().toString(),
                    r.truePersonId()};
            for (int i = 0; i < row.length; i++) {
                if (i > 0) sb.append(',');
                sb.append(escape(row[i]));
            }
            sb.append('\n');
        }
        Files.createDirectories(path.toAbsolutePath().getParent());
        Files.writeString(path, sb.toString());
    }

    /** Reads a CSV with the columns above; only first_name, last_name and one contact field are required. */
    public static List<CustomerRecord> read(Path path) throws IOException {
        List<List<String>> rows = parse(Files.readString(path));
        if (rows.isEmpty()) return List.of();
        Map<String, Integer> col = new HashMap<>();
        for (int i = 0; i < rows.get(0).size(); i++) col.put(rows.get(0).get(i).trim().toLowerCase(), i);

        List<CustomerRecord> out = new ArrayList<>();
        for (int n = 1; n < rows.size(); n++) {
            List<String> r = rows.get(n);
            if (r.size() == 1 && r.get(0).isBlank()) continue;
            String created = get(r, col, "created_at");
            String id = get(r, col, "record_id");
            out.add(new CustomerRecord(id == null ? String.format("R%05d", n) : id, get(r, col, "source"),
                    get(r, col, "first_name"), get(r, col, "last_name"), get(r, col, "email"), get(r, col, "phone"),
                    get(r, col, "street"), get(r, col, "city"), get(r, col, "state"), get(r, col, "zip"),
                    created == null ? LocalDate.of(2000, 1, 1) : LocalDate.parse(created),
                    get(r, col, "true_person_id")));
        }
        return out;
    }

    private static String get(List<String> row, Map<String, Integer> col, String name) {
        Integer i = col.get(name);
        if (i == null || i >= row.size()) return null;
        String v = row.get(i);
        return v == null || v.isEmpty() ? null : v;
    }

    static List<List<String>> parse(String text) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < text.length() && text.charAt(i + 1) == '"') {
                    cell.append('"');
                    i++;
                } else if (c == '"') {
                    quoted = false;
                } else {
                    cell.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',') {
                row.add(cell.toString());
                cell.setLength(0);
            } else if (c == '\n') {
                row.add(cell.toString());
                cell.setLength(0);
                rows.add(row);
                row = new ArrayList<>();
            } else if (c != '\r') {
                cell.append(c);
            }
        }
        if (!cell.isEmpty() || !row.isEmpty()) {
            row.add(cell.toString());
            rows.add(row);
        }
        return rows;
    }

    private static String escape(String v) {
        if (v == null) return "";
        if (v.contains(",") || v.contains("\"") || v.contains("\n")) return "\"" + v.replace("\"", "\"\"") + "\"";
        return v;
    }
}
