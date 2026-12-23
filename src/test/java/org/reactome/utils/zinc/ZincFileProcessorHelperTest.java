package org.reactome.utils.zinc;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.reactome.resource.zincsubstances.ZincSubstancesFileProcessor;
import org.reactome.resource.zinctarget.ZincTargetFileProcessor;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Checks that the ZINC processors refuse a saved CAPTCHA page, that the per-ortholog check refuses redirects and
 * HTML instead of counting them as content or as no content, and that processing stops when most listings cannot be
 * checked.
 */
public class ZincFileProcessorHelperTest {
    private HttpServer httpServer;

    private volatile int responseStatus;
    private volatile String responseContentType;
    private volatile String responseBody;
    // Overrides responseStatus for the listings of the named orthologs
    private final Map<String, Integer> statusByOrtholog = new ConcurrentHashMap<>();
    private final AtomicInteger requestCount = new AtomicInteger();
    private final Set<String> requestedOrthologs = ConcurrentHashMap.newKeySet();
    // The named orthologs' listings answer 503 this many times, then normally
    private final Map<String, Integer> failuresBeforeAnswer = new ConcurrentHashMap<>();
    private final Map<String, String> retryAfterByOrtholog = new ConcurrentHashMap<>();
    // The waits between retries the helper asked for, instead of waiting
    private final List<Long> sleeps = new CopyOnWriteArrayList<>();

    @BeforeEach
    public void startServer() throws IOException {
        this.httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        this.httpServer.createContext("/", exchange -> {
            this.requestCount.incrementAndGet();
            String[] pathParts = exchange.getRequestURI().getPath().split("/");
            String ortholog = pathParts.length > 2 ? pathParts[2] : "";
            this.requestedOrthologs.add(ortholog);
            int status = this.statusByOrtholog.getOrDefault(ortholog, this.responseStatus);
            if (this.failuresBeforeAnswer.getOrDefault(ortholog, 0) > 0) {
                this.failuresBeforeAnswer.merge(ortholog, -1, Integer::sum);
                status = 503;
            }
            if (this.retryAfterByOrtholog.containsKey(ortholog)) {
                exchange.getResponseHeaders().set("Retry-After", this.retryAfterByOrtholog.get(ortholog));
            }

            byte[] body = this.responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", this.responseContentType);
            if (status == 302) {
                exchange.getResponseHeaders().set("Location", "/captcha/?next=%2Forthologs%2F");
            }
            exchange.sendResponseHeaders(status, body.length);
            try (OutputStream outputStream = exchange.getResponseBody()) {
                outputStream.write(body);
            }
        });
        this.httpServer.start();
    }

    @AfterEach
    public void stopServer() {
        this.httpServer.stop(0);
    }

    @Test
    public void listingWithRowsHasContent() throws IOException {
        answerWith(200, "text/csv; charset=utf-8", ZincTestFiles.SUBSTANCES_CSV);

        assertTrue(ZincFileProcessorHelper.urlHasContent(listingURL()));
    }

    @Test
    public void predictionsListingWithRowsHasContent() throws IOException {
        answerWith(200, "text/csv; charset=utf-8", "gene_name,zinc_id,pvalue,maxtc\r\nHSD3B1,ZINC000000001974,53,38\r\n");

        assertTrue(ZincFileProcessorHelper.urlHasContent(listingURL()));
    }

    @Test
    public void pageServedAsPlainTextStopsProcessing() {
        // Several lines, so it would count as content if only HTML were refused
        answerWith(200, "text/plain", ZincTestFiles.CAPTCHA_REDIRECT_PAGE);

        assertThrows(IllegalStateException.class, () -> ZincFileProcessorHelper.urlHasContent(listingURL()));
    }

    @Test
    public void pageServedAsCSVStopsProcessing() {
        answerWith(200, "text/csv", ZincTestFiles.CAPTCHA_PAGE);

        assertThrows(IllegalStateException.class, () -> ZincFileProcessorHelper.urlHasContent(listingURL()));
    }

    @Test
    public void captchaDuringProcessingStopsIt(@TempDir Path tempDir) throws IOException {
        Path orthologsFile = Files.write(
            tempDir.resolve("zinc_uniprot_ortholog.csv"), ZincTestFiles.ORTHOLOGS_CSV.getBytes(StandardCharsets.UTF_8)
        );
        answerWith(302, "text/html; charset=utf-8", ZincTestFiles.CAPTCHA_REDIRECT_PAGE);

        ZincFileProcessorHelper helper = new ZincFileProcessorHelper("ZincFDAApproved", orthologsFile, accessURLTemplate());

        assertThrows(IllegalStateException.class, helper::getSourceToResourceIdentifiers);
    }

    @Test
    public void listingsWithContentAreLinked(@TempDir Path tempDir) throws IOException {
        Path orthologsFile = Files.write(
            tempDir.resolve("zinc_uniprot_ortholog.csv"), ZincTestFiles.ORTHOLOGS_CSV.getBytes(StandardCharsets.UTF_8)
        );
        answerWith(200, "text/csv; charset=utf-8", ZincTestFiles.SUBSTANCES_CSV);

        ZincFileProcessorHelper helper = new ZincFileProcessorHelper("ZincFDAApproved", orthologsFile, accessURLTemplate());

        assertTrue(helper.getSourceToResourceIdentifiers().get("O43451").contains("MGA_HUMAN"));
    }

    @Test
    public void emptyListingHasNoContent() throws IOException {
        answerWith(200, "text/csv; charset=utf-8", "");

        assertFalse(ZincFileProcessorHelper.urlHasContent(listingURL()));
    }

    @Test
    public void headerVariationsStillHaveAZincIdColumn() {
        assertTrue(ZincFileProcessorHelper.hasZincIdColumn("zinc_id,smiles"));
        assertTrue(ZincFileProcessorHelper.hasZincIdColumn("\uFEFFzinc_id,smiles"));
        assertTrue(ZincFileProcessorHelper.hasZincIdColumn("gene_name, \"ZINC_ID\",pvalue"));
        assertFalse(ZincFileProcessorHelper.hasZincIdColumn("<!DOCTYPE html>"));
        assertFalse(ZincFileProcessorHelper.hasZincIdColumn("zinc_identifier,smiles"));
    }

    @Test
    public void listingWithOnlyHeaderHasNoContent() throws IOException {
        answerWith(200, "text/csv; charset=utf-8", "zinc_id,smiles\r\n");

        assertFalse(ZincFileProcessorHelper.urlHasContent(listingURL()));
    }

    @Test
    public void redirectToCaptchaStopsProcessing() {
        answerWith(302, "text/html; charset=utf-8", ZincTestFiles.CAPTCHA_REDIRECT_PAGE);

        assertThrows(IllegalStateException.class, () -> ZincFileProcessorHelper.urlHasContent(listingURL()));
    }

    @Test
    public void htmlPageStopsProcessing() {
        // A body that would pass the header check: the content type alone must refuse it
        answerWith(200, "text/html; charset=utf-8", ZincTestFiles.SUBSTANCES_CSV);

        assertThrows(IllegalStateException.class, () -> ZincFileProcessorHelper.urlHasContent(listingURL()));
    }

    @Test
    public void notFoundIsAnIOException() {
        answerWith(404, "text/plain", "Not Found");

        assertThrows(ZincFileProcessorHelper.ListingNotFoundException.class,
            () -> ZincFileProcessorHelper.urlHasContent(listingURL()));
    }

    @Test
    public void serviceUnavailableIsNotANotFound() {
        answerWith(503, "text/plain", "Service Unavailable");

        IOException exception = assertThrows(IOException.class,
            () -> ZincFileProcessorHelper.urlHasContent(listingURL()));
        assertFalse(exception instanceof ZincFileProcessorHelper.ListingNotFoundException);
    }

    @Test
    public void notFoundListingsHaveNoContentButAreNotFailures(@TempDir Path tempDir) throws IOException {
        // 25 orthologs in a row with no listing, then 5 with content
        answerWith(200, "text/csv; charset=utf-8", ZincTestFiles.SUBSTANCES_CSV);
        for (int i = 0; i < 25; i++) {
            this.statusByOrtholog.put(orthologName(i), 404);
        }

        ZincFileProcessorHelper helper = helperFor(writeOrthologsFile(tempDir, orthologsCSV(30)));

        assertEquals(5, helper.getSourceToResourceIdentifiers().size());
    }

    @Test
    public void everyListingNotFoundStopsProcessing(@TempDir Path tempDir) throws IOException {
        answerWith(404, "text/plain", "Not Found");

        ZincFileProcessorHelper helper = helperFor(writeOrthologsFile(tempDir, orthologsCSV(30)));

        IOException exception = assertThrows(IOException.class, helper::getSourceToResourceIdentifiers);
        assertTrue(exception.getMessage().contains("none of 30"), exception.getMessage());
    }

    @Test
    public void noCheckableOrthologStopsProcessing(@TempDir Path tempDir) throws IOException {
        answerWith(200, "text/csv; charset=utf-8", ZincTestFiles.SUBSTANCES_CSV);

        ZincFileProcessorHelper helper = helperFor(writeOrthologsFile(tempDir, orthologsCSV(0)));

        IOException exception = assertThrows(IOException.class, helper::getSourceToResourceIdentifiers);
        assertTrue(exception.getMessage().contains("no ortholog"), exception.getMessage());
        assertEquals(0, this.requestCount.get());
    }

    @Test
    public void processorsRefuseSavedCaptchaPage(@TempDir Path tempDir) throws IOException {
        Path captchaFile = Files.write(
            tempDir.resolve("zinc_uniprot_ortholog.csv"),
            ZincTestFiles.CAPTCHA_REDIRECT_PAGE.getBytes(StandardCharsets.UTF_8)
        );

        assertThrows(IOException.class,
            () -> ZincFileProcessorHelper.get("ZincFDAApproved", captchaFile).getSourceToResourceIdentifiers());
        assertThrows(IOException.class,
            () -> new ZincSubstancesFileProcessor(captchaFile).getSourceToResourceIdentifiers());
        assertThrows(IOException.class,
            () -> new ZincTargetFileProcessor(captchaFile).getSourceToResourceIdentifiers());
    }

    @Test
    public void processorsReadExpectedFiles(@TempDir Path tempDir) throws IOException {
        Path orthologsFile = Files.write(
            tempDir.resolve("zinc_uniprot_ortholog.csv"), ZincTestFiles.ORTHOLOGS_CSV.getBytes(StandardCharsets.UTF_8)
        );
        Path uniProtListFile = Files.write(
            tempDir.resolve("zinc_uniprot_ortholog.txt"), ZincTestFiles.UNIPROT_LIST.getBytes(StandardCharsets.UTF_8)
        );

        assertTrue(new ZincSubstancesFileProcessor(orthologsFile).getSourceToResourceIdentifiers()
            .get("O43451").contains("MGA_HUMAN"));
        assertTrue(new ZincTargetFileProcessor(uniProtListFile).getSourceToResourceIdentifiers()
            .containsKey("O43451"));
    }

    @Test
    public void everyListingFailingStopsProcessing(@TempDir Path tempDir) throws IOException {
        answerWith(503, "text/plain", "Service Unavailable");

        ZincFileProcessorHelper helper = helperFor(writeOrthologsFile(tempDir, ZincTestFiles.ORTHOLOGS_CSV));

        IOException exception = assertThrows(IOException.class, helper::getSourceToResourceIdentifiers);
        assertTrue(exception.getMessage().contains("none of 2"), exception.getMessage());
    }

    @Test
    public void halfTheListingsFailingStillLinksTheRest(@TempDir Path tempDir) throws IOException {
        answerWith(200, "text/csv; charset=utf-8", ZincTestFiles.SUBSTANCES_CSV);
        this.statusByOrtholog.put("MGA_HUMAN", 429);

        ZincFileProcessorHelper helper = helperFor(writeOrthologsFile(tempDir, ZincTestFiles.ORTHOLOGS_CSV));

        Map<String, Set<String>> links = helper.getSourceToResourceIdentifiers();
        assertEquals(Set.of("O60706"), links.keySet());
    }

    @Test
    public void consecutiveFailuresStopBeforeCheckingTheRest(@TempDir Path tempDir) throws IOException {
        answerWith(503, "text/plain", "Service Unavailable");

        ZincFileProcessorHelper helper = helperFor(writeOrthologsFile(tempDir, orthologsCSV(50)));

        assertThrows(IOException.class, helper::getSourceToResourceIdentifiers);
        assertEquals(ZincFileProcessorHelper.MAXIMUM_CONSECUTIVE_FAILURES, this.requestedOrthologs.size());
    }

    @Test
    public void aSuccessResetsTheConsecutiveFailures(@TempDir Path tempDir) throws IOException {
        // 9 failures, 1 success, 9 failures, then 21 successes: never 10 failures in a row, 18 of 40 failed. The
        // early stop is only checked on a failure, and never sees more than half of 20 or more answers failed
        answerWith(200, "text/csv; charset=utf-8", ZincTestFiles.SUBSTANCES_CSV);
        for (int i = 0; i < 19; i++) {
            if (i != 9) {
                this.statusByOrtholog.put(orthologName(i), 503);
            }
        }

        ZincFileProcessorHelper helper = helperFor(writeOrthologsFile(tempDir, orthologsCSV(40)));

        assertEquals(22, helper.getSourceToResourceIdentifiers().size());
        assertEquals(40, this.requestedOrthologs.size());
    }

    @Test
    public void aNotFoundListingResetsTheConsecutiveFailures(@TempDir Path tempDir) throws IOException {
        // 9 failures, 1 not found, 9 failures, then 21 with content: ZINC15 answered in between, so no outage
        answerWith(200, "text/csv; charset=utf-8", ZincTestFiles.SUBSTANCES_CSV);
        for (int i = 0; i < 19; i++) {
            this.statusByOrtholog.put(orthologName(i), i == 9 ? 404 : 503);
        }

        ZincFileProcessorHelper helper = helperFor(writeOrthologsFile(tempDir, orthologsCSV(40)));

        assertEquals(21, helper.getSourceToResourceIdentifiers().size());
    }

    @Test
    public void notFoundListingsDoNotHideFailures(@TempDir Path tempDir) throws IOException {
        // 20 not found, then 3 failures and 2 with content: 3 of the 5 that were not 404 failed
        answerWith(200, "text/csv; charset=utf-8", ZincTestFiles.SUBSTANCES_CSV);
        for (int i = 0; i < 23; i++) {
            this.statusByOrtholog.put(orthologName(i), i < 20 ? 404 : 503);
        }

        ZincFileProcessorHelper helper = helperFor(writeOrthologsFile(tempDir, orthologsCSV(25)));

        IOException exception = assertThrows(IOException.class, helper::getSourceToResourceIdentifiers);
        assertTrue(exception.getMessage().contains("3 of 5"), exception.getMessage());
    }

    @Test
    public void notFoundAndFailedWithNothingFoundStopsProcessing(@TempDir Path tempDir) throws IOException {
        // A wrong listing URL (all 404) with one timeout or error among them
        answerWith(404, "text/plain", "Not Found");
        this.statusByOrtholog.put(orthologName(5), 503);

        ZincFileProcessorHelper helper = helperFor(writeOrthologsFile(tempDir, orthologsCSV(30)));

        IOException exception = assertThrows(IOException.class, helper::getSourceToResourceIdentifiers);
        assertTrue(exception.getMessage().contains("none of 30"), exception.getMessage());
    }

    @Test
    public void mostlyFailingListingsStopBeforeTheEnd(@TempDir Path tempDir) throws IOException {
        // Two of every three fail, never 10 in a row: stops on the first failure once 10 are found (the tenth is
        // TEST27_HUMAN), so after TEST28_HUMAN
        answerWith(200, "text/csv; charset=utf-8", ZincTestFiles.SUBSTANCES_CSV);
        for (int i = 0; i < 100; i++) {
            if (i % 3 != 0) {
                this.statusByOrtholog.put(orthologName(i), 503);
            }
        }

        ZincFileProcessorHelper helper = helperFor(writeOrthologsFile(tempDir, orthologsCSV(100)));

        assertThrows(IOException.class, helper::getSourceToResourceIdentifiers);
        assertEquals(29, this.requestedOrthologs.size());
    }

    @Test
    public void listingsWithOnlyHeadersStopProcessing(@TempDir Path tempDir) throws IOException {
        answerWith(200, "text/csv; charset=utf-8", "zinc_id,smiles\r\n");

        ZincFileProcessorHelper helper = helperFor(writeOrthologsFile(tempDir, orthologsCSV(30)));

        IOException exception = assertThrows(IOException.class, helper::getSourceToResourceIdentifiers);
        assertTrue(exception.getMessage().contains("any substance"), exception.getMessage());
    }

    @Test
    public void aFailureThatRecoversOnRetryIsLinked(@TempDir Path tempDir) throws IOException {
        answerWith(200, "text/csv; charset=utf-8", ZincTestFiles.SUBSTANCES_CSV);
        this.failuresBeforeAnswer.put("MGA_HUMAN", 2);

        ZincFileProcessorHelper helper = helperFor(writeOrthologsFile(tempDir, ZincTestFiles.ORTHOLOGS_CSV));

        assertEquals(Set.of("O43451", "O60706"), helper.getSourceToResourceIdentifiers().keySet());
        assertEquals(4, this.requestCount.get());
        assertEquals(List.of(5000L, 30000L), this.sleeps);
    }

    @Test
    public void aFailureIsRetriedOnlyTwice(@TempDir Path tempDir) throws IOException {
        answerWith(200, "text/csv; charset=utf-8", ZincTestFiles.SUBSTANCES_CSV);
        this.statusByOrtholog.put("MGA_HUMAN", 503);

        ZincFileProcessorHelper helper = helperFor(writeOrthologsFile(tempDir, ZincTestFiles.ORTHOLOGS_CSV));

        assertEquals(Set.of("O60706"), helper.getSourceToResourceIdentifiers().keySet());
        assertEquals(4, this.requestCount.get());
    }

    @Test
    public void notFoundIsNotRetried(@TempDir Path tempDir) throws IOException {
        answerWith(200, "text/csv; charset=utf-8", ZincTestFiles.SUBSTANCES_CSV);
        this.statusByOrtholog.put("MGA_HUMAN", 404);

        ZincFileProcessorHelper helper = helperFor(writeOrthologsFile(tempDir, ZincTestFiles.ORTHOLOGS_CSV));

        assertEquals(Set.of("O60706"), helper.getSourceToResourceIdentifiers().keySet());
        assertEquals(2, this.requestCount.get());
        assertTrue(this.sleeps.isEmpty());
    }

    @Test
    public void retryAfterIsWaitedForWhenLonger(@TempDir Path tempDir) throws IOException {
        answerWith(200, "text/csv; charset=utf-8", ZincTestFiles.SUBSTANCES_CSV);
        this.failuresBeforeAnswer.put("MGA_HUMAN", 2);
        this.retryAfterByOrtholog.put("MGA_HUMAN", "45");

        helperFor(writeOrthologsFile(tempDir, ZincTestFiles.ORTHOLOGS_CSV)).getSourceToResourceIdentifiers();

        assertEquals(List.of(45000L, 45000L), this.sleeps);
    }

    @Test
    public void retryAfterIsCapped(@TempDir Path tempDir) throws IOException {
        answerWith(200, "text/csv; charset=utf-8", ZincTestFiles.SUBSTANCES_CSV);
        this.failuresBeforeAnswer.put("MGA_HUMAN", 1);
        this.retryAfterByOrtholog.put("MGA_HUMAN", "86400");

        helperFor(writeOrthologsFile(tempDir, ZincTestFiles.ORTHOLOGS_CSV)).getSourceToResourceIdentifiers();

        assertEquals(List.of(ZincFileProcessorHelper.MAXIMUM_RETRY_AFTER_IN_MILLISECONDS), this.sleeps);
    }

    @Test
    public void retryAfterOnlyCountsSeconds() {
        assertEquals(45000L, ZincFileProcessorHelper.parseRetryAfterInMilliseconds(" 45 "));
        assertEquals(0L, ZincFileProcessorHelper.parseRetryAfterInMilliseconds("Wed, 21 Oct 2026 07:28:00 GMT"));
        assertEquals(0L, ZincFileProcessorHelper.parseRetryAfterInMilliseconds(null));
        assertEquals(0L, ZincFileProcessorHelper.parseRetryAfterInMilliseconds("-5"));
    }

    @Test
    public void aRunStoppedAtTheEndLeavesNoLinks(@TempDir Path tempDir) throws IOException {
        // As in notFoundListingsDoNotHideFailures, which stops only at the end, then a healthy second try
        answerWith(200, "text/csv; charset=utf-8", ZincTestFiles.SUBSTANCES_CSV);
        for (int i = 0; i < 23; i++) {
            this.statusByOrtholog.put(orthologName(i), i < 20 ? 404 : 503);
        }

        ZincFileProcessorHelper helper = helperFor(writeOrthologsFile(tempDir, orthologsCSV(25)));
        assertThrows(IOException.class, helper::getSourceToResourceIdentifiers);

        this.statusByOrtholog.clear();
        assertEquals(25, helper.getSourceToResourceIdentifiers().size());
    }

    @Test
    public void anEarlyOutageInASparseSubsetDoesNotStopTheRun(@TempDir Path tempDir) throws IOException {
        // 5 found, 9 failures, 1 not found, 9 failures, then 36 found: at the last failure 18 had failed and only 5
        // were found, below MINIMUM_FOUND_FOR_EARLY_STOP
        answerWith(200, "text/csv; charset=utf-8", ZincTestFiles.SUBSTANCES_CSV);
        for (int i = 5; i < 24; i++) {
            this.statusByOrtholog.put(orthologName(i), i == 14 ? 404 : 503);
        }

        ZincFileProcessorHelper helper = helperFor(writeOrthologsFile(tempDir, orthologsCSV(60)));

        assertEquals(41, helper.getSourceToResourceIdentifiers().size());
    }

    @Test
    public void failuresInARowAreNotRetried(@TempDir Path tempDir) throws IOException {
        // TEST0 is retried; TEST1 and TEST2 follow a failure, so each waits as a last retry would and is tried once;
        // TEST2 is found, so TEST3 is retried again, and found
        answerWith(200, "text/csv; charset=utf-8", ZincTestFiles.SUBSTANCES_CSV);
        this.statusByOrtholog.put(orthologName(0), 503);
        this.statusByOrtholog.put(orthologName(1), 503);
        this.failuresBeforeAnswer.put(orthologName(3), 1);

        ZincFileProcessorHelper helper = helperFor(writeOrthologsFile(tempDir, orthologsCSV(6)));

        assertEquals(4, helper.getSourceToResourceIdentifiers().size());
        assertEquals(3 + 1 + 1 + 2 + 1 + 1, this.requestCount.get());
        assertEquals(List.of(5000L, 30000L, 30000L, 30000L, 5000L), this.sleeps);
    }

    @Test
    public void aCheckAfterAFailureWaitsForRetryAfter(@TempDir Path tempDir) throws IOException {
        answerWith(200, "text/csv; charset=utf-8", ZincTestFiles.SUBSTANCES_CSV);
        for (int i = 0; i < 2; i++) {
            this.statusByOrtholog.put(orthologName(i), 429);
            this.retryAfterByOrtholog.put(orthologName(i), "45");
        }

        helperFor(writeOrthologsFile(tempDir, orthologsCSV(5))).getSourceToResourceIdentifiers();

        // TEST0's two retries, then the waits before TEST1 and before TEST2
        assertEquals(List.of(45000L, 45000L, 45000L, 45000L), this.sleeps);
    }

    @Test
    public void aCheckAfterAClientErrorDoesNotWait(@TempDir Path tempDir) throws IOException {
        answerWith(200, "text/csv; charset=utf-8", ZincTestFiles.SUBSTANCES_CSV);
        this.statusByOrtholog.put(orthologName(0), 403);

        helperFor(writeOrthologsFile(tempDir, orthologsCSV(3))).getSourceToResourceIdentifiers();

        assertTrue(this.sleeps.isEmpty(), this.sleeps.toString());
    }

    @Test
    public void refusedConnectionsAreRetried(@TempDir Path tempDir) throws IOException {
        // Nothing listens on the port once the server is stopped
        String template = accessURLTemplate();
        this.httpServer.stop(0);
        ZincFileProcessorHelper helper = new ZincFileProcessorHelper("ZincFDAApproved",
            writeOrthologsFile(tempDir, orthologsCSV(3)), template, this.sleeps::add);

        assertThrows(IOException.class, helper::getSourceToResourceIdentifiers);
        assertEquals(List.of(5000L, 30000L, 30000L, 30000L), this.sleeps);
    }

    @Test
    public void clientErrorsAreNotRetried(@TempDir Path tempDir) throws IOException {
        answerWith(200, "text/csv; charset=utf-8", ZincTestFiles.SUBSTANCES_CSV);
        this.statusByOrtholog.put("MGA_HUMAN", 403);

        ZincFileProcessorHelper helper = helperFor(writeOrthologsFile(tempDir, ZincTestFiles.ORTHOLOGS_CSV));

        assertEquals(Set.of("O60706"), helper.getSourceToResourceIdentifiers().keySet());
        assertEquals(2, this.requestCount.get());
    }

    @ParameterizedTest
    @ValueSource(ints = {408, 429, 500, 502, 504})
    public void temporaryErrorsAreRetried(int status, @TempDir Path tempDir) throws IOException {
        answerWith(200, "text/csv; charset=utf-8", ZincTestFiles.SUBSTANCES_CSV);
        this.statusByOrtholog.put("MGA_HUMAN", status);

        helperFor(writeOrthologsFile(tempDir, ZincTestFiles.ORTHOLOGS_CSV)).getSourceToResourceIdentifiers();

        assertEquals(4, this.requestCount.get());
    }

    @Test
    public void aShorterRetryAfterDoesNotShortenTheWait(@TempDir Path tempDir) throws IOException {
        answerWith(200, "text/csv; charset=utf-8", ZincTestFiles.SUBSTANCES_CSV);
        this.failuresBeforeAnswer.put("MGA_HUMAN", 2);
        this.retryAfterByOrtholog.put("MGA_HUMAN", "1");

        helperFor(writeOrthologsFile(tempDir, ZincTestFiles.ORTHOLOGS_CSV)).getSourceToResourceIdentifiers();

        assertEquals(List.of(5000L, 30000L), this.sleeps);
    }

    @Test
    public void anInterruptWhileWaitingStopsProcessing(@TempDir Path tempDir) throws IOException {
        // The last listing checked fails, and the wait before its retry is interrupted: counted as a failure, 1 of 2
        // would not stop the run
        answerWith(200, "text/csv; charset=utf-8", ZincTestFiles.SUBSTANCES_CSV);
        this.statusByOrtholog.put("ABCC9_HUMAN", 503);
        ZincFileProcessorHelper helper = new ZincFileProcessorHelper("ZincFDAApproved",
            writeOrthologsFile(tempDir, ZincTestFiles.ORTHOLOGS_CSV), accessURLTemplate(),
            milliseconds -> { throw new InterruptedException(); });

        try {
            assertThrows(InterruptedIOException.class, helper::getSourceToResourceIdentifiers);
            assertEquals(2, this.requestCount.get());
        } finally {
            assertTrue(Thread.interrupted(), "the interrupt is kept");
        }
    }

    @Test
    public void anInterruptBetweenChecksStopsProcessing(@TempDir Path tempDir) throws IOException {
        // The interrupt arrives during TEST0's retry, which succeeds (socket reads ignore interrupts): the next check
        // is not made
        answerWith(200, "text/csv; charset=utf-8", ZincTestFiles.SUBSTANCES_CSV);
        this.failuresBeforeAnswer.put(orthologName(0), 1);
        ZincFileProcessorHelper helper = new ZincFileProcessorHelper("ZincFDAApproved",
            writeOrthologsFile(tempDir, orthologsCSV(3)), accessURLTemplate(),
            milliseconds -> Thread.currentThread().interrupt());

        try {
            assertThrows(InterruptedIOException.class, helper::getSourceToResourceIdentifiers);
            assertEquals(2, this.requestCount.get());
        } finally {
            assertTrue(Thread.interrupted(), "the interrupt is kept");
        }
    }

    @Test
    public void aStoppedRunLeavesNoPartialLinks(@TempDir Path tempDir) throws IOException {
        // The first listing is checked, then the next 10 fail
        answerWith(503, "text/plain", "Service Unavailable");
        this.statusByOrtholog.put(orthologName(0), 200);
        this.responseContentType = "text/csv; charset=utf-8";
        this.responseBody = ZincTestFiles.SUBSTANCES_CSV;

        ZincFileProcessorHelper helper = helperFor(writeOrthologsFile(tempDir, orthologsCSV(11)));
        assertThrows(IOException.class, helper::getSourceToResourceIdentifiers);

        this.statusByOrtholog.clear();
        this.responseStatus = 200;
        assertEquals(11, helper.getSourceToResourceIdentifiers().size());
    }

    private Path writeOrthologsFile(Path directory, String contents) throws IOException {
        return Files.write(directory.resolve("zinc_uniprot_ortholog.csv"), contents.getBytes(StandardCharsets.UTF_8));
    }

    private ZincFileProcessorHelper helperFor(Path orthologsFile) {
        return new ZincFileProcessorHelper("ZincFDAApproved", orthologsFile, accessURLTemplate(), this.sleeps::add);
    }

    /** An orthologs.csv with the given number of orthologs, each with its own valid UniProt accession. */
    private static String orthologsCSV(int orthologCount) {
        StringBuilder csv = new StringBuilder("name,description,uniprot,chembl,gene_name\r\n");
        for (int i = 0; i < orthologCount; i++) {
            csv.append(orthologName(i)).append(",Test protein,").append(String.format("P%05d", i))
                .append(",CHEMBL").append(i).append(",GENE").append(i).append("\r\n");
        }
        return csv.toString();
    }

    private static String orthologName(int index) {
        return "TEST" + index + "_HUMAN";
    }

    private void answerWith(int status, String contentType, String body) {
        this.responseStatus = status;
        this.responseContentType = contentType;
        this.responseBody = body;
    }

    private String accessURLTemplate() {
        return "http://127.0.0.1:" + this.httpServer.getAddress().getPort() +
            "/orthologs/###ID###/substances/subsets/fda/";
    }

    private URL listingURL() throws IOException {
        return new URL("http://127.0.0.1:" + this.httpServer.getAddress().getPort() +
            "/orthologs/5HT2C_HUMAN/substances/subsets/fda.csv");
    }
}
