package org.reactome.utils;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.*;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 11/20/2023
 */
public class FileUtils {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Logger logger = LogManager.getLogger();

    /**
     * Extracts one expected file from a zip archive into the folder holding the archive. Other entries are skipped,
     * not written: the download folder is shared by every resource, so writing them could replace another
     * resource's files. The file is written under a temporary name and moved into place only once the expected entry
     * has been read whole (its CRC checked) and the entries after it have been read through, so a failed extraction
     * leaves any earlier extract as it was and no partial file. Reading stops quietly at the first thing after the
     * expected entry that is not a whole entry header (the end of the file, a cut-off header or other bytes), and
     * the zip's central directory is not read: such an archive is accepted, since the expected file in it is
     * complete, but an entry after that point, even a second one of the expected name, goes unseen.
     *
     * @return the path of the extracted file
     * @throws IOException if the file is not a zip archive or holds no entry, if it has no entry named
     * expectedEntryName or more than one, or if expectedEntryName would put the file outside the archive's folder
     * or onto the archive itself
     * @throws IllegalArgumentException if expectedEntryName names a folder (ends in "/" or "\\")
     */
    public static Path unzipFile(Path zipFilePath, String expectedEntryName) throws IOException {
        if (expectedEntryName.endsWith("/") || expectedEntryName.endsWith("\\")) {
            throw new IllegalArgumentException("Expected entry '" + expectedEntryName + "' names a folder, not a file");
        }
        Path folder = zipFilePath.toAbsolutePath().getParent().normalize();
        Path target = folder.resolve(expectedEntryName).normalize();
        if (!target.startsWith(folder) || target.equals(folder)) {
            throw new IOException("Refusing zip entry '" + expectedEntryName + "' of " + zipFilePath
                + ": its path is outside " + folder);
        }
        if (target.equals(zipFilePath.toAbsolutePath().normalize())) {
            throw new IOException("Refusing zip entry '" + expectedEntryName + "' of " + zipFilePath
                + ": it would replace the archive itself");
        }

        List<String> otherEntryNames = new ArrayList<>();
        Path temporaryFile = null;
        try {
            try (ZipInputStream zipInputStream = new ZipInputStream(Files.newInputStream(zipFilePath))) {
                ZipEntry zipEntry;
                while ((zipEntry = zipInputStream.getNextEntry()) != null) {
                    if (!zipEntry.getName().equals(expectedEntryName)) {
                        otherEntryNames.add(printable(zipEntry.getName()));
                        continue;
                    }
                    if (temporaryFile != null) {
                        throw new IOException(
                            zipFilePath + " has more than one entry named '" + expectedEntryName + "'");
                    }
                    Files.createDirectories(target.getParent());
                    temporaryFile = createTemporaryFileFor(target);
                    Files.copy(zipInputStream, temporaryFile, StandardCopyOption.REPLACE_EXISTING);
                }
            }
            checkExpectedEntryFound(temporaryFile != null, zipFilePath, expectedEntryName, otherEntryNames);
            Files.move(temporaryFile, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (Throwable failure) {
            deleteAfterFailure(temporaryFile, failure);
            throw failure;
        }

        if (!otherEntryNames.isEmpty()) {
            logger.warn("Skipped entries {} of {}: only '{}' is read", otherEntryNames, zipFilePath, expectedEntryName);
        }
        return target;
    }

    private static void checkExpectedEntryFound(
        boolean found, Path zipFilePath, String expectedEntryName, List<String> otherEntryNames) throws IOException {

        if (!found && otherEntryNames.isEmpty()) {
            throw new IOException("No entry could be read from " + zipFilePath + "; is it a zip archive"
                + " (with nothing before its first entry, as a self-extracting archive would have)?");
        }
        if (!found) {
            throw new IOException(zipFilePath + " has no entry named '" + expectedEntryName + "' (it has "
                + otherEntryNames + "); has the archive's layout changed?");
        }
    }

    /**
     * @return a new empty file in the target's folder, named after the target (".name.xxxxxxxx.part"), for writing
     * the target's content before moving it into place. Unlike Files.createTempFile, which makes a file only its
     * owner can read, the file gets the same permissions as any other new file (the umask's), and so does the target
     * once moved into place.
     */
    public static Path createTemporaryFileFor(Path target) throws IOException {
        Path absoluteTarget = target.toAbsolutePath();
        while (true) {
            String suffix = String.format("%08x", RANDOM.nextInt());
            Path temporaryFile =
                absoluteTarget.resolveSibling("." + absoluteTarget.getFileName() + "." + suffix + ".part");
            try {
                return Files.createFile(temporaryFile);
            } catch (FileAlreadyExistsException e) {
                // Another file has that name: try another suffix.
            }
        }
    }

    /**
     * Deletes a temporary file after a failure. A failure to delete it is added to the original failure as
     * suppressed, so it does not hide why the work failed.
     */
    public static void deleteAfterFailure(Path temporaryFile, Throwable failure) {
        if (temporaryFile == null) {
            return;
        }
        try {
            Files.deleteIfExists(temporaryFile);
        } catch (IOException deleteFailure) {
            failure.addSuppressed(deleteFailure);
        }
    }

    /** @return the name with control characters escaped, so a name from a downloaded archive can't forge log lines */
    private static String printable(String name) {
        StringBuilder printable = new StringBuilder();
        for (char character : name.toCharArray()) {
            if (Character.isISOControl(character)) {
                printable.append(String.format("\\u%04x", (int) character));
            } else {
                printable.append(character);
            }
        }
        return printable.toString();
    }

    /**
     * Decompresses a gzip file next to it, under its name without the final ".gz". The
     * output is written under a temporary name and moved into place only once the whole file has been decompressed,
     * so a failure leaves any earlier output as it was and no partial file.
     *
     * @return the path of the decompressed file
     * @throws IllegalArgumentException if the file's name does not end in ".gz"
     * @throws IOException if the file is not in gzip format or cannot be read or written
     */
    public static Path gunzipFile(Path filePath) throws IOException {
        String fileName = filePath.getFileName().toString();
        if (!fileName.endsWith(".gz") || fileName.equals(".gz")) {
            throw new IllegalArgumentException("Not a .gz file: " + filePath);
        }

        Path outputPath = getPathWithoutZipExtension(filePath);
        Path temporaryFile = createTemporaryFileFor(outputPath);
        try {
            try (GZIPInputStream gzipInputStream = new GZIPInputStream(Files.newInputStream(filePath))) {
                Files.copy(gzipInputStream, temporaryFile, StandardCopyOption.REPLACE_EXISTING);
            }
            Files.move(temporaryFile, outputPath, StandardCopyOption.REPLACE_EXISTING);
        } catch (Throwable failure) {
            deleteAfterFailure(temporaryFile, failure);
            throw failure;
        }
        return outputPath;
    }

    public static CSVParser getCSVParser(Path csvFilePath) throws IOException {
        return new CSVParser(
            getReaderAfterVersionHeader(Files.newBufferedReader(csvFilePath)),
            CSVFormat.DEFAULT.withFirstRecordAsHeader()
        );
    }

    public static CSVParser getCSVParser(Path csvFilePath, char commentMarker, String ...headers) throws IOException {
        return new CSVParser(
            getReaderAfterVersionHeader(Files.newBufferedReader(csvFilePath)),
            CSVFormat.DEFAULT.withCommentMarker(commentMarker).withHeader(headers)
        );
    }

    /**
     * @return the path with a final ".gz" or ".zip" removed from its file name, or the path itself if its file name
     * ends in neither
     */
    public static Path getPathWithoutZipExtension(Path filePath) {
        String fileName = filePath.getFileName().toString();
        for (String extension : new String[] {".gz", ".zip"}) {
            if (fileName.endsWith(extension)) {
                return filePath.resolveSibling(fileName.substring(0, fileName.length() - extension.length()));
            }
        }
        return filePath;
    }

    private static Reader getReaderAfterVersionHeader(BufferedReader reader) throws IOException {
        final int bufferSize = 1024; // Set a reasonable buffer size
        if (reader.markSupported()) {
            reader.mark(bufferSize);
        } else {
            System.err.println("Mark not supported for buffered reader");
        }

        String header = reader.readLine();
        if (!header.contains("GtoPdb Version")) {
            reader.reset(); // Reset to beginning to include first line if not version header
        }
        return reader; // Return reader at proper position after version header, if exists
    }
}
