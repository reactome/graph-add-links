package org.reactome.utils.zinc;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class ZincCaptchaDetectorTest {

    // The body ZINC15 returns for https://zinc15.docking.org/orthologs.csv?count=all
    private static final List<String> CAPTCHA_PAGE = Arrays.asList(
        "<!DOCTYPE HTML PUBLIC \"-//W3C//DTD HTML 3.2 Final//EN\">",
        "<title>Redirecting...</title>",
        "<h1>Redirecting...</h1>",
        "<p>You should be redirected automatically to target URL: " +
            "<a href=\"/captcha/?next=http%3A%2F%2Fzinc15.docking.org%2Forthologs.csv%3Fcount%3Dall\">" +
            "/captcha/?next=http%3A%2F%2Fzinc15.docking.org%2Forthologs.csv%3Fcount%3Dall</a>.  " +
            "If not click the link."
    );

    private static final List<String> ORTHOLOG_CSV = Arrays.asList(
        "name,gene_name,uniprot",
        "ABL1_HUMAN,ABL1,P00519",
        "ACES_HUMAN,ACHE,P22303"
    );

    @Test
    public void captchaPageIsDetected() {
        assertTrue(ZincCaptchaDetector.isCaptchaPage(CAPTCHA_PAGE));
    }

    @Test
    public void csvIsNotDetected() {
        assertFalse(ZincCaptchaDetector.isCaptchaPage(ORTHOLOG_CSV));
    }

    @Test
    public void captchaFileIsDetected(@TempDir Path tempDir) throws IOException {
        Path captchaFile = Files.write(tempDir.resolve("captcha.csv"), CAPTCHA_PAGE);
        Path csvFile = Files.write(tempDir.resolve("orthologs.csv"), ORTHOLOG_CSV);

        assertTrue(ZincCaptchaDetector.isCaptchaPage(captchaFile));
        assertFalse(ZincCaptchaDetector.isCaptchaPage(csvFile));
    }
}
