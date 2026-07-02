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
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

public class TextToSqlBot extends JFrame {

    // --- Configuration (Replace with your actual details before running) ---
    private static final String DB_URL = "jdbc:mysql://localhost:3306/Students";
    private static final String DB_USER = System.getenv("DB_USER"); // Set your MySQL username in an environment variable
    private static final String DB_PASS = System.getenv("DB_PASS"); // Set your MySQL password in an environment variable
    private static final String OPENAI_API_KEY = System.getenv("OPENAI_API_KEY");
    // --- UI Components ---
    private JTextArea chatArea;
    private JTextField inputField;
    private JButton sendButton;

    public TextToSqlBot() {
        // 1. Setup the Swing Window
        setTitle("Java MySQL Q&A Bot");
        setSize(600, 500);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLayout(new BorderLayout());

        chatArea = new JTextArea();
        chatArea.setEditable(false);
        chatArea.setLineWrap(true);
        chatArea.setWrapStyleWord(true);
        chatArea.setFont(new Font("SansSerif", Font.PLAIN, 14));
        chatArea.append("System: Welcome! Ask me a question about students, courses, or grades.\n\n");
        JScrollPane scrollPane = new JScrollPane(chatArea);

        JPanel bottomPanel = new JPanel(new BorderLayout());
        inputField = new JTextField();
        inputField.setFont(new Font("SansSerif", Font.PLAIN, 14));
        sendButton = new JButton("Ask");

        bottomPanel.add(inputField, BorderLayout.CENTER);
        bottomPanel.add(sendButton, BorderLayout.EAST);

        add(scrollPane, BorderLayout.CENTER);
        add(bottomPanel, BorderLayout.SOUTH);

        // 2. Action Listeners
        sendButton.addActionListener((ActionEvent e) -> processUserRequest());
        inputField.addActionListener((ActionEvent e) -> processUserRequest());
    }

    private void processUserRequest() {
        String question = inputField.getText().trim();
        if (question.isEmpty()) return;

        chatArea.append("You: " + question + "\n");
        inputField.setText("");
        inputField.setEnabled(false);
        sendButton.setEnabled(false);

        // Run the pipeline in a background thread to prevent UI freezing
        new Thread(() -> {
            try {
                // Step A: Translate English to SQL
                chatArea.append("System: Translating to SQL...\n");
                String sql = generateSql(question);
                chatArea.append("System: Executed -> " + sql + "\n");

                // Step B: Execute in MySQL
                String rawDbResults = executeSqlAndGetResults(sql);

                // Step C: Translate Results back to English
                chatArea.append("System: Formulating answer...\n");
                String finalAnswer = generateEnglishAnswer(question, rawDbResults);
                
                chatArea.append("AI: " + finalAnswer + "\n\n");
            } catch (Exception ex) {
                chatArea.append("Error: " + ex.getMessage() + "\n\n");
            } finally {
                inputField.setEnabled(true);
                sendButton.setEnabled(true);
                inputField.requestFocus();
            }
        }).start();
    }

    // --- AI Integration ---
    // --- AI Integration (Updated for OpenRouter) ---
    private String callOpenAI(String systemPrompt, String userMessage) throws Exception {
        // 1. Change the model to a free OpenRouter model (e.g., Google Gemma or Meta Llama)
        String jsonPayload = String.format(
            "{\"model\": \"gpt-oss-120b\", \"messages\": [{\"role\": \"system\", \"content\": \"%s\"}, {\"role\": \"user\", \"content\": \"%s\"}], \"temperature\": 0.0}",
            systemPrompt.replace("\"", "\\\""), userMessage.replace("\"", "\\\"")
        );

        HttpClient client = HttpClient.newHttpClient();
        HttpRequest request = HttpRequest.newBuilder()
                // 2. Change the endpoint URL to OpenRouter
                .uri(URI.create("https://openrouter.ai/api/v1/chat/completions"))
                .header("Content-Type", "application/json")
                // 3. Put your OpenRouter API Key in the OPENAI_API_KEY variable at the top of the file
                .header("Authorization", "Bearer " + OPENAI_API_KEY) 
                // (Optional) OpenRouter recommends these headers so your app shows up on their leaderboard
                .header("HTTP-Referer", "http://localhost")
                .header("X-Title", "Java Text-to-SQL Bot")
                .POST(HttpRequest.BodyPublishers.ofString(jsonPayload))
                .build();

        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        JsonObject jsonResponse = JsonParser.parseString(response.body()).getAsJsonObject();
        
        if (jsonResponse.has("error")) {
            throw new RuntimeException(jsonResponse.getAsJsonObject("error").get("message").getAsString());
        }

        return jsonResponse.getAsJsonArray("choices")
                           .get(0).getAsJsonObject()
                           .getAsJsonObject("message")
                           .get("content").getAsString().trim();
    }

    private String generateSql(String question) throws Exception {
        String schemaPrompt = "You are a MySQL expert. Convert the question into a MySQL query. " +
                "Schema: student(student_id, name, major), courses(course_id, course_name, department), grades(grade_id, student_id, course_id, score). " +
                "Return ONLY the raw SQL query. No markdown, no backticks, no explanations.";
        return callOpenAI(schemaPrompt, question);
    }

    private String generateEnglishAnswer(String question, String rawResults) throws Exception {
        String prompt = "You are a helpful assistant. The user asked: '" + question + "'. " +
                "The MySQL database returned this raw data: " + rawResults + ". " +
                "Provide a natural, concise, plain English answer based on this data.";
        return callOpenAI("You synthesize database results into plain English.", prompt);
    }

    // --- Database Integration ---
    private String executeSqlAndGetResults(String sql) throws Exception {
        StringBuilder resultsBuilder = new StringBuilder();
        
        try (Connection conn = DriverManager.getConnection(DB_URL, DB_USER, DB_PASS);
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {

            ResultSetMetaData metaData = rs.getMetaData();
            int columnCount = metaData.getColumnCount();

            while (rs.next()) {
                resultsBuilder.append("[");
                for (int i = 1; i <= columnCount; i++) {
                    resultsBuilder.append(metaData.getColumnName(i)).append(": ").append(rs.getString(i));
                    if (i < columnCount) resultsBuilder.append(", ");
                }
                resultsBuilder.append("] ");
            }
            
            if (resultsBuilder.length() == 0) {
                return "No results found.";
            }
            return resultsBuilder.toString();
        }
    }

    // --- Main Runner ---
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            new TextToSqlBot().setVisible(true);
        });
    }
}
