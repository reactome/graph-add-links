package org.reactome.resource.hgnc;

import org.reactome.fileprocessors.FileProcessor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 12/27/2023
 */
public class HGNCFileProcessor implements FileProcessor {
    // Found by name in the file's header: HGNC adds and removes columns between releases,
    // and a fixed position silently read the wrong one (PubMed ids in place of UniProt's).
    static final String HGNC_IDENTIFIER_COLUMN = "hgnc_id";
    static final String UNIPROT_IDENTIFIERS_COLUMN = "uniprot_ids";

    private Path filePath;
    private Map<String, Set<String>> uniProtToResourceIdentifiers;

    public HGNCFileProcessor(Path filePath) throws IOException {
        this.filePath = filePath;
    }

    @Override
    public Map<String, Set<String>> getSourceToResourceIdentifiers() throws IOException {
        if (this.uniProtToResourceIdentifiers == null || this.uniProtToResourceIdentifiers.isEmpty()) {
            Map<String, Set<String>> uniProtToHGNC = new HashMap<>();

            try (Stream<String> lines = Files.lines(getFilePath(), StandardCharsets.ISO_8859_1)) {
                Iterator<String> iterator = lines.iterator();
                if (!iterator.hasNext()) {
                    throw new IllegalStateException("The HGNC file " + getFilePath() + " is empty");
                }
                List<String> header = Arrays.asList(iterator.next().split("\t"));
                int hgncIndex = columnIndex(header, HGNC_IDENTIFIER_COLUMN);
                int uniProtIndex = columnIndex(header, UNIPROT_IDENTIFIERS_COLUMN);

                while (iterator.hasNext()) {
                    String[] lineColumns = iterator.next().split("\t");
                    if (lineColumns.length <= Math.max(hgncIndex, uniProtIndex)) {
                        continue;
                    }
                    String hgncId = lineColumns[hgncIndex].replace("HGNC:", "");
                    String uniprotString = lineColumns[uniProtIndex];

                    if (!hgncId.isEmpty() && !uniprotString.isEmpty()) {
                        for (String uniProtId : uniprotString.split("\\|")) {
                            String accession = uniProtId.replaceAll("\"", "").trim();
                            if (!accession.isEmpty()) {
                                uniProtToHGNC.computeIfAbsent(accession, k -> new HashSet<>()).add(hgncId);
                            }
                        }
                    }
                }
            }

            if (uniProtToHGNC.isEmpty()) {
                throw new IllegalStateException(
                    "No UniProt accession maps to an HGNC identifier in " + getFilePath());
            }
            this.uniProtToResourceIdentifiers = uniProtToHGNC;
        }

        return this.uniProtToResourceIdentifiers;
    }

    private int columnIndex(List<String> header, String column) {
        int index = header.indexOf(column);
        if (index < 0) {
            throw new IllegalStateException(
                "The HGNC file " + getFilePath() + " has no '" + column + "' column; its header is " + header);
        }
        return index;
    }

    private Path getFilePath() {
        return this.filePath;
    }
}
