import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
import org.postgresql.PGConnection;

// Execute the benchmark's serving feature query using session-local fixture tables.
class EvaluationReplay {
    public static void main(String[] args) throws Exception {
        try (var connection = DriverManager.getConnection("jdbc:postgresql://127.0.0.1:55434/postgres",
                 "finguard", System.getenv("PGPASSWORD"));
             var statement = connection.createStatement();
             var input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            var script = new StringBuilder();
            String line;
            while ((line = input.readLine()) != null) script.append(line).append('\n');
            String[] batches = script.toString().split("(?m)^\\\\\\.\\n", 3);
            var copy = connection.unwrap(PGConnection.class).getCopyAPI();
            var definition = batches[0];
            int accountCopy = definition.indexOf("copy accounts");
            statement.execute(definition.substring(0, accountCopy));
            load(copy, definition.substring(accountCopy));
            load(copy, batches[1]);
            String query = batches[2];
            int outputCopy = query.indexOf("copy (");
            statement.execute(query.substring(0, outputCopy));
            var output = new OutputStreamWriter(System.out, StandardCharsets.UTF_8);
            copy.copyOut(query.substring(outputCopy), output);
            output.flush();
        }
    }

    private static void load(org.postgresql.copy.CopyManager copy, String batch) throws Exception {
        int newline = batch.indexOf('\n');
        copy.copyIn(batch.substring(0, newline), new StringReader(batch.substring(newline + 1)));
    }
}
