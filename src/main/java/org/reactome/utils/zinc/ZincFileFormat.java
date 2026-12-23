package org.reactome.utils.zinc;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Predicate;

import static org.reactome.utils.UniProtUtils.isValidUniProtId;

/**
 * The formats of the files downloaded from ZINC15, recognized by their first line.
 *
 * Checking the first line rejects anything that is not the expected file: ZINC15's CAPTCHA page or the redirect
 * to it, any other error page, and an empty file.
 */
public enum ZincFileFormat {
    /**
     * orthologs.csv?count=all: a header row, then one ortholog per row.
     * Header as served by ZINC15 (Internet Archive copy of 2024-07-07).
     */
    ORTHOLOGS_CSV(
        "the header 'name,description,uniprot,chembl,gene_name'",
        firstLine -> firstLine.equals("name,description,uniprot,chembl,gene_name")
    ),

    /**
     * orthologs.txt:uniprot?count=all: no header, one UniProt accession per line.
     */
    ORTHOLOG_UNIPROT_LIST(
        "a UniProt accession on its first line",
        firstLine -> isValidUniProtId(firstLine)
    );

    private final String description;
    private final Predicate<String> firstLineCheck;

    ZincFileFormat(String description, Predicate<String> firstLineCheck) {
        this.description = description;
        this.firstLineCheck = firstLineCheck;
    }

    public String getDescription() {
        return this.description;
    }

    public boolean matches(byte[] content) {
        try (BufferedReader reader = new BufferedReader(
                 new InputStreamReader(new ByteArrayInputStream(content), StandardCharsets.ISO_8859_1))) {
            return matches(reader);
        } catch (IOException e) {
            return false;
        }
    }

    public boolean matches(Path filePath) {
        if (!Files.isRegularFile(filePath)) {
            return false;
        }

        try (BufferedReader reader = Files.newBufferedReader(filePath, StandardCharsets.ISO_8859_1)) {
            return matches(reader);
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * @throws IOException if the file is missing or does not have this format, so it is not processed as if it
     * were data
     */
    public void checkFile(Path filePath) throws IOException {
        if (!matches(filePath)) {
            throw new IOException(filePath + " is not a ZINC15 file with " + getDescription() +
                " (it may be an error or CAPTCHA page saved by an earlier download): not processing it");
        }
    }

    private boolean matches(BufferedReader reader) throws IOException {
        // ISO_8859_1 so any bytes can be read; BufferedReader.readLine drops the "\r" of ZINC15's "\r\n" line endings
        String firstLine = reader.readLine();
        return firstLine != null && this.firstLineCheck.test(firstLine.trim());
    }
}
