package org.reactome.utils.zinc;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.reactome.utils.ResourceJSONParser;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

import static org.reactome.utils.UniProtUtils.isValidUniProtId;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 1/31/2024
 */
public class ZincFileProcessorHelper {
    private static final Logger logger = LogManager.getLogger();

    private static final int ZINC_IDENTIFIER_INDEX = 0;
    private static final int UNIPROT_IDENTIFIER_INDEX = 2;
    private static final int ONE_MINUTE_IN_MILLISECONDS = 60 * 1000;
    private static final int FIFTEEN_SECONDS_IN_MILLISECONDS = 15 * 1000;
    static final int MAXIMUM_CONSECUTIVE_FAILURES = 10;
    // In a sparse subset most listings may be 404, so few are found: the early stop waits for this many, so that a
    // short outage early in the run is not judged against a handful of found listings
    static final int MINIMUM_FOUND_FOR_EARLY_STOP = 10;
    // A failed listing check is tried again after each of these waits before it counts as a failure, so a short
    // outage or a burst of rate limiting does not count against the run
    static final long[] RETRY_DELAYS_IN_MILLISECONDS = {5 * 1000, 30 * 1000};
    // The longest Retry-After waited for, so one answer cannot hold the run for long
    static final long MAXIMUM_RETRY_AFTER_IN_MILLISECONDS = 2 * 60 * 1000;

    // Every per-ortholog listing has a zinc_id column (e.g. "zinc_id,smiles" for substances,
    // "gene_name,zinc_id,pvalue,maxtc" for predictions)
    private static final String LISTING_ZINC_ID_COLUMN = "zinc_id";

    private String zincReferenceName;
    private Map<String, Set<String>> uniProtToResourceIdentifiers;
    private Path filePath;
    private String accessURLTemplate;
    private Sleeper sleeper = Thread::sleep;

    /** Waits between retries; replaced in tests so they do not wait. */
    interface Sleeper {
        void sleep(long milliseconds) throws InterruptedException;
    }

    private ZincFileProcessorHelper(String zincReferenceName, Path filePath) {
        this.zincReferenceName = zincReferenceName;
        this.filePath = filePath;
    }

    /**
     * For tests: checks listings at accessURLTemplate (with ###ID### for the ortholog name) instead of the
     * resource's configured accessURL.
     */
    ZincFileProcessorHelper(String zincReferenceName, Path filePath, String accessURLTemplate) {
        this(zincReferenceName, filePath);
        this.accessURLTemplate = accessURLTemplate;
    }

    /** For tests: as above, with sleeper in place of waiting between retries. */
    ZincFileProcessorHelper(String zincReferenceName, Path filePath, String accessURLTemplate, Sleeper sleeper) {
        this(zincReferenceName, filePath, accessURLTemplate);
        this.sleeper = sleeper;
    }

    public static ZincFileProcessorHelper get(String zincReferenceName, Path filePath) {
        return new ZincFileProcessorHelper(zincReferenceName, filePath);
    }

    public Map<String, Set<String>> getSourceToResourceIdentifiers() throws IOException {
        if (uniProtToResourceIdentifiers == null || uniProtToResourceIdentifiers.isEmpty()) {
            ZincFileFormat.ORTHOLOGS_CSV.checkFile(getFilePath());

            // Filled locally and kept only once every listing is checked, so a run stopped part way through
            // leaves nothing half-filled for a later call to return as if it were complete
            Map<String, Set<String>> uniProtToZincIdentifiers = new HashMap<>();
            ListingCheckFailures failures = new ListingCheckFailures();

            try (Stream<String> lines = Files.lines(getFilePath(), StandardCharsets.ISO_8859_1)) {
                Iterator<String> lineIterator = lines.skip(1).iterator();
                while (lineIterator.hasNext()) {
                    String[] lineColumns = lineIterator.next().split(",");
                    String zincId = lineColumns[ZINC_IDENTIFIER_INDEX];
                    String uniprotId = lineColumns.length > UNIPROT_IDENTIFIER_INDEX ?
                        lineColumns[UNIPROT_IDENTIFIER_INDEX] : "";

                    if (uniprotId.isEmpty() || !isValidUniProtId(uniprotId)) {
                        continue;
                    }

                    String listingURL = getListingURL(zincId);
                    boolean hasContent;
                    if (Thread.currentThread().isInterrupted()) {
                        throw new InterruptedIOException("Interrupted while checking ZINC15 listings for " +
                            getZincReferenceName());
                    }
                    try {
                        // Retries help a check that fails on its own. While failures continue, retrying each one
                        // would multiply the time an outage takes to stop the run, so the next check waits as a retry
                        // would (honouring the last Retry-After), then is tried once
                        hasContent = failures.lastCheckFailed() ?
                            listingHasContentAfterWaiting(new URL(listingURL), failures.getLastFailure()) :
                            listingHasContentWithRetries(new URL(listingURL));
                        failures.recordFound();
                    } catch (ListingNotFoundException e) {
                        logger.debug("No listing at " + listingURL + ": " + e.getMessage());
                        failures.recordNotFound();
                        hasContent = false;
                    } catch (IOException e) {
                        if (Thread.currentThread().isInterrupted()) {
                            throw e;
                        }
                        logger.error("Unable to get URL content from " + listingURL + ": " + e);
                        failures.recordFailure(e);
                        hasContent = false;
                    }

                    if (hasContent) {
                        uniProtToZincIdentifiers.computeIfAbsent(uniprotId, k -> new HashSet<>()).add(zincId);
                    }
                }
            }
            failures.checkAtEnd(uniProtToZincIdentifiers.size());

            this.uniProtToResourceIdentifiers = uniProtToZincIdentifiers;
        }

        return this.uniProtToResourceIdentifiers;
    }

    /**
     * Checks a listing, trying again after each of RETRY_DELAYS_IN_MILLISECONDS (or after the answer's Retry-After in
     * seconds, if longer, up to MAXIMUM_RETRY_AFTER_IN_MILLISECONDS) if the check fails with a timeout, a refused
     * connection or another I/O error, or with a 5xx, 408 or 429. Other answers are not retried, as trying again
     * would get the same answer: a 404 or another 4xx, a redirect, or a page that is not a listing.
     */
    private boolean listingHasContentWithRetries(URL listingURL) throws IOException {
        for (int attempt = 0; ; attempt++) {
            try {
                return urlHasContent(listingURL);
            } catch (ListingNotFoundException e) {
                throw e;
            } catch (IOException e) {
                if (attempt >= RETRY_DELAYS_IN_MILLISECONDS.length || !isRetryable(e)) {
                    throw e;
                }
                long delay = getRetryDelayInMilliseconds(attempt, e);
                logger.warn("Unable to get URL content from " + listingURL + ": " + e + "; trying again in " +
                    (delay / 1000) + " seconds");
                sleepBeforeChecking(listingURL, delay);
            }
        }
    }

    /** Checks a listing once, after the wait a last retry would have after lastFailure, if it was retryable. */
    private boolean listingHasContentAfterWaiting(URL listingURL, IOException lastFailure) throws IOException {
        if (isRetryable(lastFailure)) {
            long delay = getRetryDelayInMilliseconds(RETRY_DELAYS_IN_MILLISECONDS.length - 1, lastFailure);
            logger.warn("The last ZINC15 listing check failed (" + lastFailure + "); checking " + listingURL +
                " in " + (delay / 1000) + " seconds");
            sleepBeforeChecking(listingURL, delay);
        }
        return urlHasContent(listingURL);
    }

    private long getRetryDelayInMilliseconds(int attempt, IOException failure) {
        return Math.max(RETRY_DELAYS_IN_MILLISECONDS[attempt], getRetryAfterInMilliseconds(failure));
    }

    private void sleepBeforeChecking(URL listingURL, long delay) throws InterruptedIOException {
        try {
            this.sleeper.sleep(delay);
        } catch (InterruptedException interruptedException) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Interrupted while waiting to check " + listingURL);
        }
    }

    private static boolean isRetryable(IOException failure) {
        if (!(failure instanceof ListingRequestFailedException)) {
            return true;
        }
        int responseCode = ((ListingRequestFailedException) failure).getResponseCode();
        return responseCode >= 500 || responseCode == HttpURLConnection.HTTP_CLIENT_TIMEOUT || responseCode == 429;
    }

    private static long getRetryAfterInMilliseconds(IOException failure) {
        if (!(failure instanceof ListingRequestFailedException)) {
            return 0;
        }
        return Math.min(((ListingRequestFailedException) failure).getRetryAfterInMilliseconds(),
            MAXIMUM_RETRY_AFTER_IN_MILLISECONDS);
    }

    private String getListingURL(String zincId) {
        return getAccessURLTemplate().replace("###ID###", zincId).replaceFirst("/$", ".csv");
    }

    /**
     * Counts the answers to the per-ortholog listing checks, so that ZINC15 failing most of them stops processing
     * instead of inserting few or no links with no error. One failure drops only that ortholog: a status other
     * than 200, 404 or a redirect (e.g. 403, 429 or 503), a timeout or a refused connection, once any retries (see
     * listingHasContentWithRetries) have also failed.
     *
     * A 404 is counted apart, as no content: what ZINC15 answers for an ortholog with nothing in a subset is not
     * known, and it may be a 404, which would be common for sparse subsets such as fda. So the failure rate is taken
     * over the listings that were not 404, and processing also stops if no listing was found at all. The check at the
     * end has no minimum number found, so a sparse subset with few listings found can be stopped by a few failures:
     * each needs its listing to fail three times over at least 35 seconds (longer with Retry-After or timeouts), and
     * quietly losing the links of a subset that has few is judged worse than a stopped run.
     */
    private class ListingCheckFailures {
        private int found;
        private int notFound;
        private int failed;
        private int consecutiveFailures;
        private IOException lastFailure;

        void recordFound() {
            this.found++;
            this.consecutiveFailures = 0;
        }

        boolean lastCheckFailed() {
            return this.consecutiveFailures > 0;
        }

        IOException getLastFailure() {
            return this.lastFailure;
        }

        void recordNotFound() {
            this.notFound++;
            this.consecutiveFailures = 0;
        }

        /**
         * Stops without waiting for the end once failures are clearly the norm, as a failed check can take minutes
         * (its waits, and up to 15 seconds to connect and a minute for each stalled read, on each attempt), so an
         * outage would otherwise take hours to report: after MAXIMUM_CONSECUTIVE_FAILURES in a row, or once at least
         * MINIMUM_FOUND_FOR_EARLY_STOP listings are found and more have failed than were found.
         */
        void recordFailure(IOException failure) throws IOException {
            this.failed++;
            this.consecutiveFailures++;
            this.lastFailure = failure;
            if (this.consecutiveFailures >= MAXIMUM_CONSECUTIVE_FAILURES) {
                throw new IOException(getZincReferenceName() + ": the last " + this.consecutiveFailures +
                    " ZINC15 listings could not be checked (the latest: " + failure + "): not processing " +
                    getFilePath() + " rather than inserting links for only the listings checked so far");
            }
            if (this.found >= MINIMUM_FOUND_FOR_EARLY_STOP && mostFailed()) {
                throw new IOException(getZincReferenceName() + ": " + failureCounts() + " (the latest: " + failure +
                    "): not processing " + getFilePath() + " rather than inserting links for only the rest");
            }
        }

        /**
         * Stops if no listing was checked at all (no ortholog in the file has a valid UniProt accession), if none was
         * found (all 404 or failed: the listing URL is likely wrong), if more than half of those that were not 404
         * failed, or if no listing found has any substance.
         */
        void checkAtEnd(int linkedUniProtCount) throws IOException {
            int checked = this.found + this.notFound + this.failed;
            if (checked == 0) {
                throw new IOException(getZincReferenceName() + ": no ortholog in " + getFilePath() +
                    " has a valid UniProt accession, so no ZINC15 listing was checked: not processing it");
            }
            if (this.found == 0) {
                throw new IOException(getZincReferenceName() + ": none of " + checked + " ZINC15 listings was " +
                    "found (" + this.notFound + " not found (HTTP 404), " + this.failed + " failed), so the listing " +
                    "URL is likely wrong or ZINC15 is unavailable: not processing " + getFilePath());
            }
            if (mostFailed()) {
                throw new IOException(getZincReferenceName() + ": " + failureCounts() + ": not processing " +
                    getFilePath() + " rather than inserting links for only the rest");
            }
            if (linkedUniProtCount == 0) {
                throw new IOException(getZincReferenceName() + ": none of the " + this.found + " ZINC15 listings " +
                    "found has any substance, so ZINC15 is likely not answering correctly: not processing " +
                    getFilePath());
            }
            if (this.failed > 0) {
                logger.warn(getZincReferenceName() + ": " + failureCounts() + "; their orthologs get no link");
            }
        }

        private boolean mostFailed() {
            return this.failed * 2 > this.failed + this.found;
        }

        private String failureCounts() {
            return this.failed + " of " + (this.failed + this.found) + " ZINC15 listings (not counting " +
                this.notFound + " not found) could not be checked";
        }
    }

    /**
     * Checks whether a ZINC15 CSV listing has at least one row after its header.
     *
     * @throws IllegalStateException if ZINC15 answers with a redirect (e.g. to its CAPTCHA page), or with anything
     * but a CSV listing with a zinc_id column: then every identifier would be wrongly kept or dropped, so processing
     * stops rather than guess
     * @throws ListingNotFoundException if ZINC15 answers 404, which the caller counts as no content
     * @throws ListingRequestFailedException if ZINC15 answers with another status (e.g. 403 or 503)
     * @throws IOException for any other failure, such as a timeout or a refused connection. The caller may retry,
     * then counts the ortholog as having no content, unless too many fail (see ListingCheckFailures)
     */
    static boolean urlHasContent(URL url) throws IOException {
        HttpURLConnection httpURLConnection = (HttpURLConnection) url.openConnection();
        httpURLConnection.setInstanceFollowRedirects(false);
        httpURLConnection.setConnectTimeout(FIFTEEN_SECONDS_IN_MILLISECONDS);
        httpURLConnection.setReadTimeout(ONE_MINUTE_IN_MILLISECONDS);

        try {
            int responseCode = httpURLConnection.getResponseCode();
            if (responseCode >= 300 && responseCode < 400) {
                throw new IllegalStateException("ZINC15 answered " + url.getHost() + url.getPath() + " with HTTP " +
                    responseCode + ZincBasicFileRetriever.describeRedirect(httpURLConnection) +
                    ZincBasicFileRetriever.explainCaptchaRedirect(httpURLConnection));
            }
            if (responseCode == HttpURLConnection.HTTP_NOT_FOUND) {
                throw new ListingNotFoundException("HTTP 404");
            }
            if (responseCode != HttpURLConnection.HTTP_OK) {
                throw new ListingRequestFailedException(responseCode,
                    parseRetryAfterInMilliseconds(httpURLConnection.getHeaderField("Retry-After")));
            }

            String contentType = httpURLConnection.getContentType();
            if (contentType != null && contentType.toLowerCase().contains("html")) {
                throw new IllegalStateException("ZINC15 answered " + url.getHost() + url.getPath() + " with " +
                    contentType + " (an error or CAPTCHA page) instead of a CSV listing");
            }

            List<String> lines = getLines(httpURLConnection);
            if (lines.isEmpty()) {
                // What ZINC15 sends for a listing with no rows is not known (archived listings all have rows), so an
                // empty body counts as no content, as before this check; an error or CAPTCHA page is never empty
                return false;
            }
            if (!hasZincIdColumn(lines.get(0))) {
                throw new IllegalStateException("ZINC15 answered " + url.getHost() + url.getPath() +
                    " with something other than a CSV listing with a " + LISTING_ZINC_ID_COLUMN + " column");
            }

            return lines.size() > 1;
        } finally {
            httpURLConnection.disconnect();
        }
    }

    /** Reads a Retry-After given in seconds; a date, or anything else, counts as none. */
    static long parseRetryAfterInMilliseconds(String retryAfter) {
        if (retryAfter == null || !retryAfter.trim().matches("\\d{1,6}")) {
            return 0;
        }
        return Long.parseLong(retryAfter.trim()) * 1000;
    }

    /** ZINC15 answered a listing with a status other than 200, 404 or a redirect. */
    static class ListingRequestFailedException extends IOException {
        private final int responseCode;
        private final long retryAfterInMilliseconds;

        ListingRequestFailedException(int responseCode, long retryAfterInMilliseconds) {
            super("HTTP " + responseCode);
            this.responseCode = responseCode;
            this.retryAfterInMilliseconds = retryAfterInMilliseconds;
        }

        int getResponseCode() {
            return this.responseCode;
        }

        long getRetryAfterInMilliseconds() {
            return this.retryAfterInMilliseconds;
        }
    }

    /** ZINC15 answered 404 for a listing. */
    static class ListingNotFoundException extends IOException {
        ListingNotFoundException(String message) {
            super(message);
        }
    }

    private Path getFilePath() {
        return this.filePath;
    }

    /**
     * Allows for a byte order mark, spaces, quotes and case in the header, none of which ZINC15 is known to send:
     * refusing a real listing over them would stop the run.
     */
    static boolean hasZincIdColumn(String headerLine) {
        for (String column : headerLine.replace("\uFEFF", "").split(",")) {
            if (column.trim().replace("\"", "").equalsIgnoreCase(LISTING_ZINC_ID_COLUMN)) {
                return true;
            }
        }
        return false;
    }

    private static List<String> getLines(HttpURLConnection httpURLConnection) throws IOException {
        List<String> urlContentLines = new ArrayList<>();
        try (InputStream inputStream = httpURLConnection.getInputStream();
             InputStreamReader inputStreamReader = new InputStreamReader(inputStream, StandardCharsets.UTF_8);
             BufferedReader bufferedReader = new BufferedReader(inputStreamReader)) {

            String line;
            while ((line = bufferedReader.readLine()) != null) {
                urlContentLines.add(line);
            }
        }
        return urlContentLines;
    }

    private String getAccessURLTemplate() {
        if (this.accessURLTemplate != null) {
            return this.accessURLTemplate;
        }
        return ResourceJSONParser.getResourceJSONObject(getZincReferenceName())
            .getJSONObject("referenceDatabase").getString("accessURL");
    }

    private String getZincReferenceName() {
        return this.zincReferenceName;
    }

}
