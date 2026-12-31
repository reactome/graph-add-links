package org.reactome.utils;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class UniProtUtilsTest {

    @ParameterizedTest
    @ValueSource(strings = {
        "O43451", "P12345", "Q9DBG9",
        "A0A023GPI8", "A0A3Q9U766", "A1B2C3"
    })
    public void validUniProtIdsAccepted(String uniprotId) {
        assertTrue(UniProtUtils.isValidUniProtId(uniprotId));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "P12345-junk", "junkA0A023",
        "O43451,MGA_HUMAN", "P12345 Internal Server Error", "Error code A0A023",
        "O43451ABCD", "XXXXA0A023",
        "P12345,A0A023GPI8", " P12345", "P12345 ", "P12345\n", "A0A023\n", "p12345", "",
        "P1234", "A0A023GPI", "A0A023GPI8AB12", "A01234",
        "P12345-2", "A0A023GPI8-3", "P12345-", "P12345-x", "A0A023GPI8-3x"
    })
    public void stringsContainingMoreThanAnAccessionRejected(String uniprotId) {
        assertFalse(UniProtUtils.isValidUniProtId(uniprotId));
    }
}
