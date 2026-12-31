package org.reactome.utils.zinc;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

public class ZincFileFormatTest {

    @Test
    public void orthologsCSVWithZincLineEndingsMatches() {
        assertTrue(ZincFileFormat.ORTHOLOGS_CSV.matches(bytes(ZincTestFiles.ORTHOLOGS_CSV)));
    }

    @Test
    public void captchaRedirectPageDoesNotMatch() {
        assertFalse(ZincFileFormat.ORTHOLOGS_CSV.matches(bytes(ZincTestFiles.CAPTCHA_REDIRECT_PAGE)));
        assertFalse(ZincFileFormat.ORTHOLOG_UNIPROT_LIST.matches(bytes(ZincTestFiles.CAPTCHA_REDIRECT_PAGE)));
    }

    @Test
    public void captchaPageWithoutCaptchaNearTheTopDoesNotMatch() {
        assertFalse(ZincFileFormat.ORTHOLOGS_CSV.matches(bytes(ZincTestFiles.CAPTCHA_PAGE)));
        assertFalse(ZincFileFormat.ORTHOLOG_UNIPROT_LIST.matches(bytes(ZincTestFiles.CAPTCHA_PAGE)));
    }

    @Test
    public void emptyContentDoesNotMatch() {
        assertFalse(ZincFileFormat.ORTHOLOGS_CSV.matches(new byte[0]));
        assertFalse(ZincFileFormat.ORTHOLOG_UNIPROT_LIST.matches(new byte[0]));
    }

    @Test
    public void otherCSVHeaderDoesNotMatch() {
        // The header of a per-ortholog substances listing, not of orthologs.csv
        assertFalse(ZincFileFormat.ORTHOLOGS_CSV.matches(bytes("zinc_id,smiles\r\nZINC000000000509,C\r\n")));
    }

    @Test
    public void uniProtListMatchesOnlyAnAccessionFirst() {
        assertTrue(ZincFileFormat.ORTHOLOG_UNIPROT_LIST.matches(bytes(ZincTestFiles.UNIPROT_LIST)));
        assertFalse(ZincFileFormat.ORTHOLOG_UNIPROT_LIST.matches(bytes(ZincTestFiles.ORTHOLOGS_CSV)));
    }

    @Test
    public void uniProtListRefusesLineThatOnlyStartsOrEndsWithAnAccession() {
        // A line with extra text around an accession is not a valid list.
        assertFalse(ZincFileFormat.ORTHOLOG_UNIPROT_LIST.matches(bytes("O43451,MGA_HUMAN\r\n")));
        assertFalse(ZincFileFormat.ORTHOLOG_UNIPROT_LIST.matches(bytes("P12345 Internal Server Error\n")));
        assertFalse(ZincFileFormat.ORTHOLOG_UNIPROT_LIST.matches(bytes("Error code A0A023\n")));
        assertFalse(ZincFileFormat.ORTHOLOG_UNIPROT_LIST.matches(bytes("O43451ABCD\n")));
        assertFalse(ZincFileFormat.ORTHOLOG_UNIPROT_LIST.matches(bytes("XXXXA0A023\n")));
        assertTrue(ZincFileFormat.ORTHOLOG_UNIPROT_LIST.matches(bytes("A0A023GPI8\n")));
    }

    @Test
    public void checkFileRefusesMissingAndInvalidFiles(@TempDir Path tempDir) throws IOException {
        Path validFile = Files.write(tempDir.resolve("valid.csv"), bytes(ZincTestFiles.ORTHOLOGS_CSV));
        Path captchaFile = Files.write(tempDir.resolve("captcha.csv"), bytes(ZincTestFiles.CAPTCHA_REDIRECT_PAGE));

        ZincFileFormat.ORTHOLOGS_CSV.checkFile(validFile);
        assertThrows(IOException.class, () -> ZincFileFormat.ORTHOLOGS_CSV.checkFile(captchaFile));
        assertThrows(IOException.class, () -> ZincFileFormat.ORTHOLOGS_CSV.checkFile(tempDir.resolve("missing.csv")));
    }

    private static byte[] bytes(String content) {
        return content.getBytes(StandardCharsets.UTF_8);
    }
}
