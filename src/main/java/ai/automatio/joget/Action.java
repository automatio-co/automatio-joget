package ai.automatio.joget;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.json.JSONArray;
import org.json.JSONObject;

/** What the tool does with its settings, without any Joget class, so that it can be tested alone. */
class Action {

    private static final long LONGEST_WAIT_MINUTES = 60;

    private final AutomatioClient client;
    private final UnaryOperator<String> settings;
    private final long lookEveryMs;
    private final Map<String, String> output = new LinkedHashMap<>();

    /** @param settings gives the value of a property of the tool, never null */
    Action(AutomatioClient client, UnaryOperator<String> settings, long lookEveryMs) {
        this.client = client;
        this.settings = settings;
        this.lookEveryMs = lookEveryMs;
    }

    /** The values to store. A problem is a value too: "status" is "failed" and "error" says why. */
    Map<String, String> run(String idempotencyKey) {
        for (String name : new String[] {"answer", "status", "error", "taskId", "link", "creditsSpent", "title", "results"}) {
            output.put(name, "");
        }
        try {
            need("apiKey", "API key");
            switch (settings.apply("action")) {
                case "startTask":
                    start(idempotencyKey);
                    break;
                case "getTask":
                    report(client.getTask(need("taskId", "Task ID")));
                    break;
                case "searchWeb":
                    search();
                    break;
                case "readPage":
                    read();
                    break;
                default:
                    runTask(idempotencyKey);
            }
        } catch (AutomatioException e) {
            output.put("status", "failed");
            output.put("error", e.getMessage());
        }
        return output;
    }

    private JSONObject start(String idempotencyKey) throws AutomatioException {
        JSONObject task = client.startTask(need("goal", "Task"), settings.apply("conversationId").trim(), settings.apply("model").trim(), idempotencyKey);
        report(task);
        return task;
    }

    private void runTask(String idempotencyKey) throws AutomatioException {
        long until = System.nanoTime() + waitMinutes() * 60_000_000_000L;
        JSONObject task = start(idempotencyKey);
        while ("running".equals(output.get("status")) && System.nanoTime() < until) {
            AutomatioClient.sleep(lookEveryMs);
            task = client.getTask(output.get("taskId"));
            report(task);
        }
    }

    private long waitMinutes() throws AutomatioException {
        String text = settings.apply("waitMinutes").trim();
        if (text.isEmpty()) {
            return 5;
        }
        try {
            return Math.max(0, Math.min(LONGEST_WAIT_MINUTES, Long.parseLong(text)));
        } catch (NumberFormatException e) {
            throw new AutomatioException("Wait up to is not a whole number: " + text);
        }
    }

    private void report(JSONObject task) {
        String taskId = task.optString("jobId", output.get("taskId"));
        String link = "https://automatio.ai/chat/" + taskId;
        String status = task.optString("status", "running");
        output.put("taskId", taskId);
        output.put("link", link);
        output.put("status", status);
        output.put("answer", task.isNull("result") ? "" : task.optString("result"));
        output.put("creditsSpent", task.isNull("creditsSpent") ? "" : task.optString("creditsSpent"));
        String error = "";
        if ("awaiting_input".equals(status)) {
            error = "The agent has a question. Answer it at " + link;
        } else if ("failed".equals(status) || "cancelled".equals(status)) {
            error = "The task ended as " + status + ". See " + link;
        } else if (task.optBoolean("resultWithheld")) {
            error = "The answer is shown in Automatio only, because the task may have used your Google data: " + link;
        } else if (!task.isNull("stoppedEarly") && !Boolean.FALSE.equals(task.opt("stoppedEarly"))) {
            error = "The task ended early (" + task.opt("stoppedEarly") + "), so the answer may not be complete.";
        }
        output.put("error", error);
    }

    private void search() throws AutomatioException {
        JSONArray found = client.search(need("query", "Search"), settings.apply("country").trim()).optJSONArray("results");
        JSONArray results = new JSONArray();
        StringBuilder text = new StringBuilder();
        for (int i = 0; found != null && i < found.length(); i++) {
            JSONObject one = found.getJSONObject(i);
            JSONObject result = new JSONObject();
            for (String key : new String[] {"title", "url", "description"}) {
                result.put(key, one.optString(key));
            }
            results.put(result);
            text.append(i == 0 ? "" : "\n\n").append(result.getString("title")).append('\n').append(result.getString("url"))
                    .append('\n').append(result.getString("description"));
        }
        output.put("results", results.toString());
        output.put("answer", text.toString());
        output.put("status", "completed");
    }

    private void read() throws AutomatioException {
        JSONObject page = client.readPage(need("url", "Page address"));
        output.put("title", page.optString("title"));
        output.put("answer", page.optString("content"));
        output.put("status", "completed");
    }

    private String need(String name, String label) throws AutomatioException {
        String value = settings.apply(name).trim();
        if (value.isEmpty()) {
            throw new AutomatioException(label + " is empty.");
        }
        return value;
    }
}
