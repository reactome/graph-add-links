package org.reactome.utils.zinc;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Detects when ZINC15 has answered a request with its CAPTCHA redirect page instead of the requested data.
 *
 * ZINC15 redirects requests to /captcha/?next=... and, because the redirect goes from https to http,
 * HttpURLConnection does not follow it: the body of the redirect (a small HTML page) is returned as if it
 * were the requested CSV.
 */
public class ZincCaptchaDetector {
    private static final int LINES_TO_CHECK = 10;

    private ZincCaptchaDetector() {}

    public static boolean isCaptchaPage(List<String> lines) {
        return lines.stream()
            .limit(LINES_TO_CHECK)
            .anyMatch(line -> line.contains("/captcha/"));
    }

    public static boolean isCaptchaPage(Path filePath) throws IOException {
        // ISO_8859_1 so that any byte sequence can be read without a decoding error
        try (Stream<String> lines = Files.lines(filePath, StandardCharsets.ISO_8859_1)) {
            return isCaptchaPage(lines.limit(LINES_TO_CHECK).collect(Collectors.toList()));
        }
    }

    public static ZincCaptchaException captchaException(String source) {
        return new ZincCaptchaException(
            "ZINC15 returned a CAPTCHA page instead of data for " + source + ". " +
            "ZINC15 now requires a CAPTCHA for all requests, so its files cannot be downloaded automatically."
        );
    }

    public static class ZincCaptchaException extends RuntimeException {
        public ZincCaptchaException(String message) {
            super(message);
        }
    }
}
