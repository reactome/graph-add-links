package org.reactome.resource.cosmic;

import org.reactome.graphnodes.ReferenceGeneProduct;
import org.reactome.fileprocessors.FileProcessor;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;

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
    // Column header of the gene symbol in the COSMIC Genes file (Cosmic_Genes_vNN_GRCh38.tsv.gz)
    static final String GENE_SYMBOL_COLUMN = "GENE_SYMBOL";

    private Path filePath;
    private Map<String, Set<String>> uniProtIdentifierToCosmicGeneName;

    public COSMICFileProcessor(Path filePath) {
        this.filePath = filePath;
    }

    @Override
    public Map<String, Set<String>> getSourceToResourceIdentifiers() throws IOException {
        if (this.uniProtIdentifierToCosmicGeneName == null || this.uniProtIdentifierToCosmicGeneName.isEmpty()) {
            Map<String, List<ReferenceGeneProduct>> uniProtIdentifierToReferenceGeneProducts =
                ReferenceGeneProduct.fetchHumanReferenceGeneProducts();
            Set<String> cosmicGeneNames = getCosmicGeneNames();

            this.uniProtIdentifierToCosmicGeneName = uniProtIdentifierToReferenceGeneProducts.entrySet().stream()
                .filter(entry -> entry.getValue().stream().flatMap(rgp -> rgp.getGeneNames().stream()).anyMatch(cosmicGeneNames::contains))
                .collect(Collectors.toMap(
                    Map.Entry::getKey,
                    entry -> getMatchingGeneNames(
                        cosmicGeneNames,
                        entry.getValue().stream().flatMap(rgp -> rgp.getGeneNames().stream()).collect(Collectors.toList())
                    )
                ));
        }

        return this.uniProtIdentifierToCosmicGeneName;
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
                    return readGeneSymbols(new BufferedReader(new InputStreamReader(
                        new GZIPInputStream(tarInputStream), StandardCharsets.ISO_8859_1)));
                }
            }
        }
        throw new IllegalStateException("No .tsv.gz file found in COSMIC archive " + getFilePath());
    }

    private Set<String> readGeneSymbols(BufferedReader reader) throws IOException {
        String header = reader.readLine();
        if (header == null) {
            throw new IllegalStateException("COSMIC genes file in " + getFilePath() + " is empty");
        }
        int geneSymbolIndex = Arrays.asList(header.split("\t")).indexOf(GENE_SYMBOL_COLUMN);
        if (geneSymbolIndex < 0) {
            throw new IllegalStateException(
                "Column " + GENE_SYMBOL_COLUMN + " not found in COSMIC genes file header: " + header);
        }

        return reader.lines()
            .map(line -> line.split("\t"))
            .filter(lineColumns -> lineColumns.length > geneSymbolIndex && !lineColumns[geneSymbolIndex].isEmpty())
            .map(lineColumns -> lineColumns[geneSymbolIndex])
            .collect(Collectors.toSet());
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
