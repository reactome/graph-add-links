package org.reactome.retrievers;

import java.io.IOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;

/**
 * Runs each of a resource's downloads even when an earlier one fails, then reports every failure at once. Without it,
 * the first failure (e.g. one species' BioMart query) would skip every download after it, and a retry would stop at
 * the same one again, so the later files would never be refreshed.
 *
 * A failure that means the service itself is unavailable stops the remaining downloads instead, since each would
 * only fail the same way, after its own timeout: a refused connection, an unknown host, no route to it, or an HTTP
 * 502, 503 or 504 stops at once, and timeouts stop after CONSECUTIVE_TIMEOUTS_TO_STOP in a row (a single timeout may
 * be one slow, large query). throwIfAny then throws a ServiceUnavailableException, which also stops an enclosing
 * DownloadFailures.
 *
 * <pre>
 * DownloadFailures downloadFailures = new DownloadFailures();
 * for (SingleRetriever retriever : retrievers) {
 *     downloadFailures.run(retriever.getDownloadable().getLocalFileName(), retriever::downloadFileIfNeeded);
 * }
 * downloadFailures.throwIfAny();
 * </pre>
 */
public class DownloadFailures {
    static final int CONSECUTIVE_TIMEOUTS_TO_STOP = 2;

    private final List<String> failureDescriptions = new ArrayList<>();
    private final List<Exception> failures = new ArrayList<>();
    private final List<String> skippedDownloadNames = new ArrayList<>();
    private int downloadCount;
    private int consecutiveTimeouts;
    private boolean serviceUnavailable;

    public interface Download {
        void run() throws IOException;
    }

    /**
     * Thrown by throwIfAny when the remaining downloads were skipped because the service looked unavailable.
     */
    public static class ServiceUnavailableException extends IOException {
        public ServiceUnavailableException(String message) {
            super(message);
        }
    }

    /**
     * Runs the download, recording rather than throwing its failure. Once the service looks unavailable, the download
     * is skipped and only its name is recorded.
     *
     * @param downloadName Name for the failure message, e.g. the local file name
     * @param download Download to run
     */
    public void run(String downloadName, Download download) {
        if (this.serviceUnavailable) {
            this.skippedDownloadNames.add(downloadName);
            return;
        }

        this.downloadCount++;
        try {
            download.run();
            this.consecutiveTimeouts = 0;
        } catch (IOException | RuntimeException e) {
            this.failureDescriptions.add(downloadName + " (" + e + ")");
            this.failures.add(e);
            recordKindOfFailure(e);
        }
    }

    /**
     * @throws IOException Naming every failed download, if any download failed: with the failure as its cause when
     * there was one, or each failure added as a suppressed exception when there were several; a
     * ServiceUnavailableException, also naming the skipped downloads, if the service looked unavailable
     */
    public void throwIfAny() throws IOException {
        if (this.failures.isEmpty()) {
            return;
        }

        String message = this.failures.size() + " of " + this.downloadCount + " downloads failed: " +
            String.join("; ", this.failureDescriptions);
        IOException downloadsFailed;
        if (this.serviceUnavailable) {
            downloadsFailed = new ServiceUnavailableException(
                message + ". The service looks unavailable, so " + this.skippedDownloadNames.size() +
                " downloads were not tried: " + String.join(", ", this.skippedDownloadNames)
            );
        } else {
            downloadsFailed = new IOException(message);
        }
        if (this.failures.size() == 1) {
            downloadsFailed.initCause(this.failures.get(0));
        } else {
            for (Exception failure : this.failures) {
                downloadsFailed.addSuppressed(failure);
            }
        }
        throw downloadsFailed;
    }

    private void recordKindOfFailure(Exception failure) {
        if (isServiceUnreachable(failure)) {
            this.serviceUnavailable = true;
        } else if (hasCause(failure, SocketTimeoutException.class)) {
            this.consecutiveTimeouts++;
            if (this.consecutiveTimeouts >= CONSECUTIVE_TIMEOUTS_TO_STOP) {
                this.serviceUnavailable = true;
            }
        } else {
            this.consecutiveTimeouts = 0;
        }
    }

    private static boolean isServiceUnreachable(Exception failure) {
        HttpStatusException httpStatusException = findCause(failure, HttpStatusException.class);
        return (httpStatusException != null && httpStatusException.meansServiceUnavailable())
            || hasCause(failure, ServiceUnavailableException.class)
            || hasCause(failure, ConnectException.class)
            || hasCause(failure, UnknownHostException.class)
            || hasCause(failure, NoRouteToHostException.class);
    }

    // True if the throwable or any of its causes is of the type
    private static boolean hasCause(Throwable throwable, Class<? extends Throwable> type) {
        return findCause(throwable, type) != null;
    }

    // The throwable or the first of its causes that is of the type, or null if none is
    private static <T extends Throwable> T findCause(Throwable throwable, Class<T> type) {
        for (Throwable cause = throwable; cause != null; cause = cause.getCause()) {
            if (type.isInstance(cause)) {
                return type.cast(cause);
            }
            if (cause.getCause() == cause) {
                break;
            }
        }
        return null;
    }
}
