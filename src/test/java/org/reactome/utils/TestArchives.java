package org.reactome.utils;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Builds small zip and gzip files for tests. */
public class TestArchives {

    private TestArchives() {}

    /**
     * Writes a zip archive holding the given entries, given as name, content, name, content, ...; a name ending in
     * "/" is a folder entry, whose content is ignored.
     */
    public static Path zip(Path zipFile, String... namesAndContents) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(zipFile))) {
            for (int i = 0; i < namesAndContents.length; i += 2) {
                zip.putNextEntry(new ZipEntry(namesAndContents[i]));
                if (!namesAndContents[i].endsWith("/")) {
                    zip.write(namesAndContents[i + 1].getBytes(StandardCharsets.UTF_8));
                }
                zip.closeEntry();
            }
        }
        return zipFile;
    }

    public static Path gzip(Path gzipFile, String content) throws IOException {
        try (OutputStream gzip = new GZIPOutputStream(Files.newOutputStream(gzipFile))) {
            gzip.write(content.getBytes(StandardCharsets.UTF_8));
        }
        return gzipFile;
    }
}
