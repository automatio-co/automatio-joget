package ai.automatio.joget;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import org.json.JSONException;
import org.json.JSONObject;

/** The few calls of the Automatio API that the tool needs. */
class AutomatioClient {

    static final String KEYS = "https://automatio.ai/integrations?tab=api-keys";
    private static final int TRIES = 4;

    private final String apiUrl;
    private final String apiKey;
    private final long pauseMs;

    AutomatioClient(String apiUrl, String apiKey, long pauseMs) {
        this.apiUrl = apiUrl;
        this.apiKey = apiKey.trim();
        this.pauseMs = pauseMs;
    }

    /** The idempotency key makes it safe to repeat this call: the same key never starts a second task. */
    JSONObject startTask(String goal, String conversationId, String model, String idempotencyKey) throws AutomatioException {
        JSONObject body = new JSONObject().put("goal", goal).put("idempotencyKey", idempotencyKey);
        if (!conversationId.isEmpty()) {
            body.put("conversationId", conversationId);
        }
        if (!model.isEmpty()) {
            body.put("model", model);
        }
        return call("POST", "/agent", body, true);
    }

    JSONObject getTask(String taskId) throws AutomatioException {
        return call("GET", "/agent/" + URLEncoder.encode(taskId, StandardCharsets.UTF_8), null, true);
    }

    JSONObject search(String query, String country) throws AutomatioException {
        JSONObject body = new JSONObject().put("query", query);
        if (!country.isEmpty()) {
            body.put("country", country.toLowerCase());
        }
        return tool("web_search", body);
    }

    JSONObject readPage(String url) throws AutomatioException {
        return tool("web_read_url", new JSONObject().put("url", url));
    }

    private JSONObject tool(String name, JSONObject body) throws AutomatioException {
        // Not repeated after a server error: the first call may have been paid.
        JSONObject answer = call("POST", "/tools/" + name, body, false);
        JSONObject data = answer.optJSONObject("data");
        if (!answer.optBoolean("success", true) || data == null) {
            throw new AutomatioException(answer.optString("error", "The answer held no data."));
        }
        return data;
    }

    private JSONObject call(String method, String path, JSONObject body, boolean safeToRepeat) throws AutomatioException {
        for (int attempt = 1;; attempt++) {
            int status;
            String text;
            try {
                HttpURLConnection connection = (HttpURLConnection) new URL(apiUrl + path).openConnection();
                connection.setRequestMethod(method);
                connection.setConnectTimeout(20_000);
                connection.setReadTimeout(180_000);
                connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty("Authorization", "Bearer " + apiKey);
                connection.setRequestProperty("Accept", "application/json");
                connection.setRequestProperty("User-Agent", "automatio-joget/" + AutomatioTool.VERSION);
                if (body != null) {
                    connection.setDoOutput(true);
                    connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                    try (OutputStream out = connection.getOutputStream()) {
                        out.write(body.toString().getBytes(StandardCharsets.UTF_8));
                    }
                }
                status = connection.getResponseCode();
                try (InputStream in = status < 400 ? connection.getInputStream() : connection.getErrorStream()) {
                    text = in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8);
                }
            } catch (IOException e) {
                if (safeToRepeat && attempt < TRIES) {
                    pause(attempt);
                    continue;
                }
                throw new AutomatioException("Could not reach Automatio: " + e.getMessage());
            }
            JSONObject answer = parse(text);
            if (status >= 200 && status < 300 && answer != null) {
                return answer;
            }
            if (attempt < TRIES && (status == 429 || (safeToRepeat && status >= 500))) {
                pause(attempt);
                continue;
            }
            throw new AutomatioException(reason(status, answer));
        }
    }

    private static JSONObject parse(String text) {
        try {
            return new JSONObject(text);
        } catch (JSONException e) {
            return null;
        }
    }

    private static String reason(int status, JSONObject answer) {
        Object said = answer == null ? null : answer.opt("error");
        if (said instanceof String && !((String) said).isEmpty()) {
            return (String) said;
        }
        switch (status) {
            case 401:
                return "The API key is wrong or was deleted. Create one at " + KEYS;
            case 402:
                return "No credits are left, or the key has reached its limit. See https://automatio.ai/pricing";
            case 403:
                return "This key may not do that. Tick \"Agent runs\" for tasks and \"Data tools\" for the other actions at " + KEYS;
            case 404:
                return "No task with this ID belongs to the key.";
            case 429:
                return "Too many calls in a short time, or the key has reached its limit for today.";
            default:
                return "The call failed on Automatio's side (" + status + "). Try again later.";
        }
    }

    private void pause(int attempt) throws AutomatioException {
        sleep(pauseMs * attempt);
    }

    static void sleep(long ms) throws AutomatioException {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AutomatioException("Joget stopped the tool while it was waiting.");
        }
    }
}
