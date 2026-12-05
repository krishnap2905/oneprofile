package io.oneprofile;

import io.oneprofile.api.ApiServer;
import io.oneprofile.data.Csv;
import io.oneprofile.data.SyntheticDataGenerator;
import io.oneprofile.engine.ResolutionEngine;
import io.oneprofile.eval.Evaluator;
import io.oneprofile.model.CustomerRecord;

import java.nio.file.Path;
import java.util.List;

/**
 * Command line entry point.
 *
 * <pre>
 *   java -jar oneprofile.jar run   [--records 10000] [--seed 42] [--csv data/customers.csv]
 *   java -jar oneprofile.jar serve [--port 8080]     [--records 10000] [--csv path]
 * </pre>
 */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) throws Exception {
        String cmd = args.length > 0 ? args[0] : "run";
        int records = Integer.parseInt(opt(args, "--records", "10000"));
        long seed = Long.parseLong(opt(args, "--seed", "42"));
        String csv = opt(args, "--csv", null);
        int port = Integer.parseInt(opt(args, "--port", "8080"));

        List<CustomerRecord> data = csv != null ? Csv.read(Path.of(csv))
                : new SyntheticDataGenerator(seed).generate(records);
        ResolutionEngine engine = new ResolutionEngine();
        ResolutionEngine.Stats s = engine.run(data);
        printSummary(engine, data, s);

        switch (cmd) {
            case "run" -> {
                if (csv == null) Csv.write(Path.of("data", "customers.csv"), data);
            }
            case "serve" -> new ApiServer(engine, port).start();
            default -> {
                System.err.println("Unknown command: " + cmd + " (use run or serve)");
                System.exit(2);
            }
        }
    }

    static void printSummary(ResolutionEngine engine, List<CustomerRecord> data, ResolutionEngine.Stats s) {
        System.out.printf("%nOneProfile: resolved %,d records into %,d customers in %,d ms%n",
                s.records(), s.clusters(), s.millis());
        System.out.printf("  Duplicates merged     %,d%n", s.duplicatesMerged());
        System.out.printf("  Pairs compared        %,d of %,d possible (%.2f%% avoided by blocking)%n",
                s.candidatePairs(), s.allPairs(), s.reductionRatio() * 100);
        System.out.printf("  Pending human review  %,d pairs%n", engine.reviewQueue().size());
        boolean hasTruth = data.stream().allMatch(r -> r.truePersonId() != null);
        if (hasTruth) {
            Evaluator.Report r = Evaluator.evaluate(data, engine.assignments());
            System.out.printf("%nAccuracy vs ground truth (%,d real customers)%n", r.trueCustomers());
            System.out.printf("  Precision %.1f%%   Recall %.1f%%   F1 %.1f%%   Blocking recall %.1f%%%n",
                    r.precision() * 100, r.recall() * 100, r.f1() * 100, r.blockingRecall() * 100);
        }
    }

    private static String opt(String[] args, String name, String def) {
        for (int i = 0; i < args.length - 1; i++) if (args[i].equals(name)) return args[i + 1];
        return def;
    }
}
