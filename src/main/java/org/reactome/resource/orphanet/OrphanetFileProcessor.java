package org.reactome.resource.orphanet;

import org.reactome.fileprocessors.FileProcessor;

import javax.xml.transform.*;
import javax.xml.transform.stream.StreamResult;
import javax.xml.transform.stream.StreamSource;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.reactome.utils.XMLUtils.newSecureTransformerFactory;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 11/20/2023
 */
public class OrphanetFileProcessor implements FileProcessor {
    /**
     * The fewest gene symbol to UniProt pairs a genes file must give to be used. en_product6.xml of 2026-12-14
     * gave 3,342; a file giving far fewer has most likely changed its layout, and inserting it would quietly drop
     * most of the Orphanet links.
     */
    static final int MINIMUM_PAIRS = 1000;

    private Path filePath;
    private int minimumPairs;
    private Map<String, Set<String>> uniProtToResourceIdentifiers;

    public OrphanetFileProcessor(Path filePath) throws IOException {
        this(filePath, MINIMUM_PAIRS);
    }

    /** For tests: a processor that accepts a file giving at least minimumPairs pairs. */
    OrphanetFileProcessor(Path filePath, int minimumPairs) {
        this.filePath = filePath;
        this.minimumPairs = minimumPairs;
    }

    @Override
    public Map<String, Set<String>> getSourceToResourceIdentifiers() throws IOException {
        transformOrphanetXML();

        if (this.uniProtToResourceIdentifiers == null || this.uniProtToResourceIdentifiers.isEmpty()) {
            Map<String, Set<String>> uniProtToOrphanet = new HashMap<>();

            Files.readAllLines(getTransformedFilePath()).forEach(line -> {
                String[] lineColumns = line.split(",");

                if (lineColumns.length >= 3) {
                    String orphanetId = lineColumns[0];
                    String uniProtId = lineColumns[2];

                    if (!uniProtId.isEmpty() && !orphanetId.isEmpty()) {
                        uniProtToOrphanet.computeIfAbsent(uniProtId, k -> new HashSet<>()).add(orphanetId);
                    }
                }
            });

            // An Orphanet file whose layout has changed transforms to nothing, or to far fewer pairs than usual:
            // refuse it rather than report that there is nothing, or little, to insert.
            int pairs = uniProtToOrphanet.values().stream().mapToInt(Set::size).sum();
            if (pairs < this.minimumPairs) {
                throw new IllegalStateException("Only " + pairs + " gene symbol to UniProt pair(s) were read from "
                    + getFilePath() + ", fewer than the " + this.minimumPairs + " expected; has the layout of"
                    + " Orphanet's genes file (en_product6.xml) changed?");
            }
            this.uniProtToResourceIdentifiers = uniProtToOrphanet;
        }

        return this.uniProtToResourceIdentifiers;
    }

    private void transformOrphanetXML() {
        TransformerFactory factory = newSecureTransformerFactory();

        Source source = new StreamSource(this.getClass().getClassLoader().getResourceAsStream(
            "xml_transformers/orphanet_transform.xsl"));
        try {
            Transformer transformer = factory.newTransformer(source);

            Source xmlSource = new StreamSource(getFilePath().toString());
            Result outputTarget =  new StreamResult(new File(getTransformedFilePath().toString()));
            transformer.transform(xmlSource, outputTarget);
        } catch (TransformerException e) {
            throw new RuntimeException("Unable to transform Orphanet XML" ,e);
        }
    }

    private Path getTransformedFilePath() {
        return Paths.get(getFilePath().toString() + ".transformed.csv");
    }

    private Path getFilePath() {
        return this.filePath;
    }
}
