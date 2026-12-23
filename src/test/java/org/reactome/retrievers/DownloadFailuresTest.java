package org.reactome.retrievers;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * DownloadFailures tries every download after a failure of one download, but stops the rest when the service looks
 * unavailable: a refused connection, an unknown host, no route to it or an HTTP 502, 503 or 504 at once, and
 * timeouts after two in a row.
 */
public class DownloadFailuresTest {

    private final List<String> triedDownloads = new ArrayList<>();
    private final DownloadFailures downloadFailures = new DownloadFailures();

    @Test
    public void noFailureThrowsNothing() throws IOException {
        run("a", null);
        run("b", null);

        this.downloadFailures.throwIfAny();
        assertEquals(Arrays.asList("a", "b"), this.triedDownloads);
    }

    @Test
    public void failureOfOneDownloadDoesNotStopTheRest() {
        run("a", new IOException("EnsEMBL BioMart query a failed: Query ERROR"));
        run("b", new RuntimeException("Unable to connect to url (HTTP 500)"));
        run("c", null);

        IOException e = assertThrows(IOException.class, this.downloadFailures::throwIfAny);

        assertFalse(e instanceof DownloadFailures.ServiceUnavailableException);
        assertTrue(e.getMessage().startsWith("2 of 3 downloads failed"), e.getMessage());
        assertEquals(2, e.getSuppressed().length);
        assertEquals(Arrays.asList("a", "b", "c"), this.triedDownloads);
    }

    @Test
    public void refusedConnectionStopsTheRest() {
        assertStopsAfterFirst(new ConnectException("Connection refused"));
    }

    @Test
    public void unknownHostStopsTheRest() {
        assertStopsAfterFirst(new UnknownHostException("www.ensembl.org"));
    }

    @Test
    public void noRouteToHostStopsTheRest() {
        assertStopsAfterFirst(new NoRouteToHostException("No route to host"));
    }

    @Test
    public void unreachableServiceAsTheCauseStopsTheRest() {
        assertStopsAfterFirst(new RuntimeException("wrapped", new ConnectException("Connection refused")));
    }

    @Test
    public void serviceUnavailableStatusStopsTheRest() {
        for (int statusCode : new int[] {502, 503, 504}) {
            DownloadFailures downloadFailures = new DownloadFailures();
            List<String> triedDownloads = new ArrayList<>();
            for (String downloadName : Arrays.asList("a", "b")) {
                downloadFailures.run(downloadName, () -> {
                    triedDownloads.add(downloadName);
                    throw new HttpStatusException("Unable to connect to url (HTTP " + statusCode + ")", statusCode);
                });
            }

            assertThrows(DownloadFailures.ServiceUnavailableException.class, downloadFailures::throwIfAny);
            assertEquals(Collections.singletonList("a"), triedDownloads, "HTTP " + statusCode);
        }
    }

    @Test
    public void otherHttpErrorStatusDoesNotStopTheRest() throws IOException {
        run("a", new HttpStatusException("Unable to connect to url (HTTP 500)", 500));
        run("b", new HttpStatusException("Unable to connect to url (HTTP 404)", 404));
        run("c", null);

        IOException e = assertThrows(IOException.class, this.downloadFailures::throwIfAny);

        assertFalse(e instanceof DownloadFailures.ServiceUnavailableException);
        assertEquals(Arrays.asList("a", "b", "c"), this.triedDownloads);
    }

    @Test
    public void singleFailureIsTheCause() {
        IOException failure = new IOException("EnsEMBL BioMart query a failed: Query ERROR");
        run("a", failure);
        run("b", null);

        IOException e = assertThrows(IOException.class, this.downloadFailures::throwIfAny);

        assertSame(failure, e.getCause());
        assertEquals(0, e.getSuppressed().length);
    }

    @Test
    public void unavailableServiceReportedByAnInnerDownloadStopsTheRest() {
        // As when the UniProt files stopped early: the other identifier files are not tried either
        assertStopsAfterFirst(new DownloadFailures.ServiceUnavailableException("1 of 1 downloads failed"));
    }

    @Test
    public void oneTimeoutDoesNotStopTheRest() throws IOException {
        run("a", new SocketTimeoutException("Read timed out"));
        run("b", null);
        run("c", new SocketTimeoutException("Read timed out"));
        run("d", null);

        IOException e = assertThrows(IOException.class, this.downloadFailures::throwIfAny);

        assertFalse(e instanceof DownloadFailures.ServiceUnavailableException);
        assertEquals(Arrays.asList("a", "b", "c", "d"), this.triedDownloads);
    }

    @Test
    public void twoTimeoutsInARowStopTheRest() {
        run("a", null);
        run("b", new SocketTimeoutException("Read timed out"));
        run("c", new SocketTimeoutException("connect timed out"));
        run("d", null);
        run("e", null);

        IOException e = assertThrows(DownloadFailures.ServiceUnavailableException.class,
            this.downloadFailures::throwIfAny);

        assertEquals(Arrays.asList("a", "b", "c"), this.triedDownloads);
        assertTrue(e.getMessage().contains("2 of 3 downloads failed"), e.getMessage());
        assertTrue(e.getMessage().contains("2 downloads were not tried: d, e"), e.getMessage());
    }

    @Test
    public void otherFailureBetweenTimeoutsResetsTheCount() throws IOException {
        run("a", new SocketTimeoutException("Read timed out"));
        run("b", new IOException("EnsEMBL BioMart query b failed: Query ERROR"));
        run("c", new SocketTimeoutException("Read timed out"));
        run("d", null);

        assertThrows(IOException.class, this.downloadFailures::throwIfAny);
        assertEquals(Arrays.asList("a", "b", "c", "d"), this.triedDownloads);
    }

    private void assertStopsAfterFirst(Exception failure) {
        run("a", failure);
        run("b", null);
        run("c", null);

        IOException e = assertThrows(DownloadFailures.ServiceUnavailableException.class,
            this.downloadFailures::throwIfAny);

        assertEquals(Arrays.asList("a"), this.triedDownloads);
        assertTrue(e.getMessage().contains("2 downloads were not tried: b, c"), e.getMessage());
        assertSame(failure, e.getCause());
    }

    private void run(String downloadName, Exception failure) {
        this.downloadFailures.run(downloadName, () -> {
            this.triedDownloads.add(downloadName);
            if (failure instanceof IOException) {
                throw (IOException) failure;
            }
            if (failure != null) {
                throw (RuntimeException) failure;
            }
        });
    }
}
