package org.reactome.retrievers;

import com.sun.net.httpserver.HttpServer;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.reactome.DownloadInfo;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.hamcrest.CoreMatchers.equalTo;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Checks that retrievers of different resources sharing one local file (e.g. ENZYME and ExplorEnz, which both
 * download enzyme.dat to IntEnz.dat) download it only once when run in separate threads, and that a failed download
 * leaves no partial file behind and keeps any previous file.
 *
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 12/16/2026
 */
public class BasicFileRetrieverConcurrencyTest {
    private static final String REMOTE_FILE_NAME = "enzyme.dat";
    private static final String LOCAL_FILE_NAME = "IntEnz.dat";
    private static final String FILE_CONTENT = "ID   1.1.1.1\nDR   P07327, ADH1A_HUMAN;\n//\n";
    private static final String PREVIOUS_FILE_CONTENT = "ID   previous download\n//\n";
    private static final long SLOW_RESPONSE_MILLISECONDS = 500;

    private HttpServer httpServer;
    private AtomicInteger requestCount;
    private volatile boolean truncateResponse;
    private Path downloadDirectory;

    @BeforeEach
    public void startServer() throws IOException {
        this.requestCount = new AtomicInteger();
        this.truncateResponse = false;
        this.downloadDirectory = Files.createTempDirectory("basic-file-retriever-test");

        this.httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        this.httpServer.createContext("/" + REMOTE_FILE_NAME, exchange -> {
            this.requestCount.incrementAndGet();
            try {
                // Slow enough that a second, unsynchronized download would overlap this one
                Thread.sleep(SLOW_RESPONSE_MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }

            byte[] body = FILE_CONTENT.getBytes(StandardCharsets.UTF_8);
            if (this.truncateResponse) {
                // Promise more bytes than are sent, then drop the connection part way through the body
                exchange.sendResponseHeaders(200, body.length * 10L);
                exchange.getResponseBody().write(body);
                exchange.getResponseBody().flush();
                exchange.close();
                return;
            }
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream responseBody = exchange.getResponseBody()) {
                responseBody.write(body);
            }
        });
        this.httpServer.setExecutor(Executors.newCachedThreadPool());
        this.httpServer.start();
    }

    @AfterEach
    public void stopServer() throws IOException {
        this.httpServer.stop(0);
        try (Stream<Path> paths = Files.walk(this.downloadDirectory)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).collect(Collectors.toList())) {
                Files.deleteIfExists(path);
            }
        }
    }

    @Test
    public void sharedLocalFileDownloadedOnceByConcurrentRetrievers() throws Exception {
        // Separate retriever and Downloadable instances, as two resources (e.g. ENZYME and ExplorEnz) would have
        List<BasicFileRetriever> retrievers = new ArrayList<>();
        retrievers.add(new BasicFileRetriever(getDownloadable()));
        retrievers.add(new BasicFileRetriever(getDownloadable()));

        runConcurrently(retrievers);

        assertThat(this.requestCount.get(), is(equalTo(1)));
        assertThat(getDownloadDirectoryFileNames(), contains(LOCAL_FILE_NAME));
        assertThat(readLocalFile(), is(equalTo(FILE_CONTENT)));
    }

    @Test
    public void interruptedDownloadLeavesNoLocalOrTemporaryFile() throws Exception {
        this.truncateResponse = true;

        BasicFileRetriever retriever = new BasicFileRetriever(getDownloadable());
        boolean downloadFailed = false;
        try {
            retriever.downloadFileIfNeeded();
        } catch (IOException e) {
            downloadFailed = true;
        }

        assertThat(downloadFailed, is(equalTo(true)));
        assertThat(getDownloadDirectoryFileNames(), is(empty()));
    }

    @Test
    public void interruptedDownloadKeepsPreviousFile() throws Exception {
        writePreviousLocalFile();
        this.truncateResponse = true;

        assertThrows(IOException.class, () -> new BasicFileRetriever(getDownloadable()).downloadFile());

        assertThat(readLocalFile(), is(equalTo(PREVIOUS_FILE_CONTENT)));
        assertThat(getDownloadDirectoryFileNames(), contains(LOCAL_FILE_NAME));
    }

    @Test
    public void failedRefreshOfStaleFileKeepsOldFile() throws Exception {
        Path localFilePath = writePreviousLocalFile();
        // Old enough that downloadFileIfNeeded refreshes it
        FileTime staleModifiedTime = FileTime.from(
            Instant.now().minus(Duration.ofDays(3)).truncatedTo(ChronoUnit.SECONDS)
        );
        Files.setLastModifiedTime(localFilePath, staleModifiedTime);
        this.truncateResponse = true;

        assertThrows(IOException.class, () -> new BasicFileRetriever(getDownloadable()).downloadFileIfNeeded());

        // A refresh was attempted, failed, and left the old file as it was
        assertThat(this.requestCount.get(), is(equalTo(1)));
        assertThat(readLocalFile(), is(equalTo(PREVIOUS_FILE_CONTENT)));
        assertThat(getDownloadDirectoryFileNames(), contains(LOCAL_FILE_NAME));
        // Its modified time is unchanged, so it is still stale and the next run tries to refresh it again
        assertThat(Files.getLastModifiedTime(localFilePath), is(equalTo(staleModifiedTime)));
    }

    @Test
    public void downloadedFileHasDefaultPermissions() throws Exception {
        assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));

        // A file created with no explicit attributes gets the permissions the process umask allows
        Path referenceFilePath = Files.createFile(this.downloadDirectory.resolve("reference"));
        Set<PosixFilePermission> defaultPermissions = Files.getPosixFilePermissions(referenceFilePath);

        new BasicFileRetriever(getDownloadable()).downloadFileIfNeeded();

        assertThat(
            Files.getPosixFilePermissions(this.downloadDirectory.resolve(LOCAL_FILE_NAME)),
            is(equalTo(defaultPermissions))
        );
    }

    private void runConcurrently(List<BasicFileRetriever> retrievers) throws Exception {
        ExecutorService executorService = Executors.newFixedThreadPool(retrievers.size());
        CountDownLatch startLatch = new CountDownLatch(1);
        try {
            List<Future<Void>> futures = new ArrayList<>();
            for (BasicFileRetriever retriever : retrievers) {
                futures.add(executorService.submit(() -> {
                    startLatch.await();
                    retriever.downloadFileIfNeeded();
                    return null;
                }));
            }
            startLatch.countDown();

            for (Future<Void> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        } finally {
            executorService.shutdownNow();
        }
    }

    private DownloadInfo.Downloadable getDownloadable() {
        JSONObject downloadJSON = new JSONObject()
            .put("type", "file")
            .put("baseURL", "http://127.0.0.1:" + this.httpServer.getAddress().getPort() + "/")
            .put("fileName", REMOTE_FILE_NAME)
            .put("fileNameIsRegex", false)
            .put("localName", LOCAL_FILE_NAME);

        // Point the local file at the temporary directory instead of the configured download directory
        DownloadInfo downloadInfo = new DownloadInfo("ENZYME");
        return downloadInfo.new Downloadable(downloadJSON) {
            @Override
            public Path getLocalFilePath() {
                return downloadDirectory.resolve(getLocalFileName());
            }
        };
    }

    private List<String> getDownloadDirectoryFileNames() throws IOException {
        try (Stream<Path> paths = Files.list(this.downloadDirectory)) {
            return paths.map(path -> path.getFileName().toString()).sorted().collect(Collectors.toList());
        }
    }

    private Path writePreviousLocalFile() throws IOException {
        return Files.write(
            this.downloadDirectory.resolve(LOCAL_FILE_NAME), PREVIOUS_FILE_CONTENT.getBytes(StandardCharsets.UTF_8)
        );
    }

    private String readLocalFile() throws IOException {
        return new String(Files.readAllBytes(this.downloadDirectory.resolve(LOCAL_FILE_NAME)), StandardCharsets.UTF_8);
    }
}
