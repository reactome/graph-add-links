package org.reactome.utils.zinc;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.reactome.retrievers.Retriever;
import org.reactome.utils.ResourceJSONParser;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks that every resource downloading from ZINC15 uses the checking ZINC retriever, with the format of the file it
 * downloads. Resources can share zinc_uniprot_ortholog.csv (only ZincSubstances downloads it while the six resources
 * that check ZINC15 listings are removed, #38), and whichever takes its lock first writes it for all of them, so one
 * resource with an unchecked retriever could save a CAPTCHA page for every one.
 */
public class ZincRetrieverConfigurationTest {

    @Test
    public void everyZinc15DownloadIsChecked() throws Exception {
        List<String> zinc15Resources = new ArrayList<>();
        for (Map.Entry<String, JSONObject> resource : ResourceJSONParser.getResourceJSONObjects().entrySet()) {
            JSONArray downloads = resource.getValue().optJSONArray("downloads");
            for (int i = 0; downloads != null && i < downloads.length(); i++) {
                JSONObject download = downloads.getJSONObject(i);
                if (!download.optString("baseURL").contains("zinc15.docking.org")) {
                    continue;
                }
                String resourceName = resource.getKey();
                zinc15Resources.add(resourceName);

                // Found the same way Main finds a resource's retriever
                Retriever retriever = (Retriever) Class.forName(
                    "org.reactome.resource." + resourceName.toLowerCase() + "." + resourceName + "FileRetriever"
                ).getDeclaredConstructor().newInstance();

                assertTrue(retriever instanceof ZincSingleFileRetriever,
                    resourceName + " downloads from ZINC15 without ZincSingleFileRetriever's checks");
                ZincFileFormat expectedFormat = download.getString("localName").endsWith(".csv") ?
                    ZincFileFormat.ORTHOLOGS_CSV : ZincFileFormat.ORTHOLOG_UNIPROT_LIST;
                assertEquals(expectedFormat, ((ZincSingleFileRetriever) retriever).getFileFormat(), resourceName);
            }
        }

        assertEquals(2, zinc15Resources.size(), "ZINC15 resources found: " + zinc15Resources);
    }
}
