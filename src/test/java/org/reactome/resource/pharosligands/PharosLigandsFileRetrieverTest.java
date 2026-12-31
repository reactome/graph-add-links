package org.reactome.resource.pharosligands;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.reactome.retrievers.TestDownloadables;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.hamcrest.CoreMatchers.equalTo;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Checks that PharosLigandsBasicFileRetriever writes the drug ligands with a Guide to Pharmacology identifier from
 * every page to the local file, and leaves the previous file unchanged when a page fails or the reported count
 * does not match.
 *
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 12/21/2026
 */
public class PharosLigandsFileRetrieverTest {
    private static final String LOCAL_FILE_NAME = "pharos-ligands.tsv";
    private static final String PREVIOUS_FILE_CONTENT = "previous download\n";
    private static final Pattern SKIP_PATTERN = Pattern.compile("skip:(\\d+)");

    // More than one page, and more than the 8 KB a writer buffers, so a writer that is never flushed loses lines
    private static final int LIGAND_COUNT = 1500;
    private static final int RAW_LIGAND_COUNT = LIGAND_COUNT + 2;

    private HttpServer httpServer;
    private volatile boolean failSecondPage;
    private volatile boolean emptyFilteredFirstPage;
    private volatile int reportedCountOffset;
    private volatile boolean countDropsOnSecondPage;
    private Path downloadDirectory;

    @BeforeEach
    public void startServer() throws IOException {
        this.failSecondPage = false;
        this.emptyFilteredFirstPage = false;
        this.reportedCountOffset = 0;
        this.countDropsOnSecondPage = false;
        this.downloadDirectory = Files.createTempDirectory("pharos-ligands-retriever-test");

        this.httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        this.httpServer.createContext("/graphql", this::respondWithLigandsPage);
        this.httpServer.start();
    }

    @AfterEach
    public void stopServer() throws IOException {
        this.httpServer.stop(0);
        TestDownloadables.deleteRecursively(this.downloadDirectory);
    }

    @Test
    public void writesDrugLigandsFromEveryPage() throws IOException {
        getRetriever().downloadFile();

        StringBuilder expectedContent = new StringBuilder();
        for (int i = 0; i < LIGAND_COUNT; i++) {
            expectedContent.append(getGTPIdentifier(i)).append("\t").append(getLigandIdentifier(i)).append("\n");
        }
        assertThat(readLocalFile(), is(equalTo(expectedContent.toString())));
        assertThat(TestDownloadables.listFileNames(this.downloadDirectory), contains(LOCAL_FILE_NAME));
    }

    @Test
    public void emptyFilteredPageDoesNotStopPaging() throws IOException {
        this.emptyFilteredFirstPage = true;

        getRetriever().downloadFile();

        StringBuilder expectedContent = new StringBuilder();
        for (int i = 1000; i < RAW_LIGAND_COUNT; i++) {
            expectedContent.append(getGTPIdentifier(i)).append("\t").append(getLigandIdentifier(i)).append("\n");
        }
        assertThat(readLocalFile(), is(equalTo(expectedContent.toString())));
    }

    @Test
    public void failedPageKeepsPreviousFileAndLeavesNoTemporaryFile() throws IOException {
        Files.write(getLocalFilePath(), PREVIOUS_FILE_CONTENT.getBytes(StandardCharsets.UTF_8));
        this.failSecondPage = true;

        assertThrows(RuntimeException.class, () -> getRetriever().downloadFile());

        assertThat(readLocalFile(), is(equalTo(PREVIOUS_FILE_CONTENT)));
        assertThat(TestDownloadables.listFileNames(this.downloadDirectory), contains(LOCAL_FILE_NAME));
    }

    @Test
    public void rowCountMismatchFailsAndKeepsPreviousFile() throws IOException {
        Files.write(getLocalFilePath(), PREVIOUS_FILE_CONTENT.getBytes(StandardCharsets.UTF_8));
        this.reportedCountOffset = 1;

        assertThrows(RuntimeException.class, () -> getRetriever().downloadFile());

        assertThat(readLocalFile(), is(equalTo(PREVIOUS_FILE_CONTENT)));
        assertThat(TestDownloadables.listFileNames(this.downloadDirectory), contains(LOCAL_FILE_NAME));
    }

    @Test
    public void underreportedCountAtPageBoundaryFails() throws IOException {
        Files.write(getLocalFilePath(), PREVIOUS_FILE_CONTENT.getBytes(StandardCharsets.UTF_8));
        this.reportedCountOffset = -502;

        assertThrows(RuntimeException.class, () -> getRetriever().downloadFile());

        assertThat(readLocalFile(), is(equalTo(PREVIOUS_FILE_CONTENT)));
        assertThat(TestDownloadables.listFileNames(this.downloadDirectory), contains(LOCAL_FILE_NAME));
    }

    @Test
    public void countChangingBetweenPagesFails() throws IOException {
        Files.write(getLocalFilePath(), PREVIOUS_FILE_CONTENT.getBytes(StandardCharsets.UTF_8));
        this.countDropsOnSecondPage = true;

        assertThrows(RuntimeException.class, () -> getRetriever().downloadFile());

        assertThat(readLocalFile(), is(equalTo(PREVIOUS_FILE_CONTENT)));
        assertThat(TestDownloadables.listFileNames(this.downloadDirectory), contains(LOCAL_FILE_NAME));
    }

    private void respondWithLigandsPage(HttpExchange exchange) throws IOException {
        int skip = getSkip(exchange);
        if (this.failSecondPage && skip > 0) {
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
            return;
        }

        int rawLigandCount = this.countDropsOnSecondPage ? 1000 : RAW_LIGAND_COUNT;
        JSONArray ligands = new JSONArray();
        if (this.emptyFilteredFirstPage) {
            if (skip < 1000) {
                for (int i = skip; i < Math.min(skip + 1000, RAW_LIGAND_COUNT); i++) {
                    ligands.put(getLigand(getLigandIdentifier(i), false, getGTPIdentifier(i)));
                }
            } else if (skip < RAW_LIGAND_COUNT) {
                for (int i = skip; i < RAW_LIGAND_COUNT; i++) {
                    ligands.put(getLigand(getLigandIdentifier(i), true, getGTPIdentifier(i)));
                }
            }
        } else if (skip < rawLigandCount) {
            for (int i = skip; i < Math.min(skip + 1000, rawLigandCount); i++) {
                if (i < LIGAND_COUNT) {
                    ligands.put(getLigand(getLigandIdentifier(i), true, getGTPIdentifier(i)));
                } else if (i == LIGAND_COUNT) {
                    // Neither a ligand that is not a drug nor one without a Guide to Pharmacology identifier is written
                    ligands.put(getLigand("NOT_A_DRUG", false, "999999"));
                } else {
                    ligands.put(new JSONObject()
                        .put("ligid", "NO_GTP_IDENTIFIER")
                        .put("name", "NO_GTP_IDENTIFIER")
                        .put("isdrug", true)
                        .put("synonyms", new JSONArray().put(new JSONObject().put("name", "PubChem").put("value", "1"))));
                }
            }
        }

        int reportedCount = RAW_LIGAND_COUNT + this.reportedCountOffset;
        if (this.countDropsOnSecondPage && skip > 0) {
            reportedCount = 1000;
        }
        byte[] body = new JSONObject()
            .put("data", new JSONObject().put("ligands", new JSONObject()
                .put("count", reportedCount)
                .put("ligands", ligands)))
            .toString().getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(200, body.length);
        try (OutputStream responseBody = exchange.getResponseBody()) {
            responseBody.write(body);
        }
    }

    private JSONObject getLigand(String ligandIdentifier, boolean isDrug, String gtpIdentifier) {
        return new JSONObject()
            .put("ligid", ligandIdentifier)
            .put("name", ligandIdentifier)
            .put("isdrug", isDrug)
            .put("synonyms", new JSONArray()
                .put(new JSONObject().put("name", "Guide to Pharmacology").put("value", gtpIdentifier)));
    }

    private int getSkip(HttpExchange exchange) throws IOException {
        ByteArrayOutputStream requestBody = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int bytesRead;
        while ((bytesRead = exchange.getRequestBody().read(buffer)) != -1) {
            requestBody.write(buffer, 0, bytesRead);
        }

        String query = new String(requestBody.toByteArray(), StandardCharsets.UTF_8);
        Matcher skipMatcher = SKIP_PATTERN.matcher(query);
        if (!skipMatcher.find()) {
            throw new IOException("No skip amount in query: " + query);
        }
        return Integer.parseInt(skipMatcher.group(1));
    }

    private String getLigandIdentifier(int index) {
        return String.format("LIG%05d", index);
    }

    private String getGTPIdentifier(int index) {
        return String.valueOf(10000 + index);
    }

    private PharosLigandsFileRetriever.PharosLigandsBasicFileRetriever getRetriever() {
        return new PharosLigandsFileRetriever.PharosLigandsBasicFileRetriever(TestDownloadables.create(
            "PharosLigands", "http://127.0.0.1:" + this.httpServer.getAddress().getPort() + "/graphql",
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
