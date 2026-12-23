package org.reactome.resource.pharostargets;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.reactome.retrievers.TestDownloadables;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.hamcrest.CoreMatchers.equalTo;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Checks that PharosTargetsBasicFileRetriever writes every page of targets to the local file, and leaves the
 * previous file unchanged when a page fails.
 *
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 12/21/2026
 */
public class PharosTargetsFileRetrieverTest {
    private static final String LOCAL_FILE_NAME = "pharos-targets.tsv";
    private static final String PREVIOUS_FILE_CONTENT = "previous download\n";
    private static final Pattern SKIP_PATTERN = Pattern.compile("skip:(\\d+)");

    // More than one page, and more than the 8 KB a writer buffers, so a writer that is never flushed loses lines
    private static final int TARGET_COUNT = 1500;

    private HttpServer httpServer;
    private volatile boolean failSecondPage;
    private Path downloadDirectory;

    @BeforeEach
    public void startServer() throws IOException {
        this.failSecondPage = false;
        this.downloadDirectory = Files.createTempDirectory("pharos-targets-retriever-test");

        this.httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        this.httpServer.createContext("/graphql", this::respondWithTargetsPage);
        this.httpServer.start();
    }

    @AfterEach
    public void stopServer() throws IOException {
        this.httpServer.stop(0);
        TestDownloadables.deleteRecursively(this.downloadDirectory);
    }

    @Test
    public void writesTargetsFromEveryPage() throws IOException {
        getRetriever().downloadFile();

        assertThat(readLocalFile(), is(equalTo(String.join("", getExpectedLines()))));
        assertThat(TestDownloadables.listFileNames(this.downloadDirectory), contains(LOCAL_FILE_NAME));
    }

    @Test
    public void failedPageKeepsPreviousFileAndLeavesNoTemporaryFile() throws IOException {
        Files.write(getLocalFilePath(), PREVIOUS_FILE_CONTENT.getBytes(StandardCharsets.UTF_8));
        this.failSecondPage = true;

        assertThrows(RuntimeException.class, () -> getRetriever().downloadFile());

        assertThat(readLocalFile(), is(equalTo(PREVIOUS_FILE_CONTENT)));
        assertThat(TestDownloadables.listFileNames(this.downloadDirectory), contains(LOCAL_FILE_NAME));
    }

    private void respondWithTargetsPage(HttpExchange exchange) throws IOException {
        int skip = getSkip(exchange);
        if (this.failSecondPage && skip > 0) {
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
            return;
        }

        JSONArray targets = new JSONArray();
        for (int i = skip; i < Math.min(skip + 1000, TARGET_COUNT); i++) {
            targets.put(new JSONObject().put("uniprot", getUniProtIdentifier(i)));
        }
        // A target without a UniProt identifier is skipped
        targets.put(new JSONObject());

        byte[] body = new JSONObject()
            .put("data", new JSONObject().put("targets", new JSONObject().put("targets", skip < TARGET_COUNT ?
                targets : new JSONArray())))
            .toString().getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(200, body.length);
        try (OutputStream responseBody = exchange.getResponseBody()) {
            responseBody.write(body);
        }
    }

    private int getSkip(HttpExchange exchange) throws IOException {
        String requestBody = new String(readAll(exchange), StandardCharsets.UTF_8);
        Matcher skipMatcher = SKIP_PATTERN.matcher(requestBody);
        if (!skipMatcher.find()) {
            throw new IOException("No skip amount in query: " + requestBody);
        }
        return Integer.parseInt(skipMatcher.group(1));
    }

    private byte[] readAll(HttpExchange exchange) throws IOException {
        java.io.ByteArrayOutputStream requestBody = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int bytesRead;
        while ((bytesRead = exchange.getRequestBody().read(buffer)) != -1) {
            requestBody.write(buffer, 0, bytesRead);
        }
        return requestBody.toByteArray();
    }

    private List<String> getExpectedLines() {
        List<String> expectedLines = new ArrayList<>();
        for (int i = 0; i < TARGET_COUNT; i++) {
            expectedLines.add(getUniProtIdentifier(i) + "\n");
        }
        return expectedLines;
    }

    private String getUniProtIdentifier(int index) {
        return String.format("P%05d", index);
    }

    private PharosTargetsFileRetriever.PharosTargetsBasicFileRetriever getRetriever() {
        return new PharosTargetsFileRetriever.PharosTargetsBasicFileRetriever(TestDownloadables.create(
            "PharosTargets", "http://127.0.0.1:" + this.httpServer.getAddress().getPort() + "/graphql",
            "", LOCAL_FILE_NAME, this.downloadDirectory
        ));
    }

    private Path getLocalFilePath() {
        return this.downloadDirectory.resolve(LOCAL_FILE_NAME);
    }

    private String readLocalFile() throws IOException {
        return new String(Files.readAllBytes(getLocalFilePath()), StandardCharsets.UTF_8);
    }
}
