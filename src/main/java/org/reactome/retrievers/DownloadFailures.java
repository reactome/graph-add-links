package org.reactome.retrievers;

import java.io.IOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * Runs each of a resource's downloads even when an earlier one fails, then reports every failure at once. Without it,
 * the first failure (e.g. one species' BioMart query) would skip every download after it, and a retry would stop at
 * the same one again, so the later files would never be refreshed.
 *
 * Only a failure that can not come from one slow or failed request stops the remaining downloads: a refused
 * connection, an unknown host, no route to it, a timeout while connecting (ConnectTimeoutException), or an HTTP 503.
 * Each remaining download would only fail the same way. A timeout waiting for an answer, or an HTTP 502 or 504, can be
 * one slow, large query, so the rest are still tried. throwIfAny then throws a ServiceUnavailableException, which also
 * stops an enclosing DownloadFailures.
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
    private final List<String> failureDescriptions = new ArrayList<>();
    private final List<Exception> failures = new ArrayList<>();
    private final List<String> skippedDownloadNames = new ArrayList<>();
    private int downloadCount;
    private boolean serviceUnavailable;

    public interface Download {
        void run() throws IOException;
    }

    /**
     * Thrown by throwIfAny when the service looked unavailable, so any remaining downloads were skipped.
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
        } catch (IOException | RuntimeException e) {
            this.failureDescriptions.add(downloadName + " (" + e + ")");
            this.failures.add(e);
            if (isServiceUnreachable(e)) {
                this.serviceUnavailable = true;
            }
        }
    }

    /**
     * @throws IOException Naming every failed download, if any download failed: with the failure as its cause when
     * there was one, or each failure added as a suppressed exception when there were several; a
     * ServiceUnavailableException, also naming any skipped downloads, if the service looked unavailable
     */
    public void throwIfAny() throws IOException {
        if (this.failures.isEmpty()) {
            return;
        }

        String message = this.failures.size() + " of " + this.downloadCount + " downloads failed: " +
            String.join("; ", this.failureDescriptions);
        IOException downloadsFailed;
        if (this.serviceUnavailable) {
            downloadsFailed = new ServiceUnavailableException(message + ". The service looks unavailable" +
                (this.skippedDownloadNames.isEmpty() ? "" :
                    ", so " + this.skippedDownloadNames.size() + " downloads were not tried: " +
                    String.join(", ", this.skippedDownloadNames))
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

    private static boolean isServiceUnreachable(Exception failure) {
        HttpStatusException httpStatusException = findCause(failure, HttpStatusException.class);
        return (httpStatusException != null && httpStatusException.meansServiceUnavailable())
            || findCause(failure, ServiceUnavailableException.class) != null
            || findCause(failure, ConnectException.class) != null
            || findCause(failure, UnknownHostException.class) != null
            || findCause(failure, NoRouteToHostException.class) != null
            || findCause(failure, ConnectTimeoutException.class) != null;
    }

    // The throwable or the first of its causes that is of the type, or null if none is; a cycle of causes ends the
    // search
    private static <T extends Throwable> T findCause(Throwable throwable, Class<T> type) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable cause = throwable; cause != null && seen.add(cause); cause = cause.getCause()) {
            if (type.isInstance(cause)) {
                return type.cast(cause);
            }
        }
        return null;
    }
}
