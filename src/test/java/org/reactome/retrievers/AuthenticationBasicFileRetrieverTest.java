package org.reactome.retrievers;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Set;

import static org.hamcrest.CoreMatchers.equalTo;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Checks that AuthenticationBasicFileRetriever sends its credentials and writes the local file through a temporary
 * file: complete, with default permissions, and left unchanged when the download fails.
 *
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 12/21/2026
 */
public class AuthenticationBasicFileRetrieverTest {
    private static final String REMOTE_FILE_NAME = "data.tsv";
    private static final String LOCAL_FILE_NAME = "data.tsv";
    private static final String USER_NAME = "user";
    private static final String PASSWORD = "secret";
    private static final String FILE_CONTENT = "identifier\tname\nA1\tfirst\n";
    private static final String PREVIOUS_FILE_CONTENT = "previous download\n";

    private HttpServer httpServer;
    private volatile boolean truncateResponse;
    private volatile String receivedAuthorization;
    private Path downloadDirectory;

    @BeforeEach
    public void startServer() throws IOException {
        this.truncateResponse = false;
        this.downloadDirectory = Files.createTempDirectory("authentication-file-retriever-test");

        this.httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        this.httpServer.createContext("/" + REMOTE_FILE_NAME, exchange -> {
            this.receivedAuthorization = exchange.getRequestHeaders().getFirst("Authorization");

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
        this.httpServer.start();
    }

    @AfterEach
    public void stopServer() throws IOException {
        this.httpServer.stop(0);
        TestDownloadables.deleteRecursively(this.downloadDirectory);
    }

    @Test
    public void downloadsFileWithCredentials() throws IOException {
        getRetriever().downloadFile();

        String expectedCredentials = java.util.Base64.getEncoder()
            .encodeToString((USER_NAME + ":" + PASSWORD).getBytes(StandardCharsets.UTF_8));
        assertThat(this.receivedAuthorization, is(equalTo("Basic " + expectedCredentials)));
        assertThat(readLocalFile(), is(equalTo(FILE_CONTENT)));
        assertThat(TestDownloadables.listFileNames(this.downloadDirectory), contains(LOCAL_FILE_NAME));
    }

    @Test
    public void interruptedDownloadKeepsPreviousFileAndLeavesNoTemporaryFile() throws IOException {
        Files.write(getLocalFilePath(), PREVIOUS_FILE_CONTENT.getBytes(StandardCharsets.UTF_8));
        this.truncateResponse = true;

        assertThrows(IOException.class, () -> getRetriever().downloadFile());

        assertThat(readLocalFile(), is(equalTo(PREVIOUS_FILE_CONTENT)));
        assertThat(TestDownloadables.listFileNames(this.downloadDirectory), contains(LOCAL_FILE_NAME));
    }

    @Test
    public void downloadedFileHasDefaultPermissions() throws IOException {
        assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));

        // A file created with no explicit attributes gets the permissions the process umask allows
        Path referenceFilePath = Files.createFile(this.downloadDirectory.resolve("reference"));
        Set<PosixFilePermission> defaultPermissions = Files.getPosixFilePermissions(referenceFilePath);

        getRetriever().downloadFile();

        assertThat(Files.getPosixFilePermissions(getLocalFilePath()), is(equalTo(defaultPermissions)));
    }

    private AuthenticationBasicFileRetriever getRetriever() {
        return new AuthenticationBasicFileRetriever(TestDownloadables.create(
            "ENZYME", "http://127.0.0.1:" + this.httpServer.getAddress().getPort() + "/",
            REMOTE_FILE_NAME, LOCAL_FILE_NAME, this.downloadDirectory
        )) {
            @Override
            protected String getUserName() {
                return USER_NAME;
            }

            @Override
            protected String getPassword() {
                return PASSWORD;
            }
        };
    }

    private Path getLocalFilePath() {
        return this.downloadDirectory.resolve(LOCAL_FILE_NAME);
    }

    private String readLocalFile() throws IOException {
        return new String(Files.readAllBytes(getLocalFilePath()), StandardCharsets.UTF_8);
    }
}
