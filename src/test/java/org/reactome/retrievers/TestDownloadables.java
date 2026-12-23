package org.reactome.retrievers;

import org.json.JSONArray;
import org.json.JSONObject;
import org.reactome.DownloadInfo;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Helpers for retriever tests that download from a local server into a temporary directory.
 *
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 12/21/2026
 */
public final class TestDownloadables {

    private TestDownloadables() {}

    /**
     * Returns a Downloadable of the resource that fetches baseURL + remoteFileName and saves it in the download
     * directory instead of the configured one.
     */
    public static DownloadInfo.Downloadable create(
        String resourceName, String baseURL, String remoteFileName, String localFileName, Path downloadDirectory) {

        JSONObject downloadJSON = new JSONObject()
            .put("type", "file")
            .put("baseURL", baseURL)
            .put("fileName", remoteFileName)
            .put("fileNameIsRegex", false)
            .put("localName", localFileName);

        DownloadInfo downloadInfo = new DownloadInfo(resourceName);
        return downloadInfo.new Downloadable(downloadJSON) {
            @Override
            public Path getLocalFilePath() {
                return downloadDirectory.resolve(getLocalFileName());
            }
        };
    }

    /**
     * Returns an EnsEMBL BioMart Downloadable of the resource for the species and search terms, saving its file in
     * the download directory instead of the configured one.
     */
    public static DownloadInfo.Downloadable createBioMart(
        String resourceName, String species, List<String> searchTerms, String localFileName, Path downloadDirectory) {

        JSONObject downloadJSON = new JSONObject()
            .put("type", "biomart")
            .put("searchTerms", new JSONArray(searchTerms))
            .put("species", species)
            .put("localName", localFileName);

        DownloadInfo downloadInfo = new DownloadInfo(resourceName);
        return downloadInfo.new Downloadable(downloadJSON) {
            @Override
            public Path getLocalFilePath() {
                return downloadDirectory.resolve(getLocalFileName());
            }
        };
    }

    public static List<String> listFileNames(Path directory) throws IOException {
        try (Stream<Path> paths = Files.list(directory)) {
            return paths.map(path -> path.getFileName().toString()).sorted().collect(Collectors.toList());
        }
    }

    public static void deleteRecursively(Path directory) throws IOException {
        try (Stream<Path> paths = Files.walk(directory)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).collect(Collectors.toList())) {
                Files.deleteIfExists(path);
            }
        }
    }
}
