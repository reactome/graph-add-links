package org.reactome.retrievers;

import java.net.SocketTimeoutException;

/**
 * A timeout while establishing the connection, before any request is sent: the server did not accept the connection
 * in time (bounded by the connect timeout), or, for HTTPS, did not complete the TLS handshake (bounded by the read
 * timeout). Neither depends on the size of the query, so unlike a timeout while waiting for an answer, which can be
 * one slow, large query, this means the service is unreachable. It is a SocketTimeoutException, so code that handles
 * timeouts in general handles it too.
 */
public class ConnectTimeoutException extends SocketTimeoutException {

    public ConnectTimeoutException(String message, SocketTimeoutException cause) {
        super(message);
        initCause(cause);
    }
}
