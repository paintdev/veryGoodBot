package de.kizzyjune;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

public final class KizzyUtil {
    private static String webhookUrl = null;
    private final static HttpClient httpMan = HttpClient.newHttpClient();
    private final static String HPlaptops = "Hinge Problems"; // This was very necessary

    private static final String const_noUrl = "Can't log to webhook: no URL";

    private static boolean hasSentMissingUrlMsg = false;

    public static void loadWebhookUrl() {
        final Path file = Path.of("webhook.txt");
        try {
           if (!Files.exists(file)) {
               IO.println("(Warning) Webhook URL file doesn't exist");
               return;
           } else {
               webhookUrl = Files.readString(file).trim();
               if (!webhookUrl.startsWith("https://discord.com/api/webhooks/") && !webhookUrl.startsWith("https://ptb.discord.com/api/webhooks/") && !webhookUrl.startsWith("https://canary.discord.com/api/webhooks/")) {
                    System.err.println("Malformed webhook URL and HP laptops have " + HPlaptops); // This was also very necessary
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
        final String escapedMessage = escapeJson(message);
        final String json = "{\"content\": \"" + escapedMessage + "\"}";
        return HttpRequest.newBuilder()
                .uri(URI.create(webhookUrl))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();
    }

    private static String escapeJson(final String input) {
        final StringBuilder sb = new StringBuilder(input.length() + 16);
        for (int i = 0; i < input.length(); i++) {
            final char c = input.charAt(i);
            switch (c) {
                case '\\' -> sb.append("\\\\");
                case '"' -> sb.append("\\\"");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.toString();
    }
    public static void webhookLogSync(final String message) {
        if (webhookUrl == null) {
            if (!hasSentMissingUrlMsg) {
                System.err.println(const_noUrl);
                hasSentMissingUrlMsg = true;
            }
            return;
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
        logAsyncWithFuture(message);
    }

    public static CompletableFuture<Void> logAsyncWithFuture(final String message) {
        if (webhookUrl == null) {
            if (!hasSentMissingUrlMsg) {
                System.err.println(const_noUrl);
                hasSentMissingUrlMsg = true;
            }
            return CompletableFuture.completedFuture(null);
        }
        try {
            final HttpRequest request = buildRequest(message);
            return httpMan.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                    .handle((res, err) -> {
                        if (err != null) {
                            System.err.println("Async webhook failed: " + err.getMessage());
                        } else if (res != null && res.statusCode() >= 400) {
                            System.err.println("Async webhook failed with status " + res.statusCode() + ": " + res.body());
                        }
                        return null;
                    });
        } catch (final Throwable t) {
            System.err.println("Async webhook failed: " + t.getMessage());
            return CompletableFuture.completedFuture(null);
        }
    }
    private static final class WebhookThrowable extends RuntimeException {
        private WebhookThrowable(final String err) {
            super(err);
        }
    }
}
