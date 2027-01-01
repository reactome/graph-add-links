package org.reactome.utils;

import org.junit.jupiter.api.function.Executable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Checks that a processor refused a file declaring an external entity. */
public class ExternalEntityAssertions {

    /** Text for a test's secret file: it must never reach a transformed file. */
    public static final String SECRET = "XXE-SECRET";

    private ExternalEntityAssertions() {}

    public static void assertExternalEntityRefused(Executable processing, Path transformedFile) throws IOException {
        Throwable thrown = assertThrows(Throwable.class, processing);

        boolean refusedByAccessExternalDTD = false;
        for (Throwable cause = thrown; cause != null; cause = cause.getCause()) {
            if (String.valueOf(cause.getMessage()).contains("accessExternalDTD")) {
                refusedByAccessExternalDTD = true;
            }
        }
        assertTrue(refusedByAccessExternalDTD, "refused for another reason: " + thrown);

        if (Files.exists(transformedFile)) {
            String transformed = new String(Files.readAllBytes(transformedFile), StandardCharsets.UTF_8);
            assertFalse(transformed.contains(SECRET), "the external entity's content reached " + transformedFile);
        }
        assertFalse(Files.exists(transformedFile), "a failed transform leaves no output file");
        try (Stream<Path> files = Files.list(transformedFile.toAbsolutePath().getParent())) {
            assertEquals(Collections.emptyList(),
                files.filter(file -> file.getFileName().toString().endsWith(".part")).collect(Collectors.toList()),
                "a failed transform leaves no partial file");
        }
    }
}
