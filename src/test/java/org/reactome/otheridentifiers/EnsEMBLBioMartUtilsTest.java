package org.reactome.otheridentifiers;

import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * BioMart responses are refused when they report an error or are incomplete, and keep only lines with an
 * identifier.
 */
public class EnsEMBLBioMartUtilsTest {

    private static final String QUERY = "hsapiens_gene_ensembl/uniprotswissprot";

    @Test
    public void completedResponseReturnsRowsWithoutStamp() throws IOException {
        List<String> response = Arrays.asList(
            "ENSG00000139618\tENST00000380152\tENSP00000369497\tP51587",
            "ENSG00000141510\tENST00000269305\tENSP00000269305\tP04637",
            "[success]"
        );

        assertEquals(response.subList(0, 2), getCompletedQueryResults(response));
    }

    @Test
    public void completedResponseWithTrailingBlankLineIsAccepted() throws IOException {
        List<String> response = Arrays.asList(
            "ENSG00000139618\tENST00000380152\tENSP00000369497\tP51587",
            "[success]",
            ""
        );

        assertEquals(response.subList(0, 1), getCompletedQueryResults(response));
    }

    @Test
    public void completedEmptyResultIsAccepted() throws IOException {
        assertTrue(getCompletedQueryResults(Collections.singletonList("[success]")).isEmpty());
    }

    @Test
    public void completedResponseKeepsOnlyRowsWithAnIdentifier() throws IOException {
        List<String> response = Arrays.asList(
            "G1\tT1\tP1\tQ1",
            "G2\tT2\tP2\t",
            "G3\tT3\tP3",
            "G4\tT4\tP4\tQ4",
            "[success]"
        );

        assertEquals(Arrays.asList("G1\tT1\tP1\tQ1", "G4\tT4\tP4\tQ4"), getCompletedQueryResults(response));
    }

    @Test
    public void queryErrorIsRefused() {
        List<String> response = Collections.singletonList(
            "Query ERROR: caught BioMart::Exception::Usage: Dataset nosuchspecies_gene_ensembl NOT FOUND"
        );

        IOException e = assertThrows(IOException.class, () -> getCompletedQueryResults(response));
        assertTrue(e.getMessage().contains("NOT FOUND"), e.getMessage());
    }

    @Test
    public void queryErrorBeforeStampIsRefused() {
        List<String> response = Arrays.asList(
            "ENSG00000139618\tENST00000380152\tENSP00000369497\tP51587",
            "Query ERROR: caught BioMart::Exception: something went wrong",
            "[success]"
        );

        assertThrows(IOException.class, () -> getCompletedQueryResults(response));
    }

    @Test
    public void truncatedResponseIsRefused() {
        List<String> response = Arrays.asList(
            "ENSG00000139618\tENST00000380152\tENSP00000369497\tP51587",
            "ENSG00000141510\tENST00000269305\tENSP000002"
        );

        IOException e = assertThrows(IOException.class, () -> getCompletedQueryResults(response));
        assertTrue(e.getMessage().contains("incomplete"), e.getMessage());
    }

    @Test
    public void emptyResponseIsRefused() {
        assertThrows(IOException.class, () -> getCompletedQueryResults(Collections.emptyList()));
    }

    private static List<String> getCompletedQueryResults(List<String> responseLines) throws IOException {
        BufferedReader response = new BufferedReader(new StringReader(String.join("\n", responseLines)));
        return EnsEMBLBioMartUtils.getCompletedQueryResults(response, QUERY);
    }
}
