package org.reactome.otheridentifiers;

import java.io.BufferedWriter;
import java.io.Closeable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.UUID;

/**
 * Replaces an EnsEMBL BioMart file with the rows of every search term. Rows are written to a temporary file in the
 * same directory as each term's query returns them, so only one term's rows are held in memory, and save() moves the
 * temporary file into place. The file never holds a partial download and a fresh download never adds to an old one.
 *
 * <pre>
 * try (EnsEMBLBioMartFileWriter fileWriter = new EnsEMBLBioMartFileWriter(filePath)) {
 *     for (String searchTerm : searchTerms) {
 *         fileWriter.writeRows(queryBioMart(species, searchTerm));
 *     }
 *     fileWriter.save();
 * }
 * </pre>
 *
 * Closing it without a successful save() (a query failed, or there were no rows) removes the temporary file and
 * leaves any existing file untouched.
 */
public class EnsEMBLBioMartFileWriter implements Closeable {
    private final Path filePath;
    private final Path temporaryFilePath;
    private final BufferedWriter temporaryFileWriter;
    private long rowCount;
    private boolean saved;

    /**
     * @param filePath File to replace; its directory is created if missing
     * @throws IOException Thrown if the temporary file can not be created
     */
    public EnsEMBLBioMartFileWriter(Path filePath) throws IOException {
        this.filePath = filePath;

        Path absoluteFilePath = filePath.toAbsolutePath();
        Files.createDirectories(absoluteFilePath.getParent());
        // Files.createTempFile is deliberately not used: it creates the file owner-only (0600), which the move
        // would carry over to the saved file. Creating it without explicit attributes applies the process umask,
        // giving the same permissions a directly written file would have.
        this.temporaryFilePath = absoluteFilePath.resolveSibling(
            absoluteFilePath.getFileName() + "." + UUID.randomUUID() + ".part"
        );
        this.temporaryFileWriter = Files.newBufferedWriter(
            this.temporaryFilePath, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE
        );
    }

    /**
     * Writes rows to the temporary file.
     *
     * @param rows Rows to write, e.g. one search term's BioMart rows
     * @throws IOException Thrown if the rows can not be written
     */
    public void writeRows(List<String> rows) throws IOException {
        for (String row : rows) {
            this.temporaryFileWriter.write(row);
            this.temporaryFileWriter.newLine();
            this.rowCount++;
        }
    }

    /**
     * Replaces the file with the rows written.
     *
     * @throws IOException Thrown if no rows were written (BioMart returned no rows with an identifier), leaving any
     * existing file untouched, or if the file can not be replaced
     */
    public void save() throws IOException {
        if (this.rowCount == 0) {
            throw new IOException(
                "EnsEMBL BioMart returned no rows with an identifier for " + this.filePath +
                "; the file was not replaced"
            );
        }

        // Closed before the move so every buffered row is on disk first; on some systems a file can not be moved
        // while open. Do not move this after the move: on Linux the rows still arrive, so no test would notice.
        this.temporaryFileWriter.close();
        try {
            Files.move(this.temporaryFilePath, this.filePath,
                StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(this.temporaryFilePath, this.filePath, StandardCopyOption.REPLACE_EXISTING);
        }
        this.saved = true;
    }

    /**
     * Removes the temporary file unless save() moved it into place, whatever closing it threw. If both closing the
     * temporary file and removing it fail, the closing failure is thrown with the removal failure added as
     * suppressed.
     */
    @Override
    public void close() throws IOException {
        Throwable closeFailure = null;
        try {
            this.temporaryFileWriter.close();
        } catch (Throwable e) {
            closeFailure = e;
        }

        if (!this.saved) {
            try {
                Files.deleteIfExists(this.temporaryFilePath);
            } catch (IOException e) {
                if (closeFailure == null) {
                    throw e;
                }
                closeFailure.addSuppressed(e);
            }
        }

        // Closing a BufferedWriter throws only an IOException, a RuntimeException or an Error
        if (closeFailure instanceof IOException) {
            throw (IOException) closeFailure;
        }
        if (closeFailure instanceof RuntimeException) {
            throw (RuntimeException) closeFailure;
        }
        if (closeFailure instanceof Error) {
            throw (Error) closeFailure;
        }
    }
}
