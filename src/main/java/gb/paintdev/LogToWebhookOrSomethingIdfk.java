package gb.paintdev;

import shared.Util;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

public class LogToWebhookOrSomethingIdfk {

    private static final int DISCORD_MAX_LENGTH = 2000;
    private static final String CODEBLOCK_PREFIX = "```ansi\n";
    private static final String CODEBLOCK_SUFFIX = "\n```";
    private static final int MAX_CONTENT_LENGTH =
            DISCORD_MAX_LENGTH - CODEBLOCK_PREFIX.length() - CODEBLOCK_SUFFIX.length();
    private static final String ANSI_ERROR = "\u001B[38;2;222;64;64m";
    private static final String ANSI_WARNING = "\u001B[38;2;255;216;0m";
    private static final String ANSI_RESET = "\u001B[0m";
    private static final long SEND_INTERVAL_MS = 1000L;
    private static final long SEND_INTERVAL_NANOS = TimeUnit.MILLISECONDS.toNanos(SEND_INTERVAL_MS);
    private static final long SYNC_FLUSH_TIMEOUT_SECONDS = 5L;
    private static final int MAX_SHUTDOWN_BATCHES = 10;
    private static final int MAX_PENDING_MESSAGES = 1000;
    private static final PrintStream ORIGINAL_OUT = System.out;
    private static final PrintStream ORIGINAL_ERR = System.err;

    private static final Pattern WARNING_PATTERN = Pattern.compile(
            "(?i)^\\s*(?:\\(warning\\)|\\[warn(?:ing)?]|warn(?:ing)?:|slf4j\\(w\\):)"
                    + "|(?i)(?:^|\\s|\\])(?:\\[warn(?:ing)?]|\\(warning\\)|warn(?:ing)?:)(?:\\s|$)"
                    + "|(?i)\\]\\s+warn\\s+"
    );

    private static final Pattern ERROR_PATTERN = Pattern.compile(
            "(?i)^\\s*(?:\\(error\\)|\\[err(?:or)?]|\\[fatal]|\\[severe]|(?:error|fatal|severe):|slf4j\\(e\\):|exception in thread|caused by:|suppressed:)"
                    + "|(?i)(?:^|\\s|\\])(?:\\[err(?:or)?]|\\[fatal]|\\[severe]|\\(error\\)|(?:error|fatal|severe):)(?:\\s|$)"
                    + "|(?i)\\]\\s+(?:error|fatal|severe)\\s+"
                    + "|^\\s*at\\s+[\\w.$<>/]+\\(.*\\)$"
                    + "|^\\s*\\.\\.\\.\\s+\\d+\\s+more$"
                    + "|^\\s*[\\w.$]+(?:Exception|Error|Throwable)(?::.*)?$"
    );

    private static final AtomicBoolean SHUTDOWN_HOOK_REGISTERED = new AtomicBoolean(false);
    private static volatile CustomOutputStream activeDestination;

    public static void setupRedirection() {
        setupRedirection(new CustomOutputStream());
    }

    public static synchronized void setupRedirection(CustomOutputStream destination) {
        Objects.requireNonNull(destination, "destination");
        if (activeDestination != null && activeDestination != destination) {
            try {
                activeDestination.close();
            } catch (IOException ignored) {
            }
        }
        activeDestination = destination;
        System.setOut(new PrintStream(new TeeOutputStream(ORIGINAL_OUT, destination.outStream()), true, StandardCharsets.UTF_8));
        System.setErr(new PrintStream(new TeeOutputStream(ORIGINAL_ERR, destination.errStream()), true, StandardCharsets.UTF_8));
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            String context = "Uncaught exception in thread \"" + thread.getName() + "\"";
            if ("main".equals(thread.getName()) || throwable instanceof Error) {
                logExceptionSync(context, throwable);
            } else {
                logException(context, throwable);
            }
        });
        if (SHUTDOWN_HOOK_REGISTERED.compareAndSet(false, true)) {
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                CustomOutputStream current = activeDestination;
                if (current != null && !Util.isTertiaryRateLimitShutdownTriggered()) {
                    current.flushPendingSync(MAX_SHUTDOWN_BATCHES);
                }
            }, "webhook-log-shutdown"));
        }
    }

    public static void logException(Throwable throwable) {
        logException(null, throwable);
    }

    public static void logException(String context, Throwable throwable) {
        if (throwable == null && (context == null || context.isBlank())) {
            return;
        }
        String formatted = formatThrowable(context, throwable);
        ORIGINAL_ERR.print(formatted);
        CustomOutputStream destination = activeDestination;
        if (destination != null) {
            destination.enqueueFormattedError(formatted);
        } else {
            try (CustomOutputStream temp = new CustomOutputStream(false)) {
                temp.enqueueFormattedError(formatted);
                temp.flushPendingSync(MAX_SHUTDOWN_BATCHES);
            } catch (IOException ignored) {
            }
        }
    }

    public static void logExceptionSync(Throwable throwable) {
        logExceptionSync(null, throwable);
    }

    public static void logExceptionSync(String context, Throwable throwable) {
        if (throwable == null && (context == null || context.isBlank())) {
            return;
        }
        String formatted = formatThrowable(context, throwable);
        ORIGINAL_ERR.print(formatted);
        CustomOutputStream destination = activeDestination;
        if (destination != null) {
            destination.enqueueFormattedError(formatted);
            destination.flushPendingSync(MAX_SHUTDOWN_BATCHES);
        } else {
            try (CustomOutputStream temp = new CustomOutputStream(false)) {
                temp.enqueueFormattedError(formatted);
                temp.flushPendingSync(MAX_SHUTDOWN_BATCHES);
            } catch (IOException ignored) {
            }
        }
    }

    private static String formatThrowable(String context, Throwable throwable) {
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        if (context != null && !context.isBlank()) {
            pw.println(context);
        }
        if (throwable != null) {
            throwable.printStackTrace(pw);
        }
        pw.flush();
        return sw.toString();
    }

    private enum LogLevel {
        NORMAL("", ""),
        WARNING(ANSI_WARNING, ANSI_RESET),
        ERROR(ANSI_ERROR, ANSI_RESET);

        private final String ansiPrefix;
        private final String ansiSuffix;

        LogLevel(String ansiPrefix, String ansiSuffix) {
            this.ansiPrefix = ansiPrefix;
            this.ansiSuffix = ansiSuffix;
        }
    }

    private static final class TeeOutputStream extends OutputStream {
        private final OutputStream primary;
        private final OutputStream secondary;

        private TeeOutputStream(OutputStream primary, OutputStream secondary) {
            this.primary = primary;
            this.secondary = secondary;
        }

        @Override
        public void write(int b) throws IOException {
            primary.write(b);
            secondary.write(b);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            Objects.checkFromIndexSize(off, len, b.length);
            primary.write(b, off, len);
            secondary.write(b, off, len);
        }

        @Override
        public void flush() throws IOException {
            primary.flush();
            secondary.flush();
        }

        @Override
        public void close() throws IOException {
            flush();
        }
    }

    public static class CustomOutputStream extends OutputStream {
        private static final ThreadLocal<Boolean> SENDING = ThreadLocal.withInitial(() -> Boolean.FALSE);

        private final ByteArrayOutputStream outBuffer = new ByteArrayOutputStream();
        private final ByteArrayOutputStream errBuffer = new ByteArrayOutputStream();
        private final ConcurrentLinkedDeque<String> pendingMessages = new ConcurrentLinkedDeque<>();
        private final AtomicInteger pendingMessageCount = new AtomicInteger(0);
        private final Object sendLock = new Object();
        private final ScheduledExecutorService scheduler;
        private boolean hasSentOnce = false;
        private long lastSendTimeNanos = 0L;

        public CustomOutputStream() {
            this(true);
        }

        private CustomOutputStream(boolean startScheduler) {
            if (startScheduler) {
                this.scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
                    Thread thread = new Thread(r, "webhook-log-sender");
                    thread.setDaemon(true);
                    return thread;
                });
                this.scheduler.scheduleWithFixedDelay(
                        this::flushNextBatch,
                        SEND_INTERVAL_MS,
                        SEND_INTERVAL_MS,
                        TimeUnit.MILLISECONDS
                );
            } else {
                this.scheduler = null;
            }
        }

        OutputStream outStream() {
            return new StreamView(outBuffer, false);
        }

        OutputStream errStream() {
            return new StreamView(errBuffer, true);
        }

        @Override
        public void write(int b) throws IOException {
            writeToBuffer(outBuffer, b, false);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            writeToBuffer(outBuffer, b, off, len, false);
        }

        @Override
        public void close() throws IOException {
            if (!Boolean.TRUE.equals(SENDING.get())) {
                flushBuffer(outBuffer, false);
                flushBuffer(errBuffer, true);
            }
            if (scheduler != null) {
                scheduler.shutdown();
            }
        }

        void enqueueFormattedError(String text) {
            for (String line : text.split("\\R")) {
                enqueueLineWithLevel(line, LogLevel.ERROR);
            }
        }

        void flushPendingSync(int maxBatches) {
            if (!Boolean.TRUE.equals(SENDING.get())) {
                flushBuffer(outBuffer, false);
                flushBuffer(errBuffer, true);
            }
            int sent = 0;
            while (sent < maxBatches && sendNextBatch(true)) {
                sent++;
            }
        }

        private void writeToBuffer(ByteArrayOutputStream targetBuffer, int b, boolean isErrorStream) {
            if (Boolean.TRUE.equals(SENDING.get())) {
                return;
            }
            synchronized (targetBuffer) {
                if ((b & 0xFF) == '\n') {
                    String line = drainBufferLocked(targetBuffer);
                    if (line != null) {
                        enqueueLine(line, isErrorStream);
                    }
                } else {
                    targetBuffer.write(b);
                }
            }
        }

        private void writeToBuffer(
                ByteArrayOutputStream targetBuffer,
                byte[] b,
                int off,
                int len,
                boolean isErrorStream
        ) {
            Objects.checkFromIndexSize(off, len, b.length);
            if (len == 0 || Boolean.TRUE.equals(SENDING.get())) {
                return;
            }
            synchronized (targetBuffer) {
                int start = off;
                int end = off + len;
                for (int i = off; i < end; i++) {
                    if (b[i] == '\n') {
                        if (i > start) {
                            targetBuffer.write(b, start, i - start);
                        }
                        String line = drainBufferLocked(targetBuffer);
                        if (line != null) {
                            enqueueLine(line, isErrorStream);
                        }
                        start = i + 1;
                    }
                }
                if (start < end) {
                    targetBuffer.write(b, start, end - start);
                }
            }
        }

        private void flushBuffer(ByteArrayOutputStream targetBuffer, boolean isErrorStream) {
            synchronized (targetBuffer) {
                String remaining = drainBufferLocked(targetBuffer);
                if (remaining != null) {
                    enqueueLine(remaining, isErrorStream);
                }
            }
        }

        private static String drainBufferLocked(ByteArrayOutputStream targetBuffer) {
            if (targetBuffer.size() == 0) {
                return null;
            }
            String line = targetBuffer.toString(StandardCharsets.UTF_8);
            targetBuffer.reset();
            if (line.endsWith("\r")) {
                line = line.substring(0, line.length() - 1);
            }
            return line;
        }

        private void enqueueLine(String line, boolean isErrorStream) {
            if (line.isBlank() || isInternalWebhookError(line)) {
                return;
            }
            enqueueLineWithLevel(line, classifyLine(line, isErrorStream));
        }

        private void enqueueLineWithLevel(String line, LogLevel level) {
            if (line.isBlank() || isInternalWebhookError(line)) {
                return;
            }
            String sanitized = sanitizeForCodeBlock(line);
            String prefix = level.ansiPrefix;
            String suffix = level.ansiSuffix;
            int maxChunkLength = MAX_CONTENT_LENGTH - prefix.length() - suffix.length();

            int start = 0;
            int length = sanitized.length();
            while (start < length) {
                int end = Math.min(start + maxChunkLength, length);
                if (end < length && Character.isHighSurrogate(sanitized.charAt(end - 1))) {
                    end--;
                }
                enqueueBoundedMessage(prefix + sanitized.substring(start, end) + suffix);
                start = end;
            }
        }

        static String sanitizeForCodeBlock(String line) {
            return line.replace("``", "`\u200B`");
        }

        private void enqueueBoundedMessage(String message) {
            pendingMessages.addLast(message);
            if (pendingMessageCount.incrementAndGet() > MAX_PENDING_MESSAGES) {
                if (pendingMessages.pollFirst() != null) {
                    pendingMessageCount.decrementAndGet();
                }
            }
        }

        private String pollPendingMessage() {
            String message = pendingMessages.pollFirst();
            if (message != null) {
                pendingMessageCount.decrementAndGet();
            }
            return message;
        }

        private static LogLevel classifyLine(String line, boolean isErrorStream) {
            if (WARNING_PATTERN.matcher(line).find()) {
                return LogLevel.WARNING;
            }
            if (isErrorStream || ERROR_PATTERN.matcher(line).find()) {
                return LogLevel.ERROR;
            }
            return LogLevel.NORMAL;
        }

        private void flushNextBatch() {
            sendNextBatch(false);
        }

        private boolean sendNextBatch(boolean waitForCompletion) {
            if (Util.isTertiaryRateLimitShutdownTriggered()) {
                return false;
            }
            synchronized (sendLock) {
                if (Util.isTertiaryRateLimitShutdownTriggered()) {
                    return false;
                }
                String first = pollPendingMessage();
                if (first == null) {
                    return false;
                }
                StringBuilder batch = new StringBuilder(first);
                while (true) {
                    String next = pendingMessages.peekFirst();
                    if (next == null) {
                        break;
                    }
                    if (batch.length() + 1 + next.length() > MAX_CONTENT_LENGTH) {
                        break;
                    }
                    String polled = pollPendingMessage();
                    if (polled == null) {
                        break;
                    }
                    if (batch.length() + 1 + polled.length() > MAX_CONTENT_LENGTH) {
                        pendingMessages.addFirst(polled);
                        pendingMessageCount.incrementAndGet();
                        break;
                    }
                    batch.append('\n').append(polled);
                }

                long nowNanos = System.nanoTime();
                long elapsedNanos = nowNanos - lastSendTimeNanos;
                if (hasSentOnce && elapsedNanos < SEND_INTERVAL_NANOS) {
                    long sleepMillis = TimeUnit.NANOSECONDS.toMillis(SEND_INTERVAL_NANOS - elapsedNanos);
                    if (sleepMillis > 0L) {
                        try {
                            Thread.sleep(sleepMillis);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                    }
                }

                SENDING.set(true);
                try {
                    String payload = CODEBLOCK_PREFIX + batch + CODEBLOCK_SUFFIX;
                    hasSentOnce = true;
                    lastSendTimeNanos = System.nanoTime();
                    if (waitForCompletion) {
                        Util.logAsyncWithFuture(payload).get(SYNC_FLUSH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                    } else {
                        Util.logAsync(payload);
                    }
                } catch (Throwable t) {
                    if (t instanceof InterruptedException) {
                        Thread.currentThread().interrupt();
                    }
                    Throwable cause = unwrapThrowable(t);
                    String detail = cause.getMessage();
                    if (detail == null || detail.isBlank()) {
                        detail = cause.getClass().getSimpleName();
                    } else {
                        detail = detail.replaceAll("\\R+", " ").trim();
                    }
                    String consoleError = "Failed to dispatch webhook log batch: " + detail;
                    ORIGINAL_ERR.println(consoleError);
                    if (waitForCompletion) {
                        try {
                            Util.reportWebhookErrorAsync(consoleError, cause)
                                    .get(SYNC_FLUSH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                        } catch (Throwable ignored) {
                        }
                    } else {
                        Util.reportWebhookErrorAsync(consoleError, cause);
                    }
                } finally {
                    SENDING.set(false);
                }
                return true;
            }
        }

        private static Throwable unwrapThrowable(Throwable t) {
            Throwable current = t;
            int depth = 0;
            while (current != null
                    && (current instanceof ExecutionException || current instanceof CompletionException)
                    && current.getCause() != null
                    && current.getCause() != current
                    && depth < 16) {
                current = current.getCause();
                depth++;
            }
            return current != null ? current : t;
        }

        static boolean isInternalWebhookError(String line) {
            return line.startsWith("Async webhook failed")
                    || line.startsWith("Sync webhook failed")
                    || line.startsWith("Secondary webhook failed")
                    || line.startsWith("Tertiary webhook failed")
                    || line.startsWith("Failed to dispatch webhook log batch")
                    || line.startsWith("Malformed webhook URL")
                    || line.startsWith("Malformed secondary webhook URL")
                    || line.startsWith("Malformed tertiary webhook URL")
                    || line.equals("(Warning) Webhook URL file doesn't exist")
                    || line.equals("Can't log to webhook: no URL");
        }

        private final class StreamView extends OutputStream {
            private final ByteArrayOutputStream targetBuffer;
            private final boolean isErrorStream;

            private StreamView(ByteArrayOutputStream targetBuffer, boolean isErrorStream) {
                this.targetBuffer = targetBuffer;
                this.isErrorStream = isErrorStream;
            }

            @Override
            public void write(int b) {
                writeToBuffer(targetBuffer, b, isErrorStream);
            }

            @Override
            public void write(byte[] b, int off, int len) {
                writeToBuffer(targetBuffer, b, off, len, isErrorStream);
            }
        }
    }
}