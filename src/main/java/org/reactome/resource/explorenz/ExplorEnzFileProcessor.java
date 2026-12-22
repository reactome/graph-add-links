package org.reactome.resource.explorenz;

import org.reactome.fileprocessors.FileProcessor;
import org.reactome.resource.enzymenomenclature.EnzymeDatFileProcessor;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

/**
 * ExplorEnz publishes no UniProt mapping of its own, so its links come from ExPASy's ENZYME file (enzyme.dat):
 * both resources use the same EC numbers as identifiers, so a UniProt accession that ExPASy maps to an EC number is
 * linked to that EC number's ExplorEnz entry.
 *
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 12/16/2026
 */
public class ExplorEnzFileProcessor implements FileProcessor {
    private final EnzymeDatFileProcessor enzymeDatFileProcessor;

    public ExplorEnzFileProcessor(Path filePath) throws IOException {
        this.enzymeDatFileProcessor = new EnzymeDatFileProcessor(filePath);
    }

    @Override
    public Map<String, Set<String>> getSourceToResourceIdentifiers() throws IOException {
        return this.enzymeDatFileProcessor.getSourceToResourceIdentifiers();
    }
}
