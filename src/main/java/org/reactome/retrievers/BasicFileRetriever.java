package org.reactome.retrievers;

import org.reactome.DownloadInfo;

import java.io.*;
import java.net.HttpURLConnection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.UUID;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 4/5/2022
 */
public class BasicFileRetriever extends FileRetriever {
    private DownloadInfo.Downloadable downloadable;

    public BasicFileRetriever(DownloadInfo.Downloadable downloadable) {
        super(downloadable);
    }

    @Override
    public void downloadFile() throws IOException {
        HttpURLConnection httpURLConnection = (HttpURLConnection) getResourceFileRemoteURL().openConnection();
        httpURLConnection.addRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8");
        httpURLConnection.addRequestProperty("User-Agent", "Mozilla/5.0");

        httpURLConnection.setConnectTimeout(twoMinutes());
        httpURLConnection.setReadTimeout(twoMinutes());

        try {
            writeLocalFile(outputStream -> transferResponseBody(httpURLConnection, outputStream));
        } finally {
            httpURLConnection.disconnect();
        }
    }

    /**
     * Writes the local file through a temporary file that is moved into place once the writer completes, so the
     * local file is never seen partially written and a failed download leaves no truncated file behind.
     *
     * @param localFileWriter Writes the whole content of the local file to the stream it is given
     * @throws IOException Thrown if writing or moving the file fails; the local file is then left unchanged
     */
    protected void writeLocalFile(LocalFileWriter localFileWriter) throws IOException {
        Path localFilePath = getDownloadable().getLocalFilePath().toAbsolutePath();
        Files.createDirectories(localFilePath.getParent());

        // Files.createTempFile is deliberately not used: it creates the file owner-only (0600), which the move
        // would carry over to the downloaded file. Creating it without explicit attributes applies the process
        // umask, giving the same permissions a directly written file would have.
        Path temporaryFilePath = localFilePath.resolveSibling(
            localFilePath.getFileName() + "." + UUID.randomUUID() + ".part"
        );
        try {
            try (OutputStream temporaryFileOutputStream = Files.newOutputStream(
                     temporaryFilePath, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                localFileWriter.write(temporaryFileOutputStream);
            }
            Files.move(
                temporaryFilePath, localFilePath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE
            );
        } finally {
            Files.deleteIfExists(temporaryFilePath);
        }
    }

    /**
     * Copies the connection's response body to the output stream, failing if fewer bytes arrive than the server
     * advertised.
     */
    protected void transferResponseBody(HttpURLConnection httpURLConnection, OutputStream outputStream)
        throws IOException {

        long bytesTransferred;
        try (InputStream responseBody = httpURLConnection.getInputStream()) {
            bytesTransferred = copy(responseBody, outputStream);
        }

        // A connection dropped part way through the body reads as a normal end of stream, so compare against the
        // advertised length (when the server gives one) to catch a truncated download
        long expectedBytes = httpURLConnection.getContentLengthLong();
        if (expectedBytes >= 0 && bytesTransferred != expectedBytes) {
            throw new IOException("Incomplete download of " + httpURLConnection.getURL() + ": received " +
                bytesTransferred + " of " + expectedBytes + " bytes");
        }
    }

    protected int twoMinutes() {
        final int twoMinutesInMilliSeconds = 1000 * 60 * 2;
        return twoMinutesInMilliSeconds;
    }

    private long copy(InputStream inputStream, OutputStream outputStream) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        long bytesCopied = 0;
        int bytesRead;
        while ((bytesRead = inputStream.read(buffer)) != -1) {
            outputStream.write(buffer, 0, bytesRead);
            bytesCopied += bytesRead;
        }
        return bytesCopied;
    }

    /**
     * Writes the content of a local file.
     */
    @FunctionalInterface
    protected interface LocalFileWriter {
        void write(OutputStream outputStream) throws IOException;
    }
}
