package org.reactome.retrievers;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.reactome.DownloadInfo;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

public class GuideToPharmacologyFileRetrieverTest {
    private static final String VALID_KEY = "valid-key";
    private static final String LIGANDS_CSV =
        "\"# GtoPdb Version: 2026.4 - published: 2026-10-01\"\n" +
        "\"Ligand id\",\"Name\",\"Chebi ID\",\"PubChem CID\"\n" +
        "\"1\",\"ligand\",\"CHEBI:123\",\"456\"\n";
    private static final String LOGIN_PAGE = "<!DOCTYPE html>\n<html><body>Login</body></html>\n";

    @TempDir
    Path downloadDirectory;

    private HttpServer server;
    private volatile String responseBody;
    private volatile String responseContentType;
    private volatile String receivedApiKey;
    private volatile CountDownLatch bothRequestsArrived;
    private final AtomicInteger downloadRequests = new AtomicInteger();

    @BeforeEach
    public void startServer() throws IOException {
        responseBody = LIGANDS_CSV;
        responseContentType = "text/csv";

        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        // Behaves like gtopdb-downloads: a wrong or missing key is redirected to the login page
        server.createContext("/gtopdb-downloads", exchange -> {
            downloadRequests.incrementAndGet();
            receivedApiKey = exchange.getRequestHeaders().getFirst(GuideToPharmacologyFileRetriever.API_KEY_HEADER);
            if (!VALID_KEY.equals(receivedApiKey)) {
                exchange.getResponseHeaders().add("Location", "/login.jsp");
                exchange.sendResponseHeaders(302, -1);
                exchange.close();
                return;
            }
            CountDownLatch latch = bothRequestsArrived;
            if (latch != null) {
                // Hold each response until both downloads are in progress at the same time
                latch.countDown();
                try {
                    latch.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            respond(exchange, responseContentType, responseBody);
        });
        server.createContext("/login.jsp", exchange -> respond(exchange, "text/html;charset=UTF-8", LOGIN_PAGE));
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
    }

    @AfterEach
    public void stopServer() {
        server.stop(0);
    }

    @Test
    public void ligandsDownloadUsesFileQueryParameter() throws IOException {
        DownloadInfo.Downloadable downloadable = new DownloadInfo("GTPLigands").getDownloadables().get(0);

        assertEquals(
            "https://www.guidetopharmacology.org/gtopdb-downloads?file=ligand_id_mapping.csv",
            new GuideToPharmacologyFileRetriever(downloadable).getResourceFileRemoteURL().toString()
        );
    }

    @Test
    public void targetsDownloadUsesFileQueryParameter() throws IOException {
        DownloadInfo.Downloadable downloadable = new DownloadInfo("GTPTargets").getDownloadables().get(0);

        assertEquals(
            "https://www.guidetopharmacology.org/gtopdb-downloads?file=targets_and_families.csv",
            new GuideToPharmacologyFileRetriever(downloadable).getResourceFileRemoteURL().toString()
        );
    }

    @Test
    public void onlyPharmacoDBGuideToPharmacologyDownloadIsDetected() {
        List<DownloadInfo.Downloadable> downloadables = new DownloadInfo("PharmacoDB").getDownloadables();

        assertTrue(GuideToPharmacologyFileRetriever.isGuideToPharmacologyDownload(downloadables.get(0)));
        assertFalse(GuideToPharmacologyFileRetriever.isGuideToPharmacologyDownload(downloadables.get(1)));
    }

    @Test
    public void validKeyDownloadsCSVFile() throws IOException {
        retriever(VALID_KEY).downloadFile();

        assertEquals(VALID_KEY, receivedApiKey);
        assertEquals(LIGANDS_CSV, read(localFile()));
        assertNoPartialFiles();
    }

    @Test
    public void wrongKeyRedirectToLoginPageIsNotFollowedOrSaved() throws IOException {
        writeStaleFile();

        IOException exception = assertThrows(IOException.class, () -> retriever("wrong-key").downloadFile());

        assertTrue(exception.getMessage().contains("302"), exception.getMessage());
        assertTrue(exception.getMessage().contains("/login.jsp"), exception.getMessage());
        assertFalse(Files.exists(localFile()), "no file, stale or login page, may be left for insertion");
        assertNoPartialFiles();
    }

    @Test
    public void missingKeyRemovesPreviousDownload() throws IOException {
        writeStaleFile();

        assertThrows(IllegalStateException.class, () -> retriever(null).downloadFile());

        assertFalse(Files.exists(localFile()), "last release's file must not be left for insertion");
    }

    @Test
    public void htmlResponseIsNotSaved() throws IOException {
        responseContentType = "text/html;charset=UTF-8";
        responseBody = LOGIN_PAGE;

        assertThrows(IOException.class, () -> retriever(VALID_KEY).downloadFile());

        assertFalse(Files.exists(localFile()));
        assertNoPartialFiles();
    }

    @Test
    public void csvResponseWithoutExpectedColumnsIsNotSaved() throws IOException {
        responseBody = "\"Some id\",\"Name\"\n\"1\",\"x\"\n";

        IOException exception = assertThrows(IOException.class, () -> retriever(VALID_KEY).downloadFile());

        assertTrue(exception.getMessage().contains("Chebi ID"), exception.getMessage());
        assertFalse(Files.exists(localFile()));
        assertNoPartialFiles();
    }

    @Test
    public void simultaneousDownloadsOfTheSameFileDoNotShareAPartialFile() throws Exception {
        // GTPLigands and PharmacoDB both download to gtp-ligands.csv, and resources are downloaded in parallel
        bothRequestsArrived = new CountDownLatch(2);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            List<Future<?>> downloads = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                GuideToPharmacologyFileRetriever retriever = retriever(VALID_KEY);
                downloads.add(executor.submit(() -> {
                    retriever.downloadFile();
                    return null;
                }));
            }
            for (Future<?> download : downloads) {
                download.get(30, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdownNow();
        }

        assertEquals(LIGANDS_CSV, read(localFile()));
        assertNoPartialFiles();
    }

    @Test
    public void freshLoginPageIsDownloadedAgain() throws IOException {
        // Under 2 days old but not the CSV, e.g. a login page saved by the code before this change
        Files.write(localFile(), LOGIN_PAGE.getBytes(StandardCharsets.UTF_8));

        retriever(VALID_KEY).downloadFileIfNeeded();

        assertEquals(1, downloadRequests.get());
        assertEquals(LIGANDS_CSV, read(localFile()));
    }

    @Test
    public void freshFileCutOffInItsHeaderRowIsDownloadedAgain() throws IOException {
        String cutOffInHeaderRow = LIGANDS_CSV.substring(0, LIGANDS_CSV.indexOf("\"Chebi ID\""));
        Files.write(localFile(), cutOffInHeaderRow.getBytes(StandardCharsets.UTF_8));

        retriever(VALID_KEY).downloadFileIfNeeded();

        assertEquals(1, downloadRequests.get());
        assertEquals(LIGANDS_CSV, read(localFile()));
    }

    @Test
    public void freshValidFileIsKeptWithoutDownloadingAgain() throws IOException {
        writeStaleFile(); // just written, so fresh

        // Would fail if it downloaded: the fresh file must be neither deleted nor replaced
        retriever("wrong-key").downloadFileIfNeeded();

        assertEquals(0, downloadRequests.get());
        assertEquals(LIGANDS_CSV, read(localFile()));
    }

    @Test
    public void fileOlderThanTwoDaysIsDownloadedAgain() throws IOException {
        writeStaleFile();
        Files.setLastModifiedTime(localFile(), FileTime.from(Instant.now().minus(Duration.ofDays(3))));

        assertThrows(IOException.class, () -> retriever("wrong-key").downloadFileIfNeeded());

        assertEquals(1, downloadRequests.get());
        assertFalse(Files.exists(localFile()), "last release's file must not be left for insertion");
    }

    @Test
    public void failingSimultaneousDownloadDoesNotRemoveTheOtherOnesFile() throws Exception {
        // GTPLigands succeeds while PharmacoDB, downloading the same file at the same time, would fail
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            GuideToPharmacologyFileRetriever succeeding = retriever(VALID_KEY);
            GuideToPharmacologyFileRetriever failing = retriever("wrong-key");
            Future<?> successfulDownload = executor.submit(() -> {
                succeeding.downloadFileIfNeeded();
                return null;
            });
            Future<?> failingDownload = executor.submit(() -> {
                failing.downloadFileIfNeeded();
                return null;
            });

            successfulDownload.get(30, TimeUnit.SECONDS);
            try {
                failingDownload.get(30, TimeUnit.SECONDS);
            } catch (ExecutionException e) {
                // Fails only if it ran first, before the other download put the file in place
            }
        } finally {
            executor.shutdownNow();
        }

        assertEquals(LIGANDS_CSV, read(localFile()));
        assertNoPartialFiles();
    }

    @Test
    public void simultaneousDownloadsIfNeededFetchTheFileOnce() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            List<Future<?>> downloads = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                GuideToPharmacologyFileRetriever retriever = retriever(VALID_KEY);
                downloads.add(executor.submit(() -> {
                    retriever.downloadFileIfNeeded();
                    return null;
                }));
            }
            for (Future<?> download : downloads) {
                download.get(30, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdownNow();
        }

        assertEquals(1, downloadRequests.get());
        assertEquals(LIGANDS_CSV, read(localFile()));
    }

    @Test
    public void downloadedFileKeepsDefaultPermissions() throws IOException {
        assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
        Path directlyWrittenFile = Files.write(downloadDirectory.resolve("direct.csv"), new byte[0]);

        retriever(VALID_KEY).downloadFileIfNeeded();

        // Not owner-only (0600), as a file moved from Files.createTempFile would be
        assertEquals(
            Files.getPosixFilePermissions(directlyWrittenFile), Files.getPosixFilePermissions(localFile())
        );
    }

    @Test
    public void previouslySavedLoginPageIsNotAcceptedAsDownloadedFile() throws IOException {
        GuideToPharmacologyFileRetriever retriever = retriever(VALID_KEY);

        Files.write(localFile(), LOGIN_PAGE.getBytes(StandardCharsets.UTF_8));
        assertFalse(retriever.isExpectedCSVFile(localFile()));

        Files.write(localFile(), LIGANDS_CSV.getBytes(StandardCharsets.UTF_8));
        assertTrue(retriever.isExpectedCSVFile(localFile()));
    }

    private GuideToPharmacologyFileRetriever retriever(String apiKey) {
        // The retriever builds <baseURL>?file=ligand_id_mapping.csv, here against the local server
        DownloadInfo.Downloadable downloadable = TestDownloadables.create(
            "GTPLigands", "http://localhost:" + server.getAddress().getPort() + "/gtopdb-downloads",
            "ligand_id_mapping.csv", "gtp-ligands.csv", downloadDirectory
        );

        return new GuideToPharmacologyFileRetriever(downloadable) {
            @Override
            protected String getApiKey() {
                if (apiKey == null) {
                    throw new IllegalStateException("No Guide to Pharmacology API key found");
                }
                return apiKey;
            }
        };
    }

    private void writeStaleFile() throws IOException {
        Files.write(localFile(), LIGANDS_CSV.getBytes(StandardCharsets.UTF_8));
    }

    private Path localFile() {
        return downloadDirectory.resolve("gtp-ligands.csv");
    }

    private void assertNoPartialFiles() throws IOException {
        try (Stream<Path> files = Files.list(downloadDirectory)) {
            List<Path> partialFiles =
                files.filter(file -> file.getFileName().toString().endsWith(".part")).collect(Collectors.toList());
            assertTrue(partialFiles.isEmpty(), "partial files left behind: " + partialFiles);
        }
    }

    private static String read(Path path) throws IOException {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    private static void respond(HttpExchange exchange, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", contentType);
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream outputStream = exchange.getResponseBody()) {
            outputStream.write(bytes);
        }
    }
}
