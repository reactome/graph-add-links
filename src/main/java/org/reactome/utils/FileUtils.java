package org.reactome.utils;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 11/20/2023
 */
public class FileUtils {

    /**
     * Extracts every file of a zip archive into the folder holding the archive.
     *
     * @return the paths of the extracted files, in the order of the archive
     * @throws IOException if the file is not a zip archive or holds no entry, or an entry's path would leave the
     * archive's folder (zip-slip)
     */
    public static List<Path> unzipFile(Path zipFilePath) throws IOException {
        Path folder = zipFilePath.toAbsolutePath().getParent().normalize();
        List<Path> extractedFiles = new ArrayList<>();
        boolean anyEntry = false;

        try (ZipInputStream zipInputStream = new ZipInputStream(Files.newInputStream(zipFilePath))) {
            ZipEntry zipEntry;
            while ((zipEntry = zipInputStream.getNextEntry()) != null) {
                anyEntry = true;
                Path target = folder.resolve(zipEntry.getName()).normalize();
                if (!target.startsWith(folder)) {
                    throw new IOException("Refusing zip entry '" + zipEntry.getName() + "' of " + zipFilePath
                        + ": its path is outside " + folder);
                }

                if (zipEntry.isDirectory()) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    Files.copy(zipInputStream, target, StandardCopyOption.REPLACE_EXISTING);
                    extractedFiles.add(target);
                }
            }
        }

        if (!anyEntry) {
            throw new IOException("No entry could be read from " + zipFilePath + "; is it a zip archive?");
        }
        return extractedFiles;
    }

    /**
     * Extracts a zip archive into the folder holding it, as {@link #unzipFile(Path)} does, and checks that it held
     * the expected file.
     *
     * @return the path of the extracted expected file
     * @throws IOException as {@link #unzipFile(Path)} does, or if the archive has no file named expectedEntryName
     */
    public static Path unzipFile(Path zipFilePath, String expectedEntryName) throws IOException {
        List<Path> extractedFiles = unzipFile(zipFilePath);
        Path expectedFile = zipFilePath.toAbsolutePath().getParent().normalize().resolve(expectedEntryName).normalize();
        if (!extractedFiles.contains(expectedFile)) {
            throw new IOException(zipFilePath + " has no entry named '" + expectedEntryName + "' (it has "
                + extractedFiles.stream().map(path -> path.getFileName().toString()).collect(Collectors.toList())
                + "); has the archive's layout changed?");
        }
        return expectedFile;
    }

    /**
     * Decompresses a gzip file next to it, under its name without the final ".gz".
     *
     * @return the path of the decompressed file
     * @throws IllegalArgumentException if the file's name does not end in ".gz"
     * @throws IOException if the file is not in gzip format or cannot be read or written
     */
    public static Path gunzipFile(Path filePath) throws IOException {
        if (!filePath.getFileName().toString().endsWith(".gz")) {
            throw new IllegalArgumentException("Not a .gz file: " + filePath);
        }

        Path outputPath = getPathWithoutZipExtension(filePath);
        try (GZIPInputStream gzipInputStream = new GZIPInputStream(Files.newInputStream(filePath))) {
            Files.copy(gzipInputStream, outputPath, StandardCopyOption.REPLACE_EXISTING);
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
