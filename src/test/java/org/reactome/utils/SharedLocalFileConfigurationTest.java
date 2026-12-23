package org.reactome.utils;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks identifier-resources.json itself. Several resources can download the same local file (for example
 * biomart/scerevisiae_uniprot for EnsEMBLGene, EnsEMBLTranscript, EnsEMBLPeptide and OtherIdentifiers). Whichever
 * resource takes the file's lock first writes it for all of them, so their downloads must be configured alike.
 */
public class SharedLocalFileConfigurationTest {

    @Test
    public void downloadsSharingALocalFileAreConfiguredAlike() {
        Map<String, List<String>> localNameToConfigurations = new TreeMap<>();
        for (Map.Entry<String, JSONObject> resource : ResourceJSONParser.getResourceJSONObjects().entrySet()) {
            JSONArray downloads = resource.getValue().optJSONArray("downloads");
            if (downloads == null) {
                continue;
            }
            for (int i = 0; i < downloads.length(); i++) {
                JSONObject download = downloads.getJSONObject(i);
                if (download.has("localName")) {
                    localNameToConfigurations.computeIfAbsent(download.getString("localName"), k -> new ArrayList<>())
                        .add(resource.getKey() + ": " + new TreeMap<>(download.toMap()));
                }
            }
        }

        assertTrue(
            localNameToConfigurations.values().stream().anyMatch(configurations -> configurations.size() > 1),
            "No local file is shared, so this test checks nothing"
        );

        List<String> mismatches = new ArrayList<>();
        for (Map.Entry<String, List<String>> entry : localNameToConfigurations.entrySet()) {
            long distinctConfigurations = entry.getValue().stream()
                .map(configuration -> configuration.substring(configuration.indexOf(": ") + 2))
                .distinct()
                .count();
            if (distinctConfigurations > 1) {
                mismatches.add(entry.getKey() + " is configured differently: " + entry.getValue());
            }
        }
        assertTrue(mismatches.isEmpty(), String.join(System.lineSeparator(), mismatches));
    }
}
