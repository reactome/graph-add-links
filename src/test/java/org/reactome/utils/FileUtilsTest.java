package org.reactome.utils;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.reactome.utils.TestArchives.gzip;
import static org.reactome.utils.TestArchives.zip;

public class FileUtilsTest {

    @TempDir
    Path tempDir;

    @Test
    public void unzipFileExtractsEveryEntryNextToTheArchive() throws IOException {
        Path folder = Files.createDirectory(tempDir.resolve("downloads"));
        Path archive = zip(folder.resolve("a.zip"), "one.txt", "1", "two.txt", "2");

        List<Path> extracted = FileUtils.unzipFile(archive);

        assertEquals(Arrays.asList(folder.resolve("one.txt"), folder.resolve("two.txt")), extracted);
        assertEquals("1", read(folder.resolve("one.txt")));
        assertEquals("2", read(folder.resolve("two.txt")));
    }

    @Test
    public void unzipFileRefusesAnEntryLeavingTheFolder() throws IOException {
        Path folder = Files.createDirectory(tempDir.resolve("downloads"));
        Path archive = zip(folder.resolve("a.zip"), "../evil.txt", "evil");

        IOException e = assertThrows(IOException.class, () -> FileUtils.unzipFile(archive));

        assertTrue(e.getMessage().contains("../evil.txt"), e.getMessage());
        assertFalse(Files.exists(tempDir.resolve("evil.txt")), "nothing is written outside the folder");
    }

    @Test
    public void unzipFileRefusesAnEntryLeavingTheFolderThroughASubfolder() throws IOException {
        Path folder = Files.createDirectory(tempDir.resolve("downloads"));
        Path archive = zip(folder.resolve("a.zip"), "sub/../../evil.txt", "evil");

        assertThrows(IOException.class, () -> FileUtils.unzipFile(archive));
        assertFalse(Files.exists(tempDir.resolve("evil.txt")));
    }

    @Test
    public void unzipFileRefusesAnAbsoluteEntry() throws IOException {
        Path folder = Files.createDirectory(tempDir.resolve("downloads"));
        Path outside = tempDir.resolve("evil.txt").toAbsolutePath();
        Path archive = zip(folder.resolve("a.zip"), outside.toString(), "evil");

        assertThrows(IOException.class, () -> FileUtils.unzipFile(archive));
        assertFalse(Files.exists(outside));
    }

    @Test
    public void unzipFileCreatesFoldersOfTheArchive() throws IOException {
        Path archive = zip(tempDir.resolve("a.zip"), "dir/", "", "dir/inner.txt", "in", "other/deep.txt", "deep");

        List<Path> extracted = FileUtils.unzipFile(archive);

        assertEquals(Arrays.asList(tempDir.resolve("dir/inner.txt"), tempDir.resolve("other/deep.txt")), extracted);
        assertEquals("in", read(tempDir.resolve("dir/inner.txt")));
        assertEquals("deep", read(tempDir.resolve("other/deep.txt")));
    }

    @Test
    public void unzipFileRefusesAFileThatIsNotAZip() throws IOException {
        Path errorPage = Files.write(tempDir.resolve("a.zip"),
            "<html><body>503 Service Unavailable</body></html>".getBytes(StandardCharsets.UTF_8));

        IOException e = assertThrows(IOException.class, () -> FileUtils.unzipFile(errorPage));

        assertTrue(e.getMessage().contains("zip archive"), e.getMessage());
    }

    @Test
    public void unzipFileRefusesAnEmptyFile() throws IOException {
        Path empty = Files.createFile(tempDir.resolve("a.zip"));

        assertThrows(IOException.class, () -> FileUtils.unzipFile(empty));
    }

    @Test
    public void unzipFileWithExpectedEntryReturnsItsPath() throws IOException {
        Path archive = zip(tempDir.resolve("a.zip"), "data.tsv", "x\ty");

        Path extracted = FileUtils.unzipFile(archive, "data.tsv");

        assertEquals(tempDir.resolve("data.tsv").toAbsolutePath(), extracted);
        assertEquals("x\ty", read(extracted));
    }

    @Test
    public void unzipFileRefusesAnArchiveWithoutTheExpectedEntryEvenIfAnOldExtractIsThere() throws IOException {
        Files.write(tempDir.resolve("data.tsv"), "old".getBytes(StandardCharsets.UTF_8));
        Path archive = zip(tempDir.resolve("a.zip"), "data_v2.tsv", "new");

        IOException e = assertThrows(IOException.class, () -> FileUtils.unzipFile(archive, "data.tsv"));

        assertTrue(e.getMessage().contains("data_v2.tsv"), e.getMessage());
    }

    @Test
    public void unzipFileRefusesTheExpectedNameInsideASubfolder() throws IOException {
        Path archive = zip(tempDir.resolve("a.zip"), "dir/data.tsv", "x");

        assertThrows(IOException.class, () -> FileUtils.unzipFile(archive, "data.tsv"));
    }

    @Test
    public void gunzipFileWritesTheFileWithoutItsSuffixAndReturnsIt() throws IOException {
        Path archive = gzip(tempDir.resolve("data.csv.gz"), "a,b");

        Path output = FileUtils.gunzipFile(archive);

        assertEquals(tempDir.resolve("data.csv"), output);
        assertEquals("a,b", read(output));
    }

    @Test
    public void gunzipFileRefusesAFileThatIsNotGzip() throws IOException {
        Path errorPage = Files.write(tempDir.resolve("data.csv.gz"),
            "<html>error</html>".getBytes(StandardCharsets.UTF_8));

        assertThrows(IOException.class, () -> FileUtils.gunzipFile(errorPage));
    }

    @Test
    public void gunzipFileRefusesAFileNotNamedGz() throws IOException {
        Path file = Files.write(tempDir.resolve("data.csv"), "a,b".getBytes(StandardCharsets.UTF_8));

        assertThrows(IllegalArgumentException.class, () -> FileUtils.gunzipFile(file));
    }

    @Test
    public void getPathWithoutZipExtensionStripsOnlyTheFinalSuffixOfTheFileName() {
        assertEquals(Paths.get("x.gz.d/data.csv"), FileUtils.getPathWithoutZipExtension(Paths.get("x.gz.d/data.csv.gz")));
        assertEquals(Paths.get("x.zip.d/a.tsv"), FileUtils.getPathWithoutZipExtension(Paths.get("x.zip.d/a.tsv.zip")));
        assertEquals(Paths.get("a.gz.tsv"), FileUtils.getPathWithoutZipExtension(Paths.get("a.gz.tsv.zip")));
        assertEquals(Paths.get("x.gz.d/a.tsv"), FileUtils.getPathWithoutZipExtension(Paths.get("x.gz.d/a.tsv")));
    }

    private static String read(Path file) throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }
}
