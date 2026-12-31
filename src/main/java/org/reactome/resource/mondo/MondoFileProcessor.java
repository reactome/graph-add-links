package org.reactome.resource.mondo;

import org.reactome.fileprocessors.FileProcessor;
import org.reactome.resource.mondo.helpers.MondoOBOFileParser;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 * Created 7/24/2025
 */
public class MondoFileProcessor implements FileProcessor {
	private Path filePath;
	private Map<String, Set<String>> diseaseOntologyToResourceIdentifiers;

	public MondoFileProcessor(Path filePath) {
		this.filePath = filePath;
	}

	/**
	 * @return Each Disease Ontology identifier (e.g. "DOID:162") mapped to the MONDO ids (without
	 * their prefix) Mondo states are equivalent to it
	 * @throws IllegalStateException If the file is not a whole Mondo OBO file (see
	 * {@link MondoOBOFileParser}), has no current MONDO term, or maps no DOID
	 */
	@Override
	public Map<String, Set<String>> getSourceToResourceIdentifiers() throws IOException {
		if (this.diseaseOntologyToResourceIdentifiers == null) {
			MondoOBOFileParser mondoOBOFileParser = new MondoOBOFileParser(getFilePath());
			List<MondoOBOFileParser.MondoTerm> mondoTerms = mondoOBOFileParser.parseOBOFile();
			if (mondoTerms.isEmpty()) {
				throw new IllegalStateException("The Mondo file " + getFilePath() + " has no current MONDO term");
			}

			Map<String, Set<String>> diseaseOntologyToMondo = new HashMap<>();
			for (MondoOBOFileParser.MondoTerm mondoTerm : mondoTerms) {
				for (String doID : mondoTerm.getDiseaseOntologyXRefs()) {
					diseaseOntologyToMondo.computeIfAbsent(doID, k -> new TreeSet<>()).add(mondoTerm.getId());
				}
			}
			if (diseaseOntologyToMondo.isEmpty()) {
				throw new IllegalStateException(
					"No Disease Ontology identifier maps to a MONDO term in " + getFilePath());
			}
			this.diseaseOntologyToResourceIdentifiers = diseaseOntologyToMondo;
		}

		return this.diseaseOntologyToResourceIdentifiers;
	}

	private Path getFilePath() {
		return this.filePath;
	}
}
