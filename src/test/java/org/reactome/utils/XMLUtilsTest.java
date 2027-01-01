package org.reactome.utils;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.xml.transform.TransformerException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

public class XMLUtilsTest {

    private static final String STYLESHEET = "xml_transformers/orphanet_transform.xsl";

    @TempDir
    Path tempDir;

    @Test
    public void transformWritesTheOutputWithTheSamePermissionsAsOtherNewFiles() throws Exception {
        Path output = tempDir.resolve("out.csv");

        XMLUtils.transform(STYLESHEET, write("in.xml", validOrphanetXML()), output);

        assertTrue(read(output).contains("Q5TCS8"), read(output));
        assertNoPartialFiles();
        assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
        Path reference = Files.createFile(tempDir.resolve("reference"));
        assertEquals(Files.getPosixFilePermissions(reference), Files.getPosixFilePermissions(output));
    }

    @Test
    public void transformReplacesAnEarlierOutput() throws Exception {
        Path output = write("out.csv", "earlier");

        XMLUtils.transform(STYLESHEET, write("in.xml", validOrphanetXML()), output);

        assertFalse(read(output).contains("earlier"), read(output));
        assertTrue(read(output).contains("Q5TCS8"), read(output));
        assertNoPartialFiles();
    }

    @Test
    public void aFailedTransformLeavesTheEarlierOutputAndNoPartialFile() throws IOException {
        Path output = write("out.csv", "earlier");
        Path cutOff = write("in.xml", validOrphanetXML().substring(0, validOrphanetXML().length() / 2));

        assertThrows(TransformerException.class, () -> XMLUtils.transform(STYLESHEET, cutOff, output));

        assertEquals("earlier", read(output));
        assertNoPartialFiles();
    }

    @Test
    public void aFailedMoveIntoPlaceLeavesNoPartialFile() throws IOException {
        Path output = Files.createDirectories(tempDir.resolve("out.csv/inside")).getParent();

        assertThrows(IOException.class,
            () -> XMLUtils.transform(STYLESHEET, write("in.xml", validOrphanetXML()), output));

        assertNoPartialFiles();
    }

    @Test
    public void aMissingStylesheetIsAnIOExceptionNamingIt() throws IOException {
        Path input = write("in.xml", validOrphanetXML());

        IOException e = assertThrows(IOException.class,
            () -> XMLUtils.transform("xml_transformers/missing.xsl", input, tempDir.resolve("out.csv")));

        assertTrue(e.getMessage().contains("xml_transformers/missing.xsl"), e.getMessage());
        assertFalse(Files.exists(tempDir.resolve("out.csv")));
    }

    private static String validOrphanetXML() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<NJDBOR><DisorderList count=\"1\">"
            + "<Disorder><OrphaCode>1</OrphaCode><DisorderGeneAssociationList count=\"1\"><DisorderGeneAssociation>"
            + "<Gene><Smb>AK9</Smb><GeneExternalReferenceSourceAssociationList count=\"1\">"
            + "<GeneExternalReferenceSourceAssociation><Reference>Q5TCS8</Reference>"
            + "<ExternalReferenceSource><Source>Reactome</Source></ExternalReferenceSource>"
            + "</GeneExternalReferenceSourceAssociation></GeneExternalReferenceSourceAssociationList></Gene>"
            + "</DisorderGeneAssociation></DisorderGeneAssociationList></Disorder></DisorderList></NJDBOR>";
    }

    private Path write(String name, String content) throws IOException {
        return Files.write(tempDir.resolve(name), content.getBytes(StandardCharsets.UTF_8));
    }

    private static String read(Path file) throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }

    private void assertNoPartialFiles() throws IOException {
        try (Stream<Path> files = Files.list(tempDir)) {
            assertEquals(Collections.emptyList(),
                files.filter(file -> file.getFileName().toString().endsWith(".part")).collect(Collectors.toList()));
        }
    }
}
