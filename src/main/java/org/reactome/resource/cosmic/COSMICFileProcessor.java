package org.reactome.resource.cosmic;

import org.reactome.graphnodes.ReferenceGeneProduct;
import org.reactome.fileprocessors.FileProcessor;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;
import java.util.zip.GZIPInputStream;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 1/1/2024
 */
public class COSMICFileProcessor implements FileProcessor {
    private static final Logger logger = LogManager.getLogger();

    // Found by name in the header of the COSMIC Genes file (Cosmic_Genes_vNN_GRCh38.tsv.gz), as HGNC's
    // columns are: a fixed position would silently read the wrong column if COSMIC reorders them.
    static final String GENE_SYMBOL_COLUMN = "GENE_SYMBOL";

    private Path filePath;
    private Map<String, Set<String>> uniProtIdentifierToCosmicGeneName;

    public COSMICFileProcessor(Path filePath) {
        this.filePath = filePath;
    }

    @Override
    public Map<String, Set<String>> getSourceToResourceIdentifiers() throws IOException {
        if (this.uniProtIdentifierToCosmicGeneName == null || this.uniProtIdentifierToCosmicGeneName.isEmpty()) {
            Set<String> cosmicGeneNames = getCosmicGeneNames();

            Map<String, List<String>> uniProtIdentifierToGeneNames = new HashMap<>();
            ReferenceGeneProduct.fetchHumanReferenceGeneProducts().forEach((uniProtIdentifier, rgps) ->
                uniProtIdentifierToGeneNames.put(uniProtIdentifier,
                    rgps.stream().flatMap(rgp -> rgp.getGeneNames().stream()).collect(Collectors.toList()))
            );

            this.uniProtIdentifierToCosmicGeneName =
                mapUniProtIdentifiersToCosmicGeneNames(uniProtIdentifierToGeneNames, cosmicGeneNames);
        }

        return this.uniProtIdentifierToCosmicGeneName;
    }

    /**
     * Maps each UniProt accession to those of its gene names that COSMIC has.
     *
     * @param uniProtIdentifierToGeneNames Gene names of the human ReferenceGeneProducts, by UniProt accession
     * @param cosmicGeneNames Gene symbols in the COSMIC Genes file
     * @return Matching COSMIC gene names by UniProt accession, for the accessions with at least one
     * @throws IllegalStateException if no UniProt accession matches a COSMIC gene: that means a broken file
     * or no human ReferenceGeneProducts, not a release without COSMIC links
     */
    Map<String, Set<String>> mapUniProtIdentifiersToCosmicGeneNames(
        Map<String, List<String>> uniProtIdentifierToGeneNames, Set<String> cosmicGeneNames) {

        Map<String, Set<String>> uniProtIdentifierToCosmicGeneNames = new HashMap<>();
        uniProtIdentifierToGeneNames.forEach((uniProtIdentifier, geneNames) -> {
            Set<String> matchingGeneNames = getMatchingGeneNames(cosmicGeneNames, geneNames);
            if (!matchingGeneNames.isEmpty()) {
                uniProtIdentifierToCosmicGeneNames.put(uniProtIdentifier, matchingGeneNames);
            }
        });

        if (uniProtIdentifierToCosmicGeneNames.isEmpty()) {
            throw new IllegalStateException("No UniProt accession maps to a COSMIC gene: " +
                uniProtIdentifierToGeneNames.size() + " human ReferenceGeneProduct accessions were read from the " +
                "graph database and " + cosmicGeneNames.size() + " gene symbols from " + getFilePath());
        }
        return uniProtIdentifierToCosmicGeneNames;
    }

    /**
     * Reads the gene symbols from the COSMIC Genes download: a tar archive wrapping a gzipped TSV file
     * (Cosmic_Genes_Tsv_vNN_GRCh38.tar containing Cosmic_Genes_vNN_GRCh38.tsv.gz).
     */
    Set<String> getCosmicGeneNames() throws IOException {
        try (TarArchiveInputStream tarInputStream =
                 new TarArchiveInputStream(new BufferedInputStream(Files.newInputStream(getFilePath())))) {
            TarArchiveEntry entry;
            while ((entry = tarInputStream.getNextEntry()) != null) {
                if (entry.isFile() && entry.getName().endsWith(".tsv.gz")) {
                    // The local file name has no release in it; the file inside the archive does
                    logger.info("Reading COSMIC genes from " + entry.getName() + " in " + getFilePath());
                    return readGeneSymbols(new BufferedReader(new InputStreamReader(
                        new GZIPInputStream(tarInputStream), StandardCharsets.ISO_8859_1)));
                }
            }
        }
        throw new IllegalStateException("No .tsv.gz file found in COSMIC archive " + getFilePath());
    }

    private Set<String> readGeneSymbols(BufferedReader reader) throws IOException {
        String headerLine = reader.readLine();
        if (headerLine == null) {
            throw new IllegalStateException("The COSMIC genes file in " + getFilePath() + " is empty");
        }
        List<String> header = Arrays.asList(headerLine.split("\t"));
        int geneSymbolIndex = header.indexOf(GENE_SYMBOL_COLUMN);
        if (geneSymbolIndex < 0) {
            throw new IllegalStateException("The COSMIC genes file in " + getFilePath() + " has no '" +
                GENE_SYMBOL_COLUMN + "' column; its header is " + header);
        }

        Set<String> geneSymbols = reader.lines()
            .map(line -> line.split("\t"))
            .filter(lineColumns -> lineColumns.length > geneSymbolIndex)
            .map(lineColumns -> lineColumns[geneSymbolIndex].trim())
            .filter(geneSymbol -> !geneSymbol.isEmpty())
            .collect(Collectors.toSet());

        if (geneSymbols.isEmpty()) {
            throw new IllegalStateException("The COSMIC genes file in " + getFilePath() + " has no gene symbols in its '" +
                GENE_SYMBOL_COLUMN + "' column");
        }
        return geneSymbols;
    }

    private Set<String> getMatchingGeneNames(Set<String> cosmicGeneNames, List<String> rgpGeneNames) {
        Set<String> matchingGeneNames = new LinkedHashSet<>();
        for (String rgpGeneName : rgpGeneNames) {
            if (cosmicGeneNames.contains(rgpGeneName)) {
                matchingGeneNames.add(rgpGeneName);
            }
        }
        return matchingGeneNames;
    }

    private Path getFilePath() {
        return this.filePath;
    }
}
