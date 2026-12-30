package ai.automatio.joget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class ActionTest {

    private HttpServer server;
    private final Deque<Object[]> answers = new ArrayDeque<>();
    private final List<String> calls = new ArrayList<>();
    private final List<JSONObject> bodies = new ArrayList<>();
    private String authorization;

    @Before
    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            calls.add(exchange.getRequestMethod() + " " + exchange.getRequestURI());
            authorization = exchange.getRequestHeaders().getFirst("Authorization");
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            bodies.add(body.isEmpty() ? new JSONObject() : new JSONObject(body));
            Object[] answer = answers.size() > 1 ? answers.poll() : answers.peek();
            byte[] bytes = answer[1].toString().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders((Integer) answer[0], bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    @After
    public void stop() {
        server.stop(0);
    }

    private void answer(int status, String body) {
        answers.add(new Object[] {status, body});
    }

    private Map<String, String> run(String... settings) {
        Map<String, String> values = new java.util.HashMap<>(Map.of("apiKey", "test-key"));
        for (int i = 0; i < settings.length; i += 2) {
            values.put(settings[i], settings[i + 1]);
        }
        AutomatioClient client = new AutomatioClient("http://127.0.0.1:" + server.getAddress().getPort(), " test-key ", 1);
        return new Action(client, name -> values.getOrDefault(name, ""), 1).run("joget-1");
    }

    @Test
    public void runsATaskAndWaits() {
        answer(202, "{\"jobId\":\"t1\",\"status\":\"running\"}");
        answer(200, "{\"jobId\":\"t1\",\"status\":\"running\",\"result\":null}");
        answer(200, "{\"jobId\":\"t1\",\"status\":\"completed\",\"result\":\"Zürich\",\"creditsSpent\":12}");
        Map<String, String> out = run("action", "runTask", "goal", "Where is \"ETH\"?\nCity only.");
        assertEquals("completed", out.get("status"));
        assertEquals("Zürich", out.get("answer"));
        assertEquals("12", out.get("creditsSpent"));
        assertEquals("https://automatio.ai/chat/t1", out.get("link"));
        assertEquals("", out.get("error"));
        assertEquals(List.of("POST /agent", "GET /agent/t1", "GET /agent/t1"), calls);
        assertEquals("Where is \"ETH\"?\nCity only.", bodies.get(0).getString("goal"));
        assertEquals("joget-1", bodies.get(0).getString("idempotencyKey"));
        assertFalse(bodies.get(0).has("conversationId"));
        assertEquals("Bearer test-key", authorization);
    }

    @Test
    public void goesOnWhenTheTaskTakesLonger() {
        answer(202, "{\"jobId\":\"t1\",\"status\":\"running\"}");
        Map<String, String> out = run("action", "runTask", "goal", "x", "waitMinutes", "0");
        assertEquals("running", out.get("status"));
        assertEquals("t1", out.get("taskId"));
        assertEquals(1, calls.size());
    }

    @Test
    public void startsATaskWithoutWaitingAndReadsItLater() {
        answer(202, "{\"jobId\":\"t2\",\"status\":\"running\"}");
        answer(200, "{\"jobId\":\"t2\",\"status\":\"awaiting_input\",\"result\":\"Which one?\"}");
        assertEquals("running", run("action", "startTask", "goal", "x", "conversationId", "t0", "model", "m").get("status"));
        assertEquals("t0", bodies.get(0).getString("conversationId"));
        Map<String, String> out = run("action", "getTask", "taskId", "t2");
        assertEquals("Which one?", out.get("answer"));
        assertTrue(out.get("error").contains("has a question"));
    }

    @Test
    public void repeatsATaskStartButNotAPaidSearch() {
        answer(502, "<html>");
        answer(202, "{\"jobId\":\"t3\",\"status\":\"running\"}");
        assertEquals("t3", run("action", "startTask", "goal", "x").get("taskId"));
        calls.clear();
        answers.clear();
        answer(502, "<html>");
        Map<String, String> out = run("action", "searchWeb", "query", "x");
        assertEquals("failed", out.get("status"));
        assertEquals("The call failed on Automatio's side (502). Try again later.", out.get("error"));
        assertEquals(1, calls.size());
    }

    @Test
    public void saysWhyItFailed() {
        answer(401, "{}");
        assertTrue(run("action", "runTask", "goal", "x").get("error").startsWith("The API key is wrong"));
        assertEquals("API key is empty.", run("action", "runTask", "goal", "x", "apiKey", "").get("error"));
        assertEquals("Task is empty.", run("action", "runTask", "goal", "  ").get("error"));
        answers.clear();
        answer(402, "{\"error\":\"No credits left.\"}");
        assertEquals("No credits left.", run("action", "readPage", "url", "https://x.test").get("error"));
        answers.clear();
        answer(200, "{\"jobId\":\"t\",\"status\":\"cancelled\"}");
        assertEquals("The task ended as cancelled. See https://automatio.ai/chat/t", run("action", "getTask", "taskId", "t").get("error"));
        answers.clear();
        answer(200, "{\"jobId\":\"t\",\"status\":\"completed\",\"result\":null,\"resultWithheld\":true}");
        assertTrue(run("action", "getTask", "taskId", "t").get("error").contains("shown in Automatio only"));
        answers.clear();
        answer(200, "{\"jobId\":\"t\",\"status\":\"completed\",\"result\":\"a\",\"stoppedEarly\":\"budget\"}");
        assertTrue(run("action", "getTask", "taskId", "t").get("error").contains("ended early (budget)"));
    }

    @Test
    public void searchesAndReads() {
        answer(200, "{\"success\":true,\"data\":{\"results\":[{\"title\":\"A\",\"url\":\"https://a.test\",\"description\":\"d\",\"content\":\"long\"},{\"title\":\"B\",\"url\":\"https://b.test\"}]}}");
        Map<String, String> out = run("action", "searchWeb", "query", "q", "country", "DE");
        assertEquals("de", bodies.get(0).getString("country"));
        assertEquals("A\nhttps://a.test\nd\n\nB\nhttps://b.test\n", out.get("answer"));
        assertEquals("B", new JSONArray(out.get("results")).getJSONObject(1).getString("title"));
        answers.clear();
        answer(200, "{\"success\":true,\"data\":{\"title\":\"T\",\"content\":\"text\"}}");
        out = run("action", "readPage", "url", "https://a.test");
        assertEquals("T", out.get("title"));
        assertEquals("text", out.get("answer"));
        answers.clear();
        answer(200, "{\"success\":false,\"error\":\"Page not found\"}");
        assertEquals("Page not found", run("action", "readPage", "url", "https://a.test").get("error"));
    }
}
