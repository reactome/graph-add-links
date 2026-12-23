package org.reactome.otheridentifiers;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.reactome.retrievers.ConnectTimeoutException;
import org.reactome.retrievers.HttpStatusException;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests EnsEMBLBioMartUtils.getContentFromURL against a local HTTP server: redirects and timeouts.
 */
public class EnsEMBLBioMartUtilsHttpTest {

    private static final int CONNECT_TIMEOUT_MILLISECONDS = 5000;
    private static final int READ_TIMEOUT_MILLISECONDS = 5000;
    private static final int SHORT_READ_TIMEOUT_MILLISECONDS = 300;

    private HttpServer server;
    private ExecutorService executor;
    private CountDownLatch releaseStalledResponses;
    private final AtomicReference<String> bioMartResponseBody = new AtomicReference<>();
    private final AtomicReference<String> receivedBioMartQuery = new AtomicReference<>();

    @BeforeEach
    public void startServer() throws IOException {
        releaseStalledResponses = new CountDownLatch(1);
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        executor = Executors.newCachedThreadPool();
        server.setExecutor(executor);

        server.createContext("/content", exchange -> respond(exchange, 200, "line one\nline two\n"));
        server.createContext("/missing", exchange -> respond(exchange, 404, "not here\n"));
        // /redirect/{status}/{hops}: redirects with the status, through the number of hops, to /content
        server.createContext("/redirect/", exchange -> {
            String[] parts = exchange.getRequestURI().getPath().split("/");
            int status = Integer.parseInt(parts[2]);
            int hops = Integer.parseInt(parts[3]);
            String location = hops <= 1 ? "/content" : "/redirect/" + status + "/" + (hops - 1);
            redirect(exchange, status, location);
        });
        server.createContext("/absolute-redirect", exchange ->
            redirect(exchange, 308, "http://" + hostAndPort() + "/content"));
        server.createContext("/redirect-without-location", exchange -> respond(exchange, 308, ""));
        server.createContext("/loop", exchange -> redirect(exchange, 308, "/loop"));
        // Relative redirects at different path depths: each Location must be resolved against the url that sent it
        server.createContext("/deep/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            if (path.equals("/deep/a/b/start")) {
                redirect(exchange, 308, "../c/next");
            } else if (path.equals("/deep/a/c/next")) {
                redirect(exchange, 302, "final");
            } else if (path.equals("/deep/a/c/final")) {
                respond(exchange, 200, "deep content\n");
            } else {
                respond(exchange, 404, "");
            }
        });
        server.createContext("/redirect-to-file", exchange -> redirect(exchange, 308, "file:///etc/hostname"));
        server.createContext("/redirect-to-ftp", exchange -> redirect(exchange, 302, "ftp://example.org/file"));
        server.createContext("/stall-before-response", exchange -> {
            awaitRelease();
            respond(exchange, 200, "too late\n");
        });
        server.createContext("/stall-mid-body", exchange -> {
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream body = exchange.getResponseBody()) {
                body.write("first line\n".getBytes(StandardCharsets.UTF_8));
                body.flush();
                awaitRelease();
                body.write("second line\n".getBytes(StandardCharsets.UTF_8));
            }
        });

        // Stands in for BioMart's martservice: records the query and answers with bioMartResponseBody
        server.createContext("/martservice", exchange -> {
            String rawQuery = exchange.getRequestURI().getRawQuery();
            receivedBioMartQuery.set(URLDecoder.decode(rawQuery.substring("query=".length()), "UTF-8"));
            respond(exchange, 200, bioMartResponseBody.get());
        });

        server.start();
    }

    @AfterEach
    public void stopServer() throws InterruptedException {
        releaseStalledResponses.countDown();
        server.stop(0);
        executor.shutdownNow();
        executor.awaitTermination(5, TimeUnit.SECONDS);
    }

    @Test
    public void readsContentWithoutRedirect() throws IOException {
        assertEquals(Arrays.asList("line one", "line two"), get("/content"));
    }

    @ParameterizedTest
    @ValueSource(ints = {301, 302, 303, 307, 308})
    public void followsRedirect(int status) throws IOException {
        assertEquals(Arrays.asList("line one", "line two"), get("/redirect/" + status + "/1"));
    }

    @Test
    public void followsAbsoluteRedirect() throws IOException {
        assertEquals(Arrays.asList("line one", "line two"), get("/absolute-redirect"));
    }

    @ParameterizedTest
    @ValueSource(ints = {301, 302, 303, 307, 308})
    public void followsUpToMaximumRedirects(int status) throws IOException {
        assertEquals(
            Arrays.asList("line one", "line two"),
            get("/redirect/" + status + "/" + EnsEMBLBioMartUtils.MAX_REDIRECTS)
        );
    }

    // For 301/302/303/307 this also checks that HttpURLConnection is not following redirects itself, which would
    // bypass the limit (it follows up to 20)
    @ParameterizedTest
    @ValueSource(ints = {301, 302, 303, 307, 308})
    public void refusesMoreThanMaximumRedirects(int status) {
        RuntimeException e = assertThrows(RuntimeException.class,
            () -> get("/redirect/" + status + "/" + (EnsEMBLBioMartUtils.MAX_REDIRECTS + 1)));
        assertTrue(e.getMessage().contains("Too many redirects"), e.getMessage());
    }

    @Test
    public void resolvesEachRelativeRedirectAgainstTheUrlThatSentIt() throws IOException {
        assertEquals(Arrays.asList("deep content"), get("/deep/a/b/start"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/redirect-to-file", "/redirect-to-ftp"})
    public void refusesRedirectToNonHttpUrl(String path) {
        IOException e = assertThrows(IOException.class, () -> get(path));
        assertTrue(e.getMessage().contains("non-HTTP"), e.getMessage());
    }

    // An https to http redirect cannot be served by the local http-only server, so the rule is tested on
    // resolveRedirect, the one call the redirect loop makes to both resolve and check each Location
    @Test
    public void refusesRedirectFromHttpsToHttp() {
        IOException e = assertThrows(IOException.class, () -> EnsEMBLBioMartUtils.resolveRedirect(
            new URL("https://www.ensembl.org/biomart/martservice?query=x"),
            "http://jun2026.archive.ensembl.org/biomart/martservice?query=x"
        ));
        assertTrue(e.getMessage().contains("insecure"), e.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://a.org/x http://b.org/y", "http://a.org/x https://b.org/y",
        "https://a.org/x https://b.org/y", "https://a.org/biomart/x ../y https://a.org/y"})
    public void allowsRedirectBetweenHttpUrlsWithoutDowngrade(String fromLocationAndExpected) throws IOException {
        String[] parts = fromLocationAndExpected.split(" ");
        String expected = parts.length > 2 ? parts[2] : parts[1];
        assertEquals(new URL(expected), EnsEMBLBioMartUtils.resolveRedirect(new URL(parts[0]), parts[1]));
    }

    @Test
    public void refusesRedirectLoop() {
        RuntimeException e = assertThrows(RuntimeException.class, () -> get("/loop"));
        assertTrue(e.getMessage().contains("Too many redirects"), e.getMessage());
    }

    @Test
    public void redirectWithoutLocationIsReportedWithStatus() {
        RuntimeException e = assertThrows(RuntimeException.class, () -> get("/redirect-without-location"));
        assertTrue(e.getMessage().contains("HTTP 308"), e.getMessage());
    }

    @Test
    public void errorStatusIsReportedWithStatusAndUrl() {
        HttpStatusException e = assertThrows(HttpStatusException.class, () -> get("/missing"));
        assertTrue(e.getMessage().contains("HTTP 404"), e.getMessage());
        assertTrue(e.getMessage().contains("/missing"), e.getMessage());
        assertEquals(404, e.getStatusCode());
    }

    @Test
    public void serviceUnavailableStatusIsReportedWithItsStatus() {
        server.createContext("/unavailable", exchange -> respond(exchange, 503, "Service Unavailable\n"));

        HttpStatusException e = assertThrows(HttpStatusException.class, () -> get("/unavailable"));
        assertEquals(503, e.getStatusCode());
        assertTrue(e.meansServiceUnavailable());
    }

    @Test
    public void errorStatusAfterRedirectReportsFinalUrl() {
        server.createContext("/redirect-to-missing", exchange -> redirect(exchange, 308, "/missing"));

        RuntimeException e = assertThrows(RuntimeException.class, () -> get("/redirect-to-missing"));
        assertTrue(e.getMessage().contains("/missing (HTTP 404)"), e.getMessage());
    }

    @Test
    public void timesOutWaitingForResponse() {
        // The server accepted the connection, so this is not a connect timeout: one slow query is not an outage
        assertTimeoutPreemptively(java.time.Duration.ofSeconds(5), () -> {
            SocketTimeoutException e = assertThrows(SocketTimeoutException.class,
                () -> getWithReadTimeout("/stall-before-response", SHORT_READ_TIMEOUT_MILLISECONDS));
            assertFalse(e instanceof ConnectTimeoutException, e.toString());
        });
    }

    @Test
    public void timesOutWhenResponseStallsMidBody() {
        assertTimeoutPreemptively(java.time.Duration.ofSeconds(5), () ->
            assertThrows(SocketTimeoutException.class,
                () -> getWithReadTimeout("/stall-mid-body", SHORT_READ_TIMEOUT_MILLISECONDS))
        );
    }

    @Test
    public void stalledConnectionIsAConnectTimeout() throws IOException {
        // A server that accepts the TCP connection but never answers the TLS handshake: the connection is never
        // established, so this is a connect timeout, which stops a resource's remaining downloads, not a read timeout
        // waiting for one slow query's answer. The handshake is bounded by the read timeout.
        try (ServerSocket silentServer = new ServerSocket(0, 50, InetAddress.getLoopbackAddress())) {
            URL url = new URL("https://" + silentServer.getInetAddress().getHostAddress() + ":" +
                silentServer.getLocalPort() + "/martservice");

            assertTimeoutPreemptively(java.time.Duration.ofSeconds(5), () ->
                assertThrows(ConnectTimeoutException.class, () -> EnsEMBLBioMartUtils.getContentFromURL(
                    url, CONNECT_TIMEOUT_MILLISECONDS, SHORT_READ_TIMEOUT_MILLISECONDS))
            );
        }
    }

    @Test
    public void queryBioMartReturnsRowsOfCompletedResponse() throws IOException {
        bioMartResponseBody.set(
            "ENSG00000139618\tENST00000380152\tENSP00000369497\tP51587\n" +
            "[success]\n"
        );

        assertEquals(
            Arrays.asList("ENSG00000139618\tENST00000380152\tENSP00000369497\tP51587"),
            queryBioMart("hsapiens", "uniprotswissprot")
        );
        String query = receivedBioMartQuery.get();
        assertTrue(query.contains("completionStamp=\"1\""), query);
        assertTrue(query.contains("<Dataset name=\"hsapiens_gene_ensembl\""), query);
        assertTrue(query.contains("<Attribute name=\"uniprotswissprot\" />"), query);
    }

    @Test
    public void queryBioMartRefusesQueryError() {
        // As BioMart answers an unknown dataset, with HTTP 200
        bioMartResponseBody.set(
            "Query ERROR: caught BioMart::Exception::Usage: WITHIN Virtual Schema : default, " +
            "Dataset nosuchspecies_gene_ensembl NOT FOUND\n"
        );

        IOException e = assertThrows(IOException.class, () -> queryBioMart("nosuchspecies", "uniprotswissprot"));
        assertTrue(e.getMessage().contains("NOT FOUND"), e.getMessage());
    }

    @Test
    public void queryBioMartRefusesResponseWithoutCompletionStamp() {
        // A download cut off part way through: rows, but no final [success]
        bioMartResponseBody.set(
            "ENSG00000139618\tENST00000380152\tENSP00000369497\tP51587\n" +
            "ENSG00000141510\tENST00000269305\tENSP00000269305\tP04637\n"
        );

        IOException e = assertThrows(IOException.class, () -> queryBioMart("hsapiens", "uniprotswissprot"));
        assertTrue(e.getMessage().contains("incomplete"), e.getMessage());
    }

    private List<String> queryBioMart(String bioMartSpeciesName, String searchTerm) throws IOException {
        return EnsEMBLBioMartUtils.queryBioMart(
            "http://" + hostAndPort() + "/martservice?", bioMartSpeciesName, searchTerm,
            CONNECT_TIMEOUT_MILLISECONDS, READ_TIMEOUT_MILLISECONDS
        );
    }

    private List<String> get(String path) throws IOException {
        return getWithReadTimeout(path, READ_TIMEOUT_MILLISECONDS);
    }

    private List<String> getWithReadTimeout(String path, int readTimeoutMilliseconds) throws IOException {
        return EnsEMBLBioMartUtils.getContentFromURL(
            new URL("http://" + hostAndPort() + path), CONNECT_TIMEOUT_MILLISECONDS, readTimeoutMilliseconds
        );
    }

    private String hostAndPort() {
        return server.getAddress().getHostString() + ":" + server.getAddress().getPort();
    }

    private void awaitRelease() {
        try {
            releaseStalledResponses.await(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void redirect(HttpExchange exchange, int status, String location) throws IOException {
        exchange.getResponseHeaders().set("Location", location);
        respond(exchange, status, "");
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        try (OutputStream responseBody = exchange.getResponseBody()) {
            responseBody.write(bytes);
        }
    }
}
