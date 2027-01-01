package org.reactome.utils;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.reactome.utils.TestArchives.gzip;
import static org.reactome.utils.TestArchives.zip;

public class FileUtilsTest {

    @TempDir
    Path tempDir;

    @Test
    public void unzipFileExtractsTheExpectedEntryNextToTheArchive() throws IOException {
        Path folder = Files.createDirectory(tempDir.resolve("downloads"));
        Path archive = zip(folder.resolve("a.zip"), "data.tsv", "x\ty");

        Path extracted = FileUtils.unzipFile(archive, "data.tsv");

        assertEquals(folder.resolve("data.tsv").toAbsolutePath(), extracted);
        assertEquals("x\ty", read(extracted));
        assertNoPartialFiles(folder);
    }

    @Test
    public void unzipFileWritesNoOtherEntrySoAnotherResourcesFilesAreKept() throws IOException {
        Path folder = Files.createDirectory(tempDir.resolve("downloads"));
        Files.write(folder.resolve("en_product6.xml"), "orphanet".getBytes(StandardCharsets.UTF_8));
        Files.createDirectory(folder.resolve("uniprot_mappings"));
        Files.write(folder.resolve("uniprot_mappings/uniprot_2_ctdgene.tsv"), "ctd".getBytes(StandardCharsets.UTF_8));
        Path archive = zip(folder.resolve("proteinatlas.tsv.zip"),
            "proteinatlas.tsv", "hpa",
            "en_product6.xml", "FORGED",
            "uniprot_mappings/uniprot_2_ctdgene.tsv", "FORGED",
            "proteinatlas.tsv.zip", "FORGED",
            "new_folder/new.txt", "FORGED");
        byte[] archiveBytes = Files.readAllBytes(archive);

        Path extracted = FileUtils.unzipFile(archive, "proteinatlas.tsv");

        assertEquals("hpa", read(extracted));
        assertEquals("orphanet", read(folder.resolve("en_product6.xml")));
        assertEquals("ctd", read(folder.resolve("uniprot_mappings/uniprot_2_ctdgene.tsv")));
        assertArrayEquals(archiveBytes, Files.readAllBytes(archive), "the archive itself is kept");
        assertFalse(Files.exists(folder.resolve("new_folder")));
    }

    @Test
    public void unzipFileWritesNoEntryLeavingTheFolder() throws IOException {
        Path folder = Files.createDirectory(tempDir.resolve("downloads"));
        Path outside = tempDir.resolve("abs.txt").toAbsolutePath();
        Path archive = zip(folder.resolve("a.zip"),
            "../evil.txt", "evil", "sub/../../evil2.txt", "evil", outside.toString(), "evil", "data.tsv", "ok");

        FileUtils.unzipFile(archive, "data.tsv");

        assertFalse(Files.exists(tempDir.resolve("evil.txt")));
        assertFalse(Files.exists(tempDir.resolve("evil2.txt")));
        assertFalse(Files.exists(outside));
    }

    @Test
    public void unzipFileRefusesAnExpectedNameLeavingTheFolder() throws IOException {
        Path folder = Files.createDirectory(tempDir.resolve("downloads"));
        Path outside = tempDir.resolve("abs.txt").toAbsolutePath();

        Path archive = zip(folder.resolve("a.zip"), "../evil.txt", "evil");
        IOException e = assertThrows(IOException.class, () -> FileUtils.unzipFile(archive, "../evil.txt"));
        assertTrue(e.getMessage().contains("../evil.txt"), e.getMessage());
        assertFalse(Files.exists(tempDir.resolve("evil.txt")), "nothing is written outside the folder");

        Path absoluteArchive = zip(folder.resolve("b.zip"), outside.toString(), "evil");
        assertThrows(IOException.class, () -> FileUtils.unzipFile(absoluteArchive, outside.toString()));
        assertFalse(Files.exists(outside));
    }

    @Test
    public void unzipFileRefusesAnExpectedNameThatIsTheArchive() throws IOException {
        Path archive = zip(tempDir.resolve("a.zip"), "a.zip", "FORGED");
        byte[] archiveBytes = Files.readAllBytes(archive);

        assertThrows(IOException.class, () -> FileUtils.unzipFile(archive, "a.zip"));
        assertArrayEquals(archiveBytes, Files.readAllBytes(archive));
    }

    @Test
    public void unzipFileCreatesTheFolderOfAnExpectedEntryInASubfolder() throws IOException {
        Path archive = zip(tempDir.resolve("a.zip"), "dir/", "", "dir/inner.txt", "in");

        Path extracted = FileUtils.unzipFile(archive, "dir/inner.txt");

        assertEquals("in", read(extracted));
    }

    @Test
    public void unzipFileRefusesAFileThatIsNotAZip() throws IOException {
        Path errorPage = Files.write(tempDir.resolve("a.zip"),
            "<html><body>503 Service Unavailable</body></html>".getBytes(StandardCharsets.UTF_8));

        IOException e = assertThrows(IOException.class, () -> FileUtils.unzipFile(errorPage, "data.tsv"));

        assertTrue(e.getMessage().contains("zip archive"), e.getMessage());
    }

    @Test
    public void unzipFileRefusesAnEmptyFile() throws IOException {
        Path empty = Files.createFile(tempDir.resolve("a.zip"));

        assertThrows(IOException.class, () -> FileUtils.unzipFile(empty, "data.tsv"));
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
    public void unzipFileRefusesAnArchiveHoldingOnlyAFolderOfTheExpectedName() throws IOException {
        Path archive = zip(tempDir.resolve("a.zip"), "data.tsv/", "");

        assertThrows(IOException.class, () -> FileUtils.unzipFile(archive, "data.tsv"));
    }

    @Test
    public void unzipFileRefusesTwoEntriesOfTheExpectedName() throws IOException {
        Path archive = tempDir.resolve("a.zip");
        // ZipOutputStream refuses duplicate names, so write the second copy under a same-length name and rename it.
        zip(archive, "data.tsv", "one", "datb.tsv", "two");
        byte[] bytes = Files.readAllBytes(archive);
        byte[] from = "datb.tsv".getBytes(StandardCharsets.UTF_8);
        for (int i = 0; i + from.length <= bytes.length; i++) {
            if (Arrays.equals(Arrays.copyOfRange(bytes, i, i + from.length), from)) {
                bytes[i + 3] = 'a';
            }
        }
        Files.write(archive, bytes);

        Files.write(tempDir.resolve("data.tsv"), "earlier".getBytes(StandardCharsets.UTF_8));

        IOException e = assertThrows(IOException.class, () -> FileUtils.unzipFile(archive, "data.tsv"));

        assertTrue(e.getMessage().contains("more than one"), e.getMessage());
        assertEquals("earlier", read(tempDir.resolve("data.tsv")), "the earlier extract is left as it was");
        assertNoPartialFiles(tempDir);
    }

    @Test
    public void unzipFileRefusesAnArchiveCutOffInsideTheExpectedEntry() throws IOException {
        StringBuilder content = new StringBuilder();
        for (int i = 0; i < 20000; i++) {
            content.append("HMDB").append(i).append('\t').append(i * 7919 % 100003).append('\n');
        }
        Path archive = zip(tempDir.resolve("a.zip"), "data.tsv", content.toString());
        byte[] bytes = Files.readAllBytes(archive);
        Files.write(archive, Arrays.copyOf(bytes, bytes.length / 2));
        Files.write(tempDir.resolve("data.tsv"), "earlier".getBytes(StandardCharsets.UTF_8));

        assertThrows(IOException.class, () -> FileUtils.unzipFile(archive, "data.tsv"));

        assertEquals("earlier", read(tempDir.resolve("data.tsv")), "the earlier extract is left as it was");
        assertNoPartialFiles(tempDir);
    }

    @Test
    public void unzipFileLeavesNoPartialFileWhenCutOffWithNoEarlierExtract() throws IOException {
        StringBuilder content = new StringBuilder();
        for (int i = 0; i < 20000; i++) {
            content.append("HMDB").append(i).append('\t').append(i * 7919 % 100003).append('\n');
        }
        Path archive = zip(tempDir.resolve("a.zip"), "data.tsv", content.toString());
        byte[] bytes = Files.readAllBytes(archive);
        Files.write(archive, Arrays.copyOf(bytes, bytes.length / 2));

        assertThrows(IOException.class, () -> FileUtils.unzipFile(archive, "data.tsv"));

        assertFalse(Files.exists(tempDir.resolve("data.tsv")));
        assertNoPartialFiles(tempDir);
    }

    @Test
    public void unzipFileEscapesControlCharactersOfEntryNamesInItsMessage() throws IOException {
        Path archive = zip(tempDir.resolve("a.zip"), "x\nFORGED LOG LINE", "x");

        IOException e = assertThrows(IOException.class, () -> FileUtils.unzipFile(archive, "data.tsv"));

        assertFalse(e.getMessage().contains("\n"), e.getMessage());
        assertTrue(e.getMessage().contains("x\\u000aFORGED LOG LINE"), e.getMessage());
    }

    @Test
    public void unzipFileRefusesAnExpectedNameThatIsAFolder() throws IOException {
        Path archive = zip(tempDir.resolve("a.zip"), "data/", "");

        assertThrows(IllegalArgumentException.class, () -> FileUtils.unzipFile(archive, "data/"));
        assertFalse(Files.exists(tempDir.resolve("data")));
    }

    @Test
    public void unzipFileLeavesNoPartialFileWhenTheMoveIntoPlaceFails() throws IOException {
        Files.createDirectories(tempDir.resolve("data.tsv/inside"));
        Path archive = zip(tempDir.resolve("a.zip"), "data.tsv", "x");

        assertThrows(IOException.class, () -> FileUtils.unzipFile(archive, "data.tsv"));

        assertTrue(Files.isDirectory(tempDir.resolve("data.tsv/inside")));
        assertNoPartialFiles(tempDir);
    }

    @Test
    public void temporaryFilesGetTheSamePermissionsAsOtherNewFiles() throws IOException {
        assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
        Path reference = Files.createFile(tempDir.resolve("reference"));

        Path temporaryFile = FileUtils.createTemporaryFileFor(tempDir.resolve("data.tsv"));

        assertEquals(Files.getPosixFilePermissions(reference), Files.getPosixFilePermissions(temporaryFile));
        assertEquals(tempDir.toAbsolutePath(), temporaryFile.getParent());
        assertTrue(temporaryFile.getFileName().toString().matches("\\.data\\.tsv\\.[0-9a-f]{8}\\.part"),
            temporaryFile.getFileName().toString());
    }

    @Test
    public void deleteAfterFailureKeepsTheOriginalFailureAndAddsTheDeleteFailure() throws IOException {
        Path undeletable = Files.createDirectories(tempDir.resolve("not-empty/inside")).getParent();
        IOException failure = new IOException("why the work failed");

        FileUtils.deleteAfterFailure(undeletable, failure);

        assertEquals(1, failure.getSuppressed().length);
        assertTrue(failure.getSuppressed()[0] instanceof DirectoryNotEmptyException, failure.getSuppressed()[0].toString());
    }

    @Test
    public void unzipFileReplacesAnEarlierExtract() throws IOException {
        Files.write(tempDir.resolve("data.tsv"), "earlier".getBytes(StandardCharsets.UTF_8));
        Path archive = zip(tempDir.resolve("a.zip"), "data.tsv", "new");

        Path extracted = FileUtils.unzipFile(archive, "data.tsv");

        assertEquals("new", read(extracted));
        assertNoPartialFiles(tempDir);
    }

    @Test
    public void gunzipFileReplacesAnEarlierOutput() throws IOException {
        Files.write(tempDir.resolve("data.csv"), "earlier".getBytes(StandardCharsets.UTF_8));
        Path archive = gzip(tempDir.resolve("data.csv.gz"), "new");

        Path output = FileUtils.gunzipFile(archive);

        assertEquals("new", read(output));
        assertNoPartialFiles(tempDir);
    }

    @Test
    public void gunzipFileWritesTheFileWithoutItsSuffixAndReturnsIt() throws IOException {
        Path archive = gzip(tempDir.resolve("data.csv.gz"), "a,b");

        Path output = FileUtils.gunzipFile(archive);

        assertEquals(tempDir.resolve("data.csv"), output);
        assertEquals("a,b", read(output));
        assertNoPartialFiles(tempDir);
    }

    @Test
    public void gunzipFileLeavesTheEarlierOutputAndNoPartialFileWhenCutOff() throws IOException {
        StringBuilder content = new StringBuilder();
        for (int i = 0; i < 20000; i++) {
            content.append(i).append(',').append(i * 7919 % 100003).append('\n');
        }
        Path archive = gzip(tempDir.resolve("data.csv.gz"), content.toString());
        byte[] bytes = Files.readAllBytes(archive);
        Files.write(archive, Arrays.copyOf(bytes, bytes.length / 2));
        Files.write(tempDir.resolve("data.csv"), "earlier".getBytes(StandardCharsets.UTF_8));

        assertThrows(IOException.class, () -> FileUtils.gunzipFile(archive));

        assertEquals("earlier", read(tempDir.resolve("data.csv")), "the earlier output is left as it was");
        assertNoPartialFiles(tempDir);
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
        Path bare = Files.write(tempDir.resolve(".gz"), "a,b".getBytes(StandardCharsets.UTF_8));
        assertThrows(IllegalArgumentException.class, () -> FileUtils.gunzipFile(bare));
    }

    @Test
    public void getPathWithoutZipExtensionStripsOnlyTheFinalSuffixOfTheFileName() {
        assertEquals(Paths.get("x.gz.d/data.csv"), FileUtils.getPathWithoutZipExtension(Paths.get("x.gz.d/data.csv.gz")));
        assertEquals(Paths.get("x.zip.d/a.tsv"), FileUtils.getPathWithoutZipExtension(Paths.get("x.zip.d/a.tsv.zip")));
        assertEquals(Paths.get("a.gz.tsv"), FileUtils.getPathWithoutZipExtension(Paths.get("a.gz.tsv.zip")));
        assertEquals(Paths.get("x.gz.d/a.tsv"), FileUtils.getPathWithoutZipExtension(Paths.get("x.gz.d/a.tsv")));
    }

    private static void assertNoPartialFiles(Path folder) throws IOException {
        try (java.util.stream.Stream<Path> files = Files.list(folder)) {
            assertEquals(Collections.emptyList(),
                files.filter(file -> file.getFileName().toString().endsWith(".part")).collect(Collectors.toList()));
        }
    }

    private static String read(Path file) throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }
}
