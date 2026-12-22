package org.reactome.retrievers;

import org.reactome.DownloadInfo;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 * Created 7/9/2024
 */
public abstract class SingleRetriever {
    // One lock per local file, shared by every retriever in this JVM, so resources that download to the same
    // local file (e.g. ENZYME and ExplorEnz both use IntEnz.dat) never write it at the same time
    private static final ConcurrentMap<Path, Object> LOCAL_FILE_LOCKS = new ConcurrentHashMap<>();

    private DownloadInfo.Downloadable downloadable;

    public SingleRetriever(DownloadInfo.Downloadable downloadable) {
        this.downloadable = downloadable;
    }

    public void downloadFileIfNeeded() throws IOException {
        Path localFilePath = getDownloadable().getLocalFilePath().toAbsolutePath().normalize();
        Object localFileLock = LOCAL_FILE_LOCKS.computeIfAbsent(localFilePath, k -> new Object());

        synchronized (localFileLock) {
            // Checked while holding the lock: a thread that waited on another's download of the same local file
            // finds it fresh and skips downloading it again
            if (shouldDownloadFile()) {
                downloadFile();
            }
        }
    }

    public abstract void downloadFile() throws IOException;

    protected boolean isFileOld() {
        return isFileMoreThan2DaysOld();
    }

    protected boolean fileExists() {
        return Files.exists(getDownloadable().getLocalFilePath());
    }

    protected boolean isFileZeroSize() {
        return getDownloadable().getLocalFilePath().toFile().length() == 0;
    }

    protected boolean shouldDownloadFile() {
        return !fileExists() || isFileZeroSize() || isFileOld();
    }

    protected DownloadInfo.Downloadable getDownloadable() {
        return this.downloadable;
    }

    private boolean isFileMoreThan2DaysOld() {
        File file = getDownloadable().getLocalFilePath().toFile();

        Instant lastModifiedTime = Instant.ofEpochMilli(file.lastModified());
        Instant currentTime = Instant.now();

        Duration fileAge = Duration.between(lastModifiedTime, currentTime);

        return fileAge.toDays() > 2;
    }
}
