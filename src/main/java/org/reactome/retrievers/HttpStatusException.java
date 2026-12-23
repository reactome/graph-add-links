package org.reactome.retrievers;

/**
 * Thrown when a server answers with an HTTP status other than the one expected. It carries the status so a caller
 * can tell a service that says it is unavailable (503) from a request that failed on its own.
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
     * @return true only for 503 (Service Unavailable), the service saying it is down. 502 (Bad Gateway) and 504
     * (Gateway Timeout) are not included: a proxy in front of the service also answers with them for one slow, large
     * query.
     */
    public boolean meansServiceUnavailable() {
        return this.statusCode == 503;
    }
}
