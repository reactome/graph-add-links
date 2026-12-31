package org.reactome.resource.mondo.helpers;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Reads the current Mondo terms of mondo.obo.
 *
 * Only {@code [Term]} blocks whose id is a MONDO id are kept: any other block header
 * ({@code [Typedef]}, {@code [Instance]}) ends the current term and its lines are skipped,
 * and the terms mondo.obo imports from other ontologies (CHEBI, GO, genes, ...) are skipped.
 * Terms marked {@code is_obsolete: true} are skipped.
 *
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 * Created 7/25/2025
 */
public class MondoOBOFileParser {
	private static final String MONDO_PREFIX = "MONDO:";

	private Path filePath;

	public MondoOBOFileParser(Path filePath) {
		this.filePath = filePath;
	}

	public List<MondoTerm> parseOBOFile() throws IOException {
		List<MondoTerm> terms = new ArrayList<>();
		try (BufferedReader reader = Files.newBufferedReader(getFilePath())) {
			String line;
			MondoTerm currentTerm = null;
			while ((line = reader.readLine()) != null) {
				line = line.trim();
				if (line.isEmpty()) {
					continue;
				}

				if (isBlockHeader(line)) {
					addIfCurrentMondoTerm(terms, currentTerm);
					// Lines of a block other than [Term] (e.g. [Typedef]) belong to no term.
					currentTerm = line.equals("[Term]") ? new MondoTerm() : null;
				} else if (currentTerm != null) {
					parseTermLine(currentTerm, line);
				}
			}
			addIfCurrentMondoTerm(terms, currentTerm);
		}
		return terms;
	}

	private static boolean isBlockHeader(String line) {
		return line.startsWith("[") && line.endsWith("]");
	}

	private static void addIfCurrentMondoTerm(List<MondoTerm> terms, MondoTerm term) {
		if (term != null && term.isMondoTerm() && term.getName() != null && !term.isObsolete()) {
			terms.add(term);
		}
	}

	private static void parseTermLine(MondoTerm term, String line) {
		if (line.startsWith("id:")) {
			term.setRawId(valueOf(line, "id:"));
		} else if (line.startsWith("name:")) {
			term.setName(valueOf(line, "name:"));
		} else if (line.startsWith("def:")) {
			term.setDef(valueOf(line, "def:"));
		} else if (line.startsWith("is_obsolete:")) {
			term.setObsolete(valueOf(line, "is_obsolete:").equals("true"));
		} else if (line.startsWith("xref:")) {
			term.addXRef(MondoXRef.parse(valueOf(line, "xref:")));
		}
	}

	private static String valueOf(String line, String tag) {
		return line.substring(tag.length()).trim();
	}

	private Path getFilePath() {
		return this.filePath;
	}

	public static class MondoTerm {
		private String rawId;
		private String name;
		private String def;
		private boolean obsolete;
		private List<MondoXRef> xrefs = new ArrayList<>();

		@Override
		public String toString() {
			return getId() + " - " + name;
		}

		/**
		 * @return The MONDO id without its "MONDO:" prefix (e.g. "0000001"), as the Mondo
		 * ReferenceDatabase's accessURL expects.
		 */
		public String getId() {
			return isMondoTerm() ? this.rawId.substring(MONDO_PREFIX.length()) : this.rawId;
		}

		public String getName() {
			return this.name;
		}

		public String getDef() {
			return this.def;
		}

		public boolean isObsolete() {
			return this.obsolete;
		}

		/**
		 * @return Every cross-referenced identifier, without its qualifier.
		 */
		public List<String> getXRefs() {
			return this.xrefs.stream().map(MondoXRef::getIdentifier).collect(Collectors.toList());
		}

		/**
		 * @return The Disease Ontology identifiers (e.g. "DOID:162") Mondo states are equivalent
		 * to this term. A DOID cross-reference is kept only when its qualifier is
		 * MONDO:equivalentTo, or MONDO:equivalentObsolete (the DOID term is obsolete but was
		 * equivalent to this one). Any other qualifier, or none, is not an equivalence.
		 * Empty for an obsolete term.
		 */
		public List<String> getDiseaseOntologyXRefs() {
			if (isObsolete()) {
				return Collections.emptyList();
			}
			return this.xrefs.stream()
				.filter(MondoXRef::isDiseaseOntology)
				.filter(MondoXRef::isEquivalent)
				.map(MondoXRef::getIdentifier)
				.collect(Collectors.toList());
		}

		private boolean isMondoTerm() {
			return this.rawId != null && this.rawId.startsWith(MONDO_PREFIX);
		}

		private void setRawId(String rawId) {
			this.rawId = rawId;
		}

		private void setName(String name) {
			this.name = name;
		}

		private void setDef(String def) {
			this.def = def;
		}

		private void setObsolete(boolean obsolete) {
			this.obsolete = obsolete;
		}

		private void addXRef(MondoXRef xref) {
			this.xrefs.add(xref);
		}
	}

	/**
	 * One xref line's value, e.g. {@code DOID:162 {source="MONDO:equivalentTo", source="EFO:0000311"}}.
	 */
	static class MondoXRef {
		private static final Pattern SOURCE = Pattern.compile("source=\"([^\"]*)\"");
		private static final Set<String> EQUIVALENCE_SOURCES = new HashSet<>(Arrays.asList(
			"MONDO:equivalentTo",
			"MONDO:equivalentObsolete"
		));

		private final String identifier;
		private final Set<String> sources;

		private MondoXRef(String identifier, Set<String> sources) {
			this.identifier = identifier;
			this.sources = sources;
		}

		static MondoXRef parse(String value) {
			int qualifierStart = value.indexOf('{');
			String identifierPart = qualifierStart >= 0 ? value.substring(0, qualifierStart) : value;
			String identifier = identifierPart.trim().split("\\s+")[0];

			Set<String> sources = new HashSet<>();
			if (qualifierStart >= 0) {
				int qualifierEnd = value.indexOf('}', qualifierStart);
				String qualifier = qualifierEnd >= 0 ?
					value.substring(qualifierStart, qualifierEnd) : value.substring(qualifierStart);
				Matcher matcher = SOURCE.matcher(qualifier);
				while (matcher.find()) {
					sources.add(matcher.group(1));
				}
			}
			return new MondoXRef(identifier, sources);
		}

		String getIdentifier() {
			return this.identifier;
		}

		boolean isDiseaseOntology() {
			return this.identifier.startsWith("DOID:");
		}

		boolean isEquivalent() {
			return this.sources.stream().anyMatch(EQUIVALENCE_SOURCES::contains);
		}
	}
}
