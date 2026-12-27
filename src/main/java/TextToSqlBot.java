import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.cdimascio.dotenv.Dotenv;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Statement;
import java.time.Duration;
import java.util.regex.Pattern;

public class TextToSqlBot extends JFrame {
    private static final Dotenv DOTENV = Dotenv.configure().ignoreIfMissing().load();
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(20))
            .build();

    private static String requiredConfig(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            value = DOTENV.get(name);
        }
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing required configuration: " + name);
        }
        return value;
    }

    private static String optionalConfig(String name, String defaultValue) {
        String value = System.getenv(name);
        if (value == null) {
            value = DOTENV.get(name);
        }
        return value == null ? defaultValue : value;
    }

    private static final String DB_URL = optionalConfig(
            "DB_URL", "jdbc:mysql://localhost:3306/Students");
    private static final String DB_USER = requiredConfig("DB_USER");
    private static final String DB_PASS = optionalConfig("DB_PASS", "");
    private static final String OPENROUTER_API_KEY = requiredConfig("OPENROUTER_API_KEY");
    private static final String OPENROUTER_MODEL = optionalConfig(
            "OPENROUTER_MODEL", "openai/gpt-oss-120b");

    private static final int MAX_ROWS = 100;
    private static final Pattern UNSAFE_SQL_TOKENS = Pattern.compile(
            "(?i)\\b(insert|update|delete|drop|alter|create|truncate|replace|grant|revoke|call|execute|" +
                    "into\\s+outfile|load_file)\\b");

    private final JTextArea chatArea = new JTextArea();
    private final JTextField inputField = new JTextField();
    private final JButton sendButton = new JButton("Ask");

    public TextToSqlBot() {
        setTitle("Java MySQL Q&A Bot");
        setSize(650, 520);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLayout(new BorderLayout(8, 8));

        chatArea.setEditable(false);
        chatArea.setLineWrap(true);
        chatArea.setWrapStyleWord(true);
        chatArea.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
        chatArea.append("System: Welcome! Ask about students, courses, or grades.\n\n");

        inputField.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
        JPanel bottomPanel = new JPanel(new BorderLayout(6, 0));
        bottomPanel.add(inputField, BorderLayout.CENTER);
        bottomPanel.add(sendButton, BorderLayout.EAST);

        add(new JScrollPane(chatArea), BorderLayout.CENTER);
        add(bottomPanel, BorderLayout.SOUTH);
        ((JPanel) getContentPane()).setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        sendButton.addActionListener(this::processUserRequest);
        inputField.addActionListener(this::processUserRequest);
    }

    private void processUserRequest(ActionEvent event) {
        String question = inputField.getText().trim();
        if (question.isEmpty()) {
            return;
        }

        appendMessage("You: " + question + "\n");
        inputField.setText("");
        setControlsEnabled(false);
        appendMessage("System: Working on your question...\n");

        SwingWorker<String, String> worker = new SwingWorker<>() {
            @Override
            protected String doInBackground() throws Exception {
                String sql = generateSql(question);if ("NOT_A_DATABASE_QUESTION".equalsIgnoreCase(sql.trim())) {
                    return "System: I can answer questions about students, courses, and grades. " +
                            "Please ask a question about that data.\n\n";
                }
                publish("System: Generated SQL -> " + sql + "\n");

                String rawResults = executeSqlAndGetResults(sql);
                String answer = generateEnglishAnswer(question, rawResults);
                return "AI: " + answer + "\n\n";
            }

            @Override
            protected void process(java.util.List<String> chunks) {
                for (String chunk : chunks) {
                    appendMessage(chunk);
                }
            }

            @Override
            protected void done() {
                try {
                    appendMessage(get());
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() == null ? ex : ex.getCause();
                    appendMessage("Error: " + safeMessage(cause) + "\n\n");
                } finally {
                    setControlsEnabled(true);
                    inputField.requestFocusInWindow();
                }
            }
        };
        worker.execute();
    }

    private void appendMessage(String text) {
        // Called on the Swing Event Dispatch Thread.
        chatArea.append(text);
        chatArea.setCaretPosition(chatArea.getDocument().getLength());
    }

    private void setControlsEnabled(boolean enabled) {
        inputField.setEnabled(enabled);
        sendButton.setEnabled(enabled);
    }

    private static String safeMessage(Throwable error) {
        String message = error.getMessage();
        return message == null || message.isBlank() ? error.getClass().getSimpleName() : message;
    }

    private String callOpenRouter(String systemPrompt, String userMessage) throws Exception {
        JsonObject payload = new JsonObject();
        payload.addProperty("model", OPENROUTER_MODEL);
        payload.addProperty("temperature", 0.0);

        JsonArray messages = new JsonArray();
        JsonObject system = new JsonObject();
        system.addProperty("role", "system");
        system.addProperty("content", systemPrompt);
        messages.add(system);

        JsonObject user = new JsonObject();
        user.addProperty("role", "user");
        user.addProperty("content", userMessage);
        messages.add(user);
        payload.add("messages", messages);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("https://openrouter.ai/api/v1/chat/completions"))
                .timeout(Duration.ofSeconds(60))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + OPENROUTER_API_KEY)
                .header("HTTP-Referer", "http://localhost")
                .header("X-Title", "Java Text-to-SQL Bot")
                .POST(HttpRequest.BodyPublishers.ofString(payload.toString()))
                .build();

        HttpResponse<String> response = HTTP_CLIENT.send(
                request, HttpResponse.BodyHandlers.ofString());
        JsonObject jsonResponse = JsonParser.parseString(response.body()).getAsJsonObject();

        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            String detail = "HTTP " + response.statusCode();
            if (jsonResponse.has("error") && jsonResponse.get("error").isJsonObject()) {
                JsonObject error = jsonResponse.getAsJsonObject("error");
                if (error.has("message")) {
                    detail += ": " + error.get("message").getAsString();
                }
            }
            throw new IllegalStateException("OpenRouter request failed: " + detail);
        }

        if (jsonResponse.has("error")) {
            throw new IllegalStateException("OpenRouter returned an error: " +
                    jsonResponse.getAsJsonObject("error").get("message").getAsString());
        }
        if (!jsonResponse.has("choices") || jsonResponse.getAsJsonArray("choices").size() == 0) {
            throw new IllegalStateException("OpenRouter returned no response choices.");
        }

        JsonObject message = jsonResponse.getAsJsonArray("choices")
                .get(0).getAsJsonObject()
                .getAsJsonObject("message");
        if (message == null || !message.has("content") || message.get("content").isJsonNull()) {
            throw new IllegalStateException("OpenRouter response did not contain message content.");
        }
        return message.get("content").getAsString().trim();
    }

    private String generateSql(String question) throws Exception {
        String schemaPrompt =
                "You generate one read-only MySQL SELECT query for a question about this database. " +
                        "Schema: students(id, name, major), courses(course_id, course_name, department), " +
                        "grades(grade_id, student_id, course_id, score). " +
                        "If the question is not answerable using this database, return exactly " +
                        "NOT_A_DATABASE_QUESTION. Otherwise return only the SQL query, with no markdown or explanation.";
        return callOpenRouter(schemaPrompt, question).trim();
    }

    private String generateEnglishAnswer(String question, String rawResults) throws Exception {
        String systemPrompt = "Answer concisely using only the database results provided. " +
                "If the results are empty, say no matching results were found.";
        String userPrompt = "Question: " + question + "\nDatabase results: " + rawResults;
        return callOpenRouter(systemPrompt, userPrompt);
    }

    private String executeSqlAndGetResults(String modelOutput) throws Exception {
        String sql = modelOutput.trim()
                .replaceFirst("(?is)^```(?:sql)?\\s*", "")
                .replaceFirst("(?is)\\s*```$", "")
                .trim();

        // Basic guard only. A read-only MySQL user is the essential database protection.
        if (!(sql.regionMatches(true, 0, "SELECT", 0, 6) ||
                sql.regionMatches(true, 0, "WITH", 0, 4))) {
            throw new IllegalArgumentException("Only SELECT queries are accepted.");
        }
        if (sql.indexOf(';') >= 0 || UNSAFE_SQL_TOKENS.matcher(sql).find() ||
                sql.contains("--") || sql.contains("/*") || sql.contains("#")) {
            throw new IllegalArgumentException("The generated SQL contains disallowed syntax.");
        }

        StringBuilder results = new StringBuilder();
        try (Connection connection = DriverManager.getConnection(DB_URL, DB_USER, DB_PASS)) {
            connection.setReadOnly(true);
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                statement.setQueryTimeout(20);
                statement.setMaxRows(MAX_ROWS);
                try (ResultSet resultSet = statement.executeQuery(sql)) {
                    ResultSetMetaData metadata = resultSet.getMetaData();
                    int columnCount = metadata.getColumnCount();
                    int rowCount = 0;

                    while (resultSet.next()) {
                        rowCount++;
                        results.append('[');
                        for (int i = 1; i <= columnCount; i++) {
                            if (i > 1) results.append(", ");
                            results.append(metadata.getColumnLabel(i)).append(": ")
                                    .append(resultSet.getString(i));
                        }
                        results.append("]\n");
                    }
                    if (rowCount == 0) {
                        return "No results found.";
                    }
                    if (rowCount >= MAX_ROWS) {
                        results.append("(Results limited to ").append(MAX_ROWS).append(" rows.)");
                    }
                }
            } finally {
                connection.rollback();
            }
        }
        return results.toString();
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new TextToSqlBot().setVisible(true));
    }
}
