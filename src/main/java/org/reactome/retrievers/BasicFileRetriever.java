package org.reactome.retrievers;

import org.reactome.DownloadInfo;

import java.io.*;
import java.net.HttpURLConnection;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.channels.ReadableByteChannel;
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
        Path localFilePath = getDownloadable().getLocalFilePath();
        Files.createDirectories(localFilePath.toAbsolutePath().getParent());

        HttpURLConnection httpURLConnection = (HttpURLConnection) getResourceFileRemoteURL().openConnection();
        httpURLConnection.addRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8");
        httpURLConnection.addRequestProperty("User-Agent", "Mozilla/5.0");

        httpURLConnection.setConnectTimeout(twoMinutes());
        httpURLConnection.setReadTimeout(twoMinutes());

        // Download to a temporary file and move it into place once complete, so the local file is never seen
        // partially written and a failed download leaves no truncated file behind.
        // Files.createTempFile is deliberately not used: it creates the file owner-only (0600), which the move
        // would carry over to the downloaded file. Creating it without explicit attributes applies the process
        // umask, giving the same permissions a directly written file would have.
        Path temporaryFilePath = localFilePath.toAbsolutePath().resolveSibling(
            localFilePath.getFileName() + "." + UUID.randomUUID() + ".part"
        );
        try {
            try (ReadableByteChannel remoteFileByteChannel = Channels.newChannel(httpURLConnection.getInputStream());
                 FileChannel temporaryFileChannel = FileChannel.open(
                     temporaryFilePath, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {

                long bytesTransferred = temporaryFileChannel.transferFrom(remoteFileByteChannel, 0, Long.MAX_VALUE);

                // A connection dropped part way through the body reads as a normal end of stream, so compare
                // against the advertised length (when the server gives one) to catch a truncated download
                long expectedBytes = httpURLConnection.getContentLengthLong();
                if (expectedBytes >= 0 && bytesTransferred != expectedBytes) {
                    throw new IOException("Incomplete download of " + getResourceFileRemoteURL() + ": received " +
                        bytesTransferred + " of " + expectedBytes + " bytes");
                }
            }
            Files.move(
                temporaryFilePath, localFilePath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE
            );
        } finally {
            Files.deleteIfExists(temporaryFilePath);
        }
    }

    protected int twoMinutes() {
        final int twoMinutesInMilliSeconds = 1000 * 60 * 2;
        return twoMinutesInMilliSeconds;
    }
}