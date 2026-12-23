package org.reactome.utils.zinc;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.reactome.resource.zincsubstances.ZincSubstancesFileProcessor;
import org.reactome.resource.zinctarget.ZincTargetFileProcessor;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Checks that the ZINC processors refuse a saved CAPTCHA page, and that the per-ortholog check refuses redirects and
 * HTML instead of counting them as content or as no content.
 */
public class ZincFileProcessorHelperTest {
    private HttpServer httpServer;

    private volatile int responseStatus;
    private volatile String responseContentType;
    private volatile String responseBody;

    @BeforeEach
    public void startServer() throws IOException {
        this.httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        this.httpServer.createContext("/", exchange -> {
            byte[] body = this.responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", this.responseContentType);
            if (this.responseStatus == 302) {
                exchange.getResponseHeaders().set("Location", "/captcha/?next=%2Forthologs%2F");
            }
            exchange.sendResponseHeaders(this.responseStatus, body.length);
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
        answerWith(200, "text/html; charset=utf-8", ZincTestFiles.CAPTCHA_PAGE);

        assertThrows(IllegalStateException.class, () -> ZincFileProcessorHelper.urlHasContent(listingURL()));
    }

    @Test
    public void notFoundIsAnIOException() {
        answerWith(404, "text/plain", "Not Found");

        assertThrows(IOException.class, () -> ZincFileProcessorHelper.urlHasContent(listingURL()));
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

    private void answerWith(int status, String contentType, String body) {
        this.responseStatus = status;
        this.responseContentType = contentType;
        this.responseBody = body;
    }

    private URL listingURL() throws IOException {
        return new URL("http://127.0.0.1:" + this.httpServer.getAddress().getPort() +
            "/orthologs/5HT2C_HUMAN/substances/subsets/fda.csv");
    }
}
