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
 * unavailable: a refused connection, an unknown host, no route to it, a connect timeout or an HTTP 503. A timeout
 * waiting for an answer, or an HTTP 502 or 504, can be one slow, large query and never stops the rest.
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
        assertStopsAfterFirst(new HttpStatusException("Unable to connect to url (HTTP 503)", 503));
    }

    @Test
    public void connectTimeoutStopsTheRest() {
        assertStopsAfterFirst(
            new ConnectTimeoutException("Timed out connecting to url", new SocketTimeoutException("connect timed out"))
        );
    }

    @Test
    public void otherHttpErrorStatusDoesNotStopTheRest() throws IOException {
        // A proxy answers 502 or 504 for one slow, large query too
        run("a", new HttpStatusException("Unable to connect to url (HTTP 502)", 502));
        run("b", new HttpStatusException("Unable to connect to url (HTTP 504)", 504));
        run("c", new HttpStatusException("Unable to connect to url (HTTP 500)", 500));
        run("d", new HttpStatusException("Unable to connect to url (HTTP 404)", 404));
        run("e", null);

        IOException e = assertThrows(IOException.class, this.downloadFailures::throwIfAny);

        assertFalse(e instanceof DownloadFailures.ServiceUnavailableException);
        assertEquals(Arrays.asList("a", "b", "c", "d", "e"), this.triedDownloads);
    }

    @Test
    public void readTimeoutsNeverStopTheRest() throws IOException {
        // As when the two largest species, next to each other, are both slow
        run("hsapiens", new SocketTimeoutException("Read timed out"));
        run("mmusculus", new SocketTimeoutException("Read timed out"));
        run("rnorvegicus", new SocketTimeoutException("Read timed out"));
        run("scerevisiae", null);

        IOException e = assertThrows(IOException.class, this.downloadFailures::throwIfAny);

        assertFalse(e instanceof DownloadFailures.ServiceUnavailableException);
        assertEquals(Arrays.asList("hsapiens", "mmusculus", "rnorvegicus", "scerevisiae"), this.triedDownloads);
    }

    @Test
    public void innerFailureCausedByAReadTimeoutDoesNotStopTheRest() throws IOException {
        // As when one species timed out in each of OtherIdentifiers' two parts: not an unavailable service
        run("uniprot", new IOException("1 of 12 downloads failed", new SocketTimeoutException("Read timed out")));
        run("other identifiers",
            new IOException("1 of 12 downloads failed", new SocketTimeoutException("Read timed out")));

        IOException e = assertThrows(IOException.class, this.downloadFailures::throwIfAny);

        assertFalse(e instanceof DownloadFailures.ServiceUnavailableException);
        assertFalse(e.getMessage().contains("unavailable"), e.getMessage());
        assertEquals(Arrays.asList("uniprot", "other identifiers"), this.triedDownloads);
    }

    @Test
    public void stopOnTheLastDownloadNamesNoSkippedDownloads() {
        run("a", null);
        run("b", new ConnectException("Connection refused"));

        IOException e = assertThrows(DownloadFailures.ServiceUnavailableException.class,
            this.downloadFailures::throwIfAny);

        assertTrue(e.getMessage().endsWith("The service looks unavailable"), e.getMessage());
    }

    @Test
    public void cycleOfCausesEndsTheSearch() {
        IOException first = new IOException("first");
        IOException second = new IOException("second", first);
        first.initCause(second);

        assertTimeoutPreemptively(java.time.Duration.ofSeconds(5), () -> {
            run("a", first);
            run("b", null);
        });

        assertEquals(Arrays.asList("a", "b"), this.triedDownloads);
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
