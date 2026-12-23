package org.reactome.retrievers;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Runs each of a resource's downloads even when an earlier one fails, then reports every failure at once. Without it,
 * the first failure (e.g. one species' BioMart query) would skip every download after it, and a retry would stop at
 * the same one again, so the later files would never be refreshed.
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
    private int downloadCount;

    public interface Download {
        void run() throws IOException;
    }

    /**
     * Runs the download, recording rather than throwing its failure.
     *
     * @param downloadName Name for the failure message, e.g. the local file name
     * @param download Download to run
     */
    public void run(String downloadName, Download download) {
        this.downloadCount++;
        try {
            download.run();
        } catch (IOException | RuntimeException e) {
            this.failureDescriptions.add(downloadName + " (" + e + ")");
            this.failures.add(e);
        }
    }

    /**
     * @throws IOException Naming every failed download, with each failure added as a suppressed exception, if any
     * download failed
     */
    public void throwIfAny() throws IOException {
        if (this.failures.isEmpty()) {
            return;
        }

        IOException downloadsFailed = new IOException(
            this.failures.size() + " of " + this.downloadCount + " downloads failed: " +
            String.join("; ", this.failureDescriptions)
        );
        for (Exception failure : this.failures) {
            downloadsFailed.addSuppressed(failure);
        }
        throw downloadsFailed;
    }
}
