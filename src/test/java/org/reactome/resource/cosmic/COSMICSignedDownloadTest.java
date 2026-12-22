package org.reactome.resource.cosmic;

import com.sun.net.httpserver.HttpServer;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.reactome.DownloadInfo;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The download from the signed URL, against a local server: a failure's message must not hold the signed URL,
 * which Main would log.
 */
public class COSMICSignedDownloadTest {
    private static final String LOCAL_FILE_NAME = "Cosmic_Genes_Tsv_GRCh38.tar";
    private static final String SIGNATURE = "X-Amz-Signature=0123456789abcdef";
    private static final int TEST_TIMEOUT_MILLISECONDS = 5000;
    private static final byte[] FILE_CONTENT = "the COSMIC archive".getBytes(StandardCharsets.UTF_8);

    private HttpServer server;
    private Path downloadDirectory;

    @BeforeEach
    public void startServer() throws IOException {
        this.downloadDirectory = Files.createTempDirectory("cosmic-signed-download-test");

        this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        this.server.createContext("/forbidden", exchange -> {
            exchange.sendResponseHeaders(403, -1);
            exchange.close();
        });
        this.server.createContext("/missing", exchange -> {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        this.server.createContext("/truncated", exchange -> {
            // Promise more bytes than are sent, then drop the connection part way through the body
            exchange.sendResponseHeaders(200, FILE_CONTENT.length * 10L);
            exchange.getResponseBody().write(FILE_CONTENT);
            exchange.getResponseBody().flush();
            exchange.close();
        });
        this.server.createContext("/file", exchange -> {
            exchange.sendResponseHeaders(200, FILE_CONTENT.length);
            try (OutputStream responseBody = exchange.getResponseBody()) {
                responseBody.write(FILE_CONTENT);
            }
        });
        this.server.start();
    }

    @AfterEach
    public void stopServer() throws IOException {
        this.server.stop(0);
        try (Stream<Path> paths = Files.walk(this.downloadDirectory)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).collect(Collectors.toList())) {
                Files.deleteIfExists(path);
            }
        }
    }

    @Test
    public void forbiddenSignedURLFailsWithoutTheURL() {
        IOException e = assertThrows(IOException.class, () -> retriever().downloadFromSignedURL(signedURL("forbidden")));

        assertHoldsNoSignedURL(e);
        assertTrue(e.getMessage().contains("403"), e.getMessage());
        assertFalse(Files.exists(localFile()));
        assertEquals(0, downloadDirectoryFileNames().size(), "no partial file is left: " + downloadDirectoryFileNames());
    }

    @Test
    public void missingSignedURLFailsWithoutTheURL() {
        // The JDK throws FileNotFoundException for a 404, with the URL as its whole message
        IOException e = assertThrows(IOException.class, () -> retriever().downloadFromSignedURL(signedURL("missing")));

        assertHoldsNoSignedURL(e);
        assertTrue(e.getMessage().contains("404"), e.getMessage());
    }

    @Test
    public void truncatedDownloadFailsWithoutTheURL() {
        IOException e = assertThrows(IOException.class, () -> retriever().downloadFromSignedURL(signedURL("truncated")));

        assertHoldsNoSignedURL(e);
        assertFalse(Files.exists(localFile()));
    }

    @Test
    public void failedDownloadLeavesThePreviousFileUnchanged() throws IOException {
        Files.write(localFile(), "previous download".getBytes(StandardCharsets.UTF_8));

        assertThrows(IOException.class, () -> retriever().downloadFromSignedURL(signedURL("forbidden")));

        assertEquals("previous download", new String(Files.readAllBytes(localFile()), StandardCharsets.UTF_8));
    }

    @Test
    public void localFileWriteErrorIsThrownUnchanged() {
        IOException diskFull = new IOException("No space left on device");
        COSMICFileRetriever.COSMICAuthenticationFileRetriever retriever =
            new COSMICFileRetriever.COSMICAuthenticationFileRetriever(downloadable()) {
                @Override
                protected int twoMinutes() {
                    return TEST_TIMEOUT_MILLISECONDS;
                }

                @Override
                protected void writeLocalFile(LocalFileWriter localFileWriter) throws IOException {
                    // Every write to the local file fails, as on a full disk
                    localFileWriter.write(new OutputStream() {
                        @Override
                        public void write(int b) throws IOException {
                            throw diskFull;
                        }
                    });
                }
            };

        IOException e = assertThrows(IOException.class, () -> retriever.downloadFromSignedURL(signedURL("file")));

        assertSame(diskFull, e, "a local disk error is not reported as a failed download: " + e);
    }

    @Test
    public void runtimeExceptionWritingTheLocalFileIsThrownUnchanged() {
        IllegalStateException localError = new IllegalStateException("local stream closed");
        COSMICFileRetriever.COSMICAuthenticationFileRetriever retriever =
            new COSMICFileRetriever.COSMICAuthenticationFileRetriever(downloadable()) {
                @Override
                protected int twoMinutes() {
                    return TEST_TIMEOUT_MILLISECONDS;
                }

                @Override
                protected void writeLocalFile(LocalFileWriter localFileWriter) throws IOException {
                    localFileWriter.write(new OutputStream() {
                        @Override
                        public void write(int b) {
                            throw localError;
                        }
                    });
                }
            };

        IllegalStateException e =
            assertThrows(IllegalStateException.class, () -> retriever.downloadFromSignedURL(signedURL("file")));

        assertSame(localError, e);
    }

    @Test
    public void runtimeExceptionFromTheConnectionFailsWithoutTheURL() throws IOException {
        // A RuntimeException naming the URL while connecting; getResponseCode() then throws one again, wrapping it
        ProxySelector defaultProxySelector = ProxySelector.getDefault();
        ProxySelector.setDefault(new ProxySelector() {
            @Override
            public List<Proxy> select(URI uri) {
                if (uri.toString().contains(SIGNATURE)) {
                    throw new IllegalArgumentException("cannot route " + uri);
                }
                return defaultProxySelector.select(uri);
            }

            @Override
            public void connectFailed(URI uri, SocketAddress address, IOException e) {
                defaultProxySelector.connectFailed(uri, address, e);
            }
        });
        try {
            URL signedURL = signedURL("file");
            IOException e = assertThrows(IOException.class, () -> retriever().downloadFromSignedURL(signedURL));

            assertHoldsNoSignedURL(e);
            assertTrue(e.getMessage().contains("no HTTP response"), e.getMessage());
            assertTrue(e.getMessage().contains("IllegalArgumentException"), e.getMessage());
        } finally {
            ProxySelector.setDefault(defaultProxySelector);
        }
    }

    @Test
    public void garbledStatusLineFailsWithoutTheURL() throws Exception {
        try (ServerSocket rawServer = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            Thread answer = new Thread(() -> {
                try (Socket socket = rawServer.accept()) {
                    socket.getInputStream().read(new byte[8192]);
                    socket.getOutputStream().write("HTTP/1.1 abc\r\nContent-Length: 0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                    socket.getOutputStream().flush();
                } catch (IOException ignored) {
                    // The test fails on the client side if the server does not answer
                }
            });
            answer.start();

            URL garbled = new URL("http://127.0.0.1:" + rawServer.getLocalPort() + "/file?" + SIGNATURE);
            IOException e = assertThrows(IOException.class, () -> retriever().downloadFromSignedURL(garbled));
            answer.join(5000);

            assertHoldsNoSignedURL(e);
            assertTrue(e.getMessage().contains("no valid HTTP response"), e.getMessage());
        }
    }

    @Test
    public void signedURLIsDownloadedToTheLocalFile() throws IOException {
        retriever().downloadFromSignedURL(signedURL("file"));

        assertArrayEquals(FILE_CONTENT, Files.readAllBytes(localFile()));
    }

    private void assertHoldsNoSignedURL(IOException e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            assertFalse(String.valueOf(t.getMessage()).contains(SIGNATURE), "message holds the signed URL: " + t);
            assertFalse(String.valueOf(t.getMessage()).contains("127.0.0.1"), "message holds the signed URL: " + t);
        }
        assertNull(e.getCause(), "the original exception, whose message holds the URL, is not kept as the cause");
    }

    private URL signedURL(String path) throws IOException {
        return new URL("http://127.0.0.1:" + this.server.getAddress().getPort() + "/" + path +
            "?X-Amz-Algorithm=AWS4-HMAC-SHA256&X-Amz-Expires=3600&" + SIGNATURE);
    }

    private COSMICFileRetriever.COSMICAuthenticationFileRetriever retriever() {
        return new COSMICFileRetriever.COSMICAuthenticationFileRetriever(downloadable()) {
            @Override
            protected int twoMinutes() {
                // So a test that goes wrong fails in seconds rather than waiting on the 2-minute timeouts
                return TEST_TIMEOUT_MILLISECONDS;
            }
        };
    }

    private DownloadInfo.Downloadable downloadable() {
        JSONObject downloadJSON = new JSONObject()
            .put("type", "file")
            .put("localName", LOCAL_FILE_NAME);

        // Point the local file at the temporary directory instead of the configured download directory
        return new DownloadInfo("COSMIC").new Downloadable(downloadJSON) {
            @Override
            public Path getLocalFilePath() {
                return downloadDirectory.resolve(getLocalFileName());
            }
        };
    }

    private Path localFile() {
        return this.downloadDirectory.resolve(LOCAL_FILE_NAME);
    }

    private List<String> downloadDirectoryFileNames() {
        try (Stream<Path> paths = Files.list(this.downloadDirectory)) {
            return paths.map(path -> path.getFileName().toString()).collect(Collectors.toList());
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }
}
