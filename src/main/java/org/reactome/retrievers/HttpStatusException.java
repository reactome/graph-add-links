package org.reactome.retrievers;

/**
 * Thrown when a server answers with an HTTP status other than the one expected. It carries the status so a caller
 * can tell a service that is down (502, 503, 504) from a request that failed on its own.
 */
public class HttpStatusException extends RuntimeException {
    private final int statusCode;

    public HttpStatusException(String message, int statusCode) {
        super(message);
        this.statusCode = statusCode;
    }

    public int getStatusCode() {
        return this.statusCode;
    }

    /**
     * @return true for 502 (Bad Gateway), 503 (Service Unavailable) and 504 (Gateway Timeout), which mean the service
     * itself is down or unreachable rather than this request having failed
     */
    public boolean meansServiceUnavailable() {
        return this.statusCode == 502 || this.statusCode == 503 || this.statusCode == 504;
    }
}
