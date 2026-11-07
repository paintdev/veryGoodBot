package de.kizzyjune;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;

public final class KizzyUtil {
    private static String webhookUrl = null;
    private final static HttpClient httpMan = HttpClient.newHttpClient();

    private static final String const_noUrl = "Can't log to webhook: no URL";

    private static boolean hasSentMissingUrlMsg = false;

    public static void loadWebhookUrl() {
        final Path file = Path.of("webhook.txt");
        try {
           if (!Files.exists(file)) {
               IO.println("(Warning) Webhook URL file doesn't exist");
               return;
           } else {
               webhookUrl = Files.readString(file);
               if (!webhookUrl.startsWith("https://discord.com/api/webhooks/")) {
                    System.err.println("Malformed webhook URL");
                    webhookUrl = null;
               }
           }
        } catch (final Throwable t) {
            handleThrowable(new WebhookThrowable(t.getMessage()));
        }
    }
    public static void handleThrowable(final Throwable t) {
      final StringBuilder crashSb = new StringBuilder();
      crashSb.append("Something went wrong\n");
      String type;
      final boolean isErr = t instanceof Error;
      if (isErr || t instanceof Exception) {
          type = isErr ? "error" : "exception";
      } else {
          type = "throwable";
      }
      crashSb.append("Type: " + type + "\n");
      final StringWriter crashSw = new StringWriter();
      final PrintWriter crashPw = new PrintWriter(crashSw);
      t.printStackTrace(crashPw);
      crashSb.append(crashSw);
      if (webhookUrl != null) {
        webhookLogSync(crashSb.toString());
      } else {
        if (!t.getClass().equals(WebhookThrowable.class)) {
            System.err.println(const_noUrl);
        } else {
            System.err.println(crashSb);
            System.exit(1);
        }
      }
      System.err.println(crashSb);
      System.exit(1);
    }

    private static HttpRequest buildRequest(final String message) {
        final String escapedMessage = message
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
        final String json = "{\"content\": \"" + escapedMessage + "\"}";
        return HttpRequest.newBuilder()
                .uri(URI.create(webhookUrl))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();
    }
    public static void webhookLogSync(final String message) {
        if (webhookUrl == null && !hasSentMissingUrlMsg) {
            System.err.println(const_noUrl);
            hasSentMissingUrlMsg = true;
        }
        try {
            final HttpRequest request = buildRequest(message);
            final HttpResponse<String> response = httpMan.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400) {
                System.err.println("Sync webhook failed with status " + response.statusCode() + ": " + response.body());
            }
        } catch (final Throwable t) {
            handleThrowable(t);
        }
    }
    public static void logAsync(final String message) {
        if (webhookUrl == null && !hasSentMissingUrlMsg) {
            System.err.println(const_noUrl);
            hasSentMissingUrlMsg = true;
        }
        try {
            final HttpRequest request = buildRequest(message);
            httpMan.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                    .whenComplete((res, err) -> {
                        if (res != null && res.statusCode() >= 400) {
                            System.err.println("Async webhook failed with status " + res.statusCode() + ": " + res.body());
                        }
                    });
        } catch (final Throwable t) {
            handleThrowable(t);
        }
    }
    private static final class WebhookThrowable extends RuntimeException {
        private WebhookThrowable(final String err) {
            super(err);
        }
    }
}
