package shared;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.channels.UnresolvedAddressException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import javax.net.ssl.SSLException;

public final class Util {
    private static final int DISCORD_MAX_LENGTH = 2000;
    private static final int HTTP_TOO_MANY_REQUESTS = 429;
    private static final int MAX_CONSOLE_BODY_LENGTH = 500;
    private static final Duration HTTP_CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration HTTP_REQUEST_TIMEOUT = Duration.ofSeconds(15);
    private static final String CRITICAL_WEBHOOK_FAILURE_MESSAGE =
            "Both very good bot and its warning webhook failed to send messages to their webhooks. This is a major problem. Please check the console logs.";
    private static volatile String webhookUrl = null;
    private static volatile String secondaryWebhookUrl = null;
    private static volatile String tertiaryWebhookUrl = null;
    private static volatile Supplier<List<Long>> criticalAlertMentionIdsProvider = null;
    private static volatile Runnable botShutdownHandler = null;
    private static volatile Runnable tertiaryRateLimitShutdownHandler = Util::defaultShutdownOnTertiaryRateLimit;
    private static final HttpClient httpMan = HttpClient.newBuilder()
            .connectTimeout(HTTP_CONNECT_TIMEOUT)
            .build();
    private static final String HPlaptops = "Hinge Problems"; // This was very necessary

    private static final String const_noUrl = "Can't log to webhook: no URL";

    private static final AtomicBoolean hasSentMissingUrlMsg = new AtomicBoolean(false);
    private static final AtomicBoolean tertiaryRateLimitShutdownTriggered = new AtomicBoolean(false);

    public static void loadWebhookUrl() {
        loadWebhookUrl(Path.of("webhook.txt"));
    }

    public static void loadWebhookUrl(final Path file) {
        webhookUrl = null;
        secondaryWebhookUrl = null;
        tertiaryWebhookUrl = null;
        hasSentMissingUrlMsg.set(false);
        tertiaryRateLimitShutdownTriggered.set(false);
        try {
            if (!Files.exists(file)) {
                IO.println("(Warning) Webhook URL file doesn't exist");
                return;
            }
            final List<String> urls = Files.readAllLines(file).stream()
                    .map(Util::stripUtf8Bom)
                    .map(String::trim)
                    .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                    .toList();

            if (urls.isEmpty()) {
                System.err.println("Malformed webhook URL and HP laptops have " + HPlaptops); // This was also very necessary
                return;
            }

            final String primaryCandidate = urls.get(0);
            if (isValidWebhookUrl(primaryCandidate)) {
                webhookUrl = primaryCandidate;
            } else {
                System.err.println("Malformed webhook URL and HP laptops have " + HPlaptops); // This was also very necessary
            }

            if (urls.size() >= 2) {
                final String secondaryCandidate = urls.get(1);
                if (isValidWebhookUrl(secondaryCandidate)) {
                    secondaryWebhookUrl = secondaryCandidate;
                } else {
                    System.err.println("Malformed secondary webhook URL and HP laptops have " + HPlaptops);
                }
            }

            if (urls.size() >= 3) {
                final String tertiaryCandidate = urls.get(2);
                if (isValidWebhookUrl(tertiaryCandidate)) {
                    tertiaryWebhookUrl = tertiaryCandidate;
                } else {
                    System.err.println("Malformed tertiary webhook URL and HP laptops have " + HPlaptops);
                }
            }
        } catch (final Throwable t) {
            handleThrowable(new WebhookThrowable(t.getMessage(), t));
        }
    }

    public static void setCriticalAlertMentionIdsProvider(final Supplier<List<Long>> provider) {
        criticalAlertMentionIdsProvider = provider;
    }

    public static void setBotShutdownHandler(final Runnable handler) {
        botShutdownHandler = handler;
        if (handler != null && tertiaryRateLimitShutdownTriggered.get()) {
            try {
                handler.run();
            } catch (final Throwable t) {
                System.err.println("Tertiary webhook failed: error while shutting down bot: " + describeThrowable(t));
            }
        }
    }

    public static boolean isTertiaryRateLimitShutdownTriggered() {
        return tertiaryRateLimitShutdownTriggered.get();
    }

    private static String stripUtf8Bom(final String line) {
        if (line != null && !line.isEmpty() && line.charAt(0) == '\uFEFF') {
            return line.substring(1);
        }
        return line;
    }

    static boolean isValidWebhookUrl(final String url) {
        if (url == null) {
            return false;
        }
        final boolean validPrefix = url.startsWith("https://discord.com/api/webhooks/")
                || url.startsWith("https://ptb.discord.com/api/webhooks/")
                || url.startsWith("https://canary.discord.com/api/webhooks/");
        if (!validPrefix) {
            return false;
        }
        try {
            final URI uri = URI.create(url);
            final String path = uri.getRawPath();
            if (path == null || !path.startsWith("/api/webhooks/")) {
                return false;
            }
            final String remainder = path.substring("/api/webhooks/".length());
            final String[] segments = remainder.split("/", -1);
            if (segments.length != 2 || segments[0].isEmpty() || segments[1].isEmpty()) {
                return false;
            }
            for (int i = 0; i < segments[0].length(); i++) {
                if (!Character.isDigit(segments[0].charAt(i))) {
                    return false;
                }
            }
            return true;
        } catch (final IllegalArgumentException e) {
            return false;
        }
    }

    static String getWebhookUrl() {
        return webhookUrl;
    }

    static String getSecondaryWebhookUrl() {
        return secondaryWebhookUrl;
    }

    static String getTertiaryWebhookUrl() {
        return tertiaryWebhookUrl;
    }

    static void setWebhookUrlsForTesting(final String primary, final String secondary) {
        setWebhookUrlsForTesting(primary, secondary, null);
    }

    static void setWebhookUrlsForTesting(final String primary, final String secondary, final String tertiary) {
        webhookUrl = primary;
        secondaryWebhookUrl = secondary;
        tertiaryWebhookUrl = tertiary;
        hasSentMissingUrlMsg.set(false);
        tertiaryRateLimitShutdownTriggered.set(false);
    }

    static void setTertiaryRateLimitShutdownHandlerForTesting(final Runnable handler) {
        tertiaryRateLimitShutdownHandler = handler == null ? Util::defaultShutdownOnTertiaryRateLimit : handler;
        tertiaryRateLimitShutdownTriggered.set(false);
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

    private static HttpRequest buildRequest(final String targetUrl, final String message) {
        final String escapedMessage = escapeJson(truncateForDiscord(message));
        final String json = "{\"content\": \"" + escapedMessage + "\"}";
        return HttpRequest.newBuilder()
                .uri(URI.create(targetUrl))
                .timeout(HTTP_REQUEST_TIMEOUT)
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

    static String formatWebhookStatusError(final int statusCode, final String consoleMessage) {
        return switch (statusCode) {
            case 400 -> "very good bot failed to send a message to the webhook. The request was rejected by Discord (400 Bad Request).";
            case 401 -> "very good bot failed to send a message to the webhook. The webhook token is invalid or unauthorized (401 Unauthorized).";
            case 403 -> "very good bot failed to send a message to the webhook. Access to the webhook is forbidden (403 Forbidden).";
            case 404 -> "very good bot failed to send a message to the webhook. The webhook was not found (404 Not Found).";
            case 408 -> "very good bot failed to send a message to the webhook. The request to Discord timed out (408 Request Timeout).";
            case 413 -> "very good bot failed to send a message to the webhook. The message payload was too large (413 Payload Too Large).";
            case 429 -> "very good bot failed to send a message to the webhook. The webhook is rate limited.";
            case 500 -> "very good bot failed to send a message to the webhook. Discord encountered an internal server error (500 Internal Server Error).";
            case 502 -> "very good bot failed to send a message to the webhook. Discord returned a bad gateway error (502 Bad Gateway).";
            case 503 -> "very good bot failed to send a message to the webhook. Discord is temporarily unavailable (503 Service Unavailable).";
            case 504 -> "very good bot failed to send a message to the webhook. Discord's gateway timed out (504 Gateway Timeout).";
            default -> consoleMessage;
        };
    }

    static String formatWebhookExceptionError(final Throwable error, final String consoleMessage) {
        if (hasCauseOfType(error, HttpTimeoutException.class, SocketTimeoutException.class, TimeoutException.class)) {
            return "very good bot failed to send a message to the webhook. The connection to Discord timed out.";
        }
        if (hasCauseOfType(error, UnknownHostException.class, UnresolvedAddressException.class)) {
            return "very good bot failed to send a message to the webhook. Could not resolve Discord's host (DNS or network error).";
        }
        if (hasCauseOfType(error, SSLException.class)) {
            return "very good bot failed to send a message to the webhook. An SSL/TLS error occurred while connecting to Discord.";
        }
        if (hasCauseOfType(error, ConnectException.class, NoRouteToHostException.class)) {
            return "very good bot failed to send a message to the webhook. Could not connect to Discord.";
        }
        return consoleMessage;
    }

    @SafeVarargs
    private static boolean hasCauseOfType(final Throwable error, final Class<? extends Throwable>... types) {
        Throwable current = error;
        int depth = 0;
        while (current != null && depth < 16) {
            for (final Class<? extends Throwable> type : types) {
                if (type.isInstance(current)) {
                    return true;
                }
            }
            final Throwable next = current.getCause();
            if (next == current) {
                break;
            }
            current = next;
            depth++;
        }
        return false;
    }

    private static Throwable unwrapThrowable(final Throwable error) {
        Throwable current = error;
        int depth = 0;
        while (current != null
                && (current instanceof CompletionException || current instanceof ExecutionException)
                && current.getCause() != null
                && current.getCause() != current
                && depth < 16) {
            current = current.getCause();
            depth++;
        }
        return current;
    }

    private static String describeThrowable(final Throwable error) {
        if (error == null) {
            return "Unknown error";
        }
        final Throwable cause = unwrapThrowable(error);
        final String message = cause.getMessage();
        if (message != null && !message.isBlank()) {
            return sanitizeConsoleText(message, MAX_CONSOLE_BODY_LENGTH);
        }
        return cause.getClass().getSimpleName();
    }

    private static String sanitizeConsoleText(final String input, final int maxLength) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        final String singleLine = input.replaceAll("\\R+", " ").trim();
        if (singleLine.length() <= maxLength) {
            return singleLine;
        }
        int end = Math.max(0, maxLength - 3);
        if (end > 0 && Character.isHighSurrogate(singleLine.charAt(end - 1))) {
            end--;
        }
        return singleLine.substring(0, end) + "...";
    }

    public static String truncateForDiscord(final String message) {
        if (message == null || message.length() <= DISCORD_MAX_LENGTH) {
            return message == null ? "" : message;
        }
        int end = DISCORD_MAX_LENGTH - 3;
        if (Character.isHighSurrogate(message.charAt(end - 1))) {
            end--;
        }
        return message.substring(0, end) + "...";
    }

    static String buildTertiaryWebhookMessage() {
        final Supplier<List<Long>> provider = criticalAlertMentionIdsProvider;
        if (provider == null) {
            return CRITICAL_WEBHOOK_FAILURE_MESSAGE;
        }
        final List<Long> mentionIds;
        try {
            mentionIds = provider.get();
        } catch (final Throwable t) {
            return CRITICAL_WEBHOOK_FAILURE_MESSAGE;
        }
        if (mentionIds == null || mentionIds.isEmpty()) {
            return CRITICAL_WEBHOOK_FAILURE_MESSAGE;
        }
        final Set<Long> uniqueIds = new LinkedHashSet<>();
        final StringBuilder sb = new StringBuilder(CRITICAL_WEBHOOK_FAILURE_MESSAGE);
        for (final Long userId : mentionIds) {
            if (userId != null && userId > 0 && uniqueIds.add(userId)) {
                sb.append(" <@").append(userId).append('>');
            }
        }
        return sb.toString();
    }

    private static void defaultShutdownOnTertiaryRateLimit() {
        final Thread shutdownThread = new Thread(() -> {
            final Runnable handler = botShutdownHandler;
            if (handler != null) {
                try {
                    handler.run();
                } catch (final Throwable t) {
                    System.err.println("Tertiary webhook failed: error while shutting down bot: " + describeThrowable(t));
                }
            }
            System.exit(1);
        }, "tertiary-rate-limit-shutdown");
        shutdownThread.setDaemon(false);
        shutdownThread.start();
    }

    private static void handleTertiaryRateLimit() {
        if (!tertiaryRateLimitShutdownTriggered.compareAndSet(false, true)) {
            return;
        }
        System.err.println("Tertiary webhook failed: rate limited (429). Shutting down the bot.");
        final Runnable handler = tertiaryRateLimitShutdownHandler;
        if (handler != null) {
            handler.run();
        }
    }

    private static void sendToTertiaryWebhookSync() {
        if (tertiaryRateLimitShutdownTriggered.get()) {
            return;
        }
        final String criticalUrl = tertiaryWebhookUrl;
        if (criticalUrl == null) {
            return;
        }
        try {
            final HttpRequest request = buildRequest(criticalUrl, truncateForDiscord(buildTertiaryWebhookMessage()));
            final HttpResponse<String> response = httpMan.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400) {
                System.err.println("Tertiary webhook failed with status " + response.statusCode() + ": " + sanitizeConsoleText(response.body(), MAX_CONSOLE_BODY_LENGTH));
                if (response.statusCode() == HTTP_TOO_MANY_REQUESTS) {
                    handleTertiaryRateLimit();
                }
            }
        } catch (final Throwable t) {
            if (t instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            System.err.println("Tertiary webhook failed: " + describeThrowable(t));
        }
    }

    private static CompletableFuture<Void> sendToTertiaryWebhookAsync() {
        if (tertiaryRateLimitShutdownTriggered.get()) {
            return CompletableFuture.completedFuture(null);
        }
        final String criticalUrl = tertiaryWebhookUrl;
        if (criticalUrl == null) {
            return CompletableFuture.completedFuture(null);
        }
        try {
            final HttpRequest request = buildRequest(criticalUrl, truncateForDiscord(buildTertiaryWebhookMessage()));
            return httpMan.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                    .handle((res, err) -> {
                        if (err != null) {
                            System.err.println("Tertiary webhook failed: " + describeThrowable(err));
                        } else if (res != null && res.statusCode() >= 400) {
                            System.err.println("Tertiary webhook failed with status " + res.statusCode() + ": " + sanitizeConsoleText(res.body(), MAX_CONSOLE_BODY_LENGTH));
                            if (res.statusCode() == HTTP_TOO_MANY_REQUESTS) {
                                handleTertiaryRateLimit();
                            }
                        }
                        return null;
                    });
        } catch (final Throwable t) {
            System.err.println("Tertiary webhook failed: " + describeThrowable(t));
            return CompletableFuture.completedFuture(null);
        }
    }

    private static void sendToSecondaryWebhookSync(final String message) {
        if (message == null || message.isBlank()) {
            return;
        }
        final String fallbackUrl = secondaryWebhookUrl;
        if (fallbackUrl == null) {
            sendToTertiaryWebhookSync();
            return;
        }
        try {
            final HttpRequest request = buildRequest(fallbackUrl, truncateForDiscord(message));
            final HttpResponse<String> response = httpMan.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400) {
                System.err.println("Secondary webhook failed with status " + response.statusCode() + ": " + sanitizeConsoleText(response.body(), MAX_CONSOLE_BODY_LENGTH));
                sendToTertiaryWebhookSync();
            }
        } catch (final Throwable t) {
            if (t instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            System.err.println("Secondary webhook failed: " + describeThrowable(t));
            sendToTertiaryWebhookSync();
        }
    }

    private static CompletableFuture<Void> sendToSecondaryWebhookAsync(final String message) {
        if (message == null || message.isBlank()) {
            return CompletableFuture.completedFuture(null);
        }
        final String fallbackUrl = secondaryWebhookUrl;
        if (fallbackUrl == null) {
            return sendToTertiaryWebhookAsync();
        }
        try {
            final HttpRequest request = buildRequest(fallbackUrl, truncateForDiscord(message));
            return httpMan.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                    .handle((res, err) -> {
                        if (err != null) {
                            System.err.println("Secondary webhook failed: " + describeThrowable(err));
                            return sendToTertiaryWebhookAsync();
                        } else if (res != null && res.statusCode() >= 400) {
                            System.err.println("Secondary webhook failed with status " + res.statusCode() + ": " + sanitizeConsoleText(res.body(), MAX_CONSOLE_BODY_LENGTH));
                            return sendToTertiaryWebhookAsync();
                        }
                        return CompletableFuture.<Void>completedFuture(null);
                    })
                    .thenCompose(future -> future);
        } catch (final Throwable t) {
            System.err.println("Secondary webhook failed: " + describeThrowable(t));
            return sendToTertiaryWebhookAsync();
        }
    }

    public static CompletableFuture<Void> reportWebhookErrorAsync(final String consoleMessage, final Throwable error) {
        final String fallbackMessage = formatWebhookExceptionError(error, consoleMessage);
        return sendToSecondaryWebhookAsync(fallbackMessage);
    }

    public static void webhookLogSync(final String message) {
        if (message == null || message.isEmpty() || tertiaryRateLimitShutdownTriggered.get()) {
            return;
        }
        final String targetUrl = webhookUrl;
        if (targetUrl == null) {
            if (hasSentMissingUrlMsg.compareAndSet(false, true)) {
                System.err.println(const_noUrl);
                sendToSecondaryWebhookSync("very good bot failed to send a message to the webhook. The primary webhook URL is missing or invalid.");
            }
            return;
        }
        try {
            final HttpRequest request = buildRequest(targetUrl, message);
            final HttpResponse<String> response = httpMan.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400) {
                final String consoleError = "Sync webhook failed with status " + response.statusCode() + ": " + sanitizeConsoleText(response.body(), MAX_CONSOLE_BODY_LENGTH);
                System.err.println(consoleError);
                sendToSecondaryWebhookSync(formatWebhookStatusError(response.statusCode(), consoleError));
            }
        } catch (final Throwable t) {
            if (t instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            final String consoleError = "Sync webhook failed: " + describeThrowable(t);
            System.err.println(consoleError);
            sendToSecondaryWebhookSync(formatWebhookExceptionError(t, consoleError));
        }
    }

    public static void logAsync(final String message) {
        logAsyncWithFuture(message);
    }

    public static CompletableFuture<Void> logAsyncWithFuture(final String message) {
        if (message == null || message.isEmpty() || tertiaryRateLimitShutdownTriggered.get()) {
            return CompletableFuture.completedFuture(null);
        }
        final String targetUrl = webhookUrl;
        if (targetUrl == null) {
            if (hasSentMissingUrlMsg.compareAndSet(false, true)) {
                System.err.println(const_noUrl);
                return sendToSecondaryWebhookAsync("very good bot failed to send a message to the webhook. The primary webhook URL is missing or invalid.");
            }
            return CompletableFuture.completedFuture(null);
        }
        try {
            final HttpRequest request = buildRequest(targetUrl, message);
            return httpMan.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                    .handle((res, err) -> {
                        if (err != null) {
                            final String consoleError = "Async webhook failed: " + describeThrowable(err);
                            System.err.println(consoleError);
                            return sendToSecondaryWebhookAsync(formatWebhookExceptionError(err, consoleError));
                        } else if (res != null && res.statusCode() >= 400) {
                            final String consoleError = "Async webhook failed with status " + res.statusCode() + ": " + sanitizeConsoleText(res.body(), MAX_CONSOLE_BODY_LENGTH);
                            System.err.println(consoleError);
                            return sendToSecondaryWebhookAsync(formatWebhookStatusError(res.statusCode(), consoleError));
                        }
                        return CompletableFuture.<Void>completedFuture(null);
                    })
                    .thenCompose(future -> future);
        } catch (final Throwable t) {
            final String consoleError = "Async webhook failed: " + describeThrowable(t);
            System.err.println(consoleError);
            return sendToSecondaryWebhookAsync(formatWebhookExceptionError(t, consoleError));
        }
    }

    private static final class WebhookThrowable extends RuntimeException {
        private WebhookThrowable(final String err, final Throwable cause) {
            super(err, cause);
        }
    }
}
