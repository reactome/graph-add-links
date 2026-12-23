package org.reactome.utils.zinc;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.reactome.DownloadInfo;
import org.reactome.retrievers.TestDownloadables;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Drives ZincBasicFileRetriever against a local server answering as ZINC15 does.
 */
public class ZincBasicFileRetrieverTest {
    private static final String REMOTE_FILE_NAME = "orthologs.csv";
    private static final String LOCAL_FILE_NAME = "zinc_uniprot_ortholog.csv";
    private static final String PREVIOUS_FILE_CONTENT =
        "name,description,uniprot,chembl,gene_name\r\nPREVIOUS_HUMAN,Previous download,P12345,CHEMBL1,PREV\r\n";

    private HttpServer httpServer;
    private Path downloadDirectory;
    private AtomicInteger requestCount;

    private volatile int responseStatus;
    private volatile String responseContentType;
    private volatile String responseBody;
    private volatile String responseLocation;

    @BeforeEach
    public void startServer() throws IOException {
        this.downloadDirectory = Files.createTempDirectory("zinc-basic-file-retriever-test");
        this.requestCount = new AtomicInteger();
        answerWith(200, "text/csv; charset=utf-8", ZincTestFiles.ORTHOLOGS_CSV);

        this.httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        this.httpServer.createContext("/", exchange -> {
            this.requestCount.incrementAndGet();
            byte[] body = this.responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", this.responseContentType);
            if (this.responseLocation != null) {
                exchange.getResponseHeaders().set("Location", this.responseLocation);
            }
            exchange.sendResponseHeaders(this.responseStatus, body.length);
            try (OutputStream outputStream = exchange.getResponseBody()) {
                outputStream.write(body);
            }
        });
        this.httpServer.start();
    }

    @AfterEach
    public void stopServer() throws IOException {
        this.httpServer.stop(0);
        TestDownloadables.deleteRecursively(this.downloadDirectory);
    }

    @Test
    public void expectedFileIsSaved() throws IOException {
        newRetriever().downloadFileIfNeeded();

        assertEquals(ZincTestFiles.ORTHOLOGS_CSV, readLocalFile());
    }

    @Test
    public void redirectToCaptchaIsRefusedAndPreviousFileKept() throws IOException {
        writePreviousFile();
        answerWith(302, "text/html; charset=utf-8", ZincTestFiles.CAPTCHA_REDIRECT_PAGE);
        // An https to https redirect would otherwise be followed to the CAPTCHA page itself
        this.responseLocation = baseURL() + "captcha/?next=%2Forthologs.csv";

        IOException exception = assertThrows(IOException.class, () -> newRetriever().downloadFile());

        assertTrue(exception.getMessage().contains("HTTP 302"), exception.getMessage());
        assertTrue(exception.getMessage().contains("/captcha/"), exception.getMessage());
        assertFalse(exception.getMessage().contains("next="), "Query string of the redirect is left out");
        assertTrue(exception.getMessage().contains("CAPTCHA"), exception.getMessage());
        assertEquals(1, this.requestCount.get(), "Redirect is not followed");
        assertEquals(PREVIOUS_FILE_CONTENT, readLocalFile());
        assertEquals(Collections.singletonList(LOCAL_FILE_NAME), TestDownloadables.listFileNames(this.downloadDirectory));
    }

    @Test
    public void otherRedirectIsRefusedWithoutBlamingCaptcha() throws IOException {
        answerWith(301, "text/html", "Moved");
        this.responseLocation = baseURL() + "maintenance/";

        IOException exception = assertThrows(IOException.class, () -> newRetriever().downloadFile());

        assertTrue(exception.getMessage().contains("HTTP 301"), exception.getMessage());
        assertFalse(exception.getMessage().contains("CAPTCHA"), exception.getMessage());
    }

    @Test
    public void htmlPageServedWith200IsRefused() throws IOException {
        writePreviousFile();
        answerWith(200, "text/html; charset=utf-8", ZincTestFiles.CAPTCHA_PAGE);

        IOException exception = assertThrows(IOException.class, () -> newRetriever().downloadFile());

        assertTrue(exception.getMessage().contains("text/html"), exception.getMessage());
        assertEquals(PREVIOUS_FILE_CONTENT, readLocalFile());
    }

    @Test
    public void errorStatusIsRefused() throws IOException {
        writePreviousFile();
        answerWith(503, "text/plain", "Service Unavailable");

        IOException exception = assertThrows(IOException.class, () -> newRetriever().downloadFile());

        assertTrue(exception.getMessage().contains("HTTP 503"), exception.getMessage());
        assertFalse(exception.getMessage().contains("CAPTCHA"), "Only a redirect to the CAPTCHA blames it");
        assertEquals(PREVIOUS_FILE_CONTENT, readLocalFile());
    }

    @Test
    public void fileWithoutExpectedHeaderIsRefused() throws IOException {
        writePreviousFile();
        // Served as CSV, but not the orthologs file
        answerWith(200, "text/csv", ZincTestFiles.SUBSTANCES_CSV);

        assertThrows(IOException.class, () -> newRetriever().downloadFile());

        assertEquals(PREVIOUS_FILE_CONTENT, readLocalFile());
    }

    @Test
    public void captchaPageSavedEarlierIsDownloadedAgain() throws IOException {
        // A recent file that is a saved CAPTCHA page, as downloads before this check left behind
        Files.write(localFilePath(), ZincTestFiles.CAPTCHA_REDIRECT_PAGE.getBytes(StandardCharsets.UTF_8));

        newRetriever().downloadFileIfNeeded();

        assertEquals(1, this.requestCount.get());
        assertEquals(ZincTestFiles.ORTHOLOGS_CSV, readLocalFile());
    }

    @Test
    public void captchaPageSavedEarlierIsRemovedWhenDownloadFailsAgain() throws IOException {
        Files.write(localFilePath(), ZincTestFiles.CAPTCHA_REDIRECT_PAGE.getBytes(StandardCharsets.UTF_8));
        answerWith(302, "text/html", ZincTestFiles.CAPTCHA_REDIRECT_PAGE);

        assertThrows(IOException.class, () -> newRetriever().downloadFileIfNeeded());

        assertFalse(Files.exists(localFilePath()), "The saved CAPTCHA page is not left to be processed");
    }

    @Test
    public void recentValidFileIsNotDownloadedAgain() throws IOException {
        writePreviousFile();

        newRetriever().downloadFileIfNeeded();

        assertEquals(0, this.requestCount.get());
        assertEquals(PREVIOUS_FILE_CONTENT, readLocalFile());
    }

    private void answerWith(int status, String contentType, String body) {
        this.responseStatus = status;
        this.responseContentType = contentType;
        this.responseBody = body;
        this.responseLocation = null;
    }

    private ZincBasicFileRetriever newRetriever() {
        DownloadInfo.Downloadable downloadable = TestDownloadables.create(
            "ZincFDAApproved", baseURL(), REMOTE_FILE_NAME, LOCAL_FILE_NAME, this.downloadDirectory
        );
        return new ZincBasicFileRetriever(downloadable, ZincFileFormat.ORTHOLOGS_CSV);
    }

    private String baseURL() {
        return "http://127.0.0.1:" + this.httpServer.getAddress().getPort() + "/";
    }

    private Path localFilePath() {
        return this.downloadDirectory.resolve(LOCAL_FILE_NAME);
    }

    private void writePreviousFile() throws IOException {
        Files.write(localFilePath(), PREVIOUS_FILE_CONTENT.getBytes(StandardCharsets.UTF_8));
    }

    private String readLocalFile() throws IOException {
        return new String(Files.readAllBytes(localFilePath()), StandardCharsets.UTF_8);
    }
}
