package org.reactome.resource.mondo.helpers;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Reads the current Mondo terms of mondo.obo.
 *
 * Only {@code [Term]} blocks whose id is a MONDO id ({@code MONDO:} and seven digits) are kept.
 * Any line starting with {@code [} is a block header: it ends the current term, and the lines
 * of a block other than {@code [Term]} ({@code [Typedef]}, {@code [Instance]}) are skipped.
 * The terms mondo.obo imports from other ontologies (CHEBI, GO, genes, ...) are skipped, as are
 * terms with any {@code is_obsolete: true} line and terms with more than one {@code id:} line.
 * Trailing modifiers ({@code {...}}) and comments ({@code ! ...}) are ignored on {@code id:}
 * and {@code is_obsolete:} lines and on block headers.
 *
 * The file must start with an OBO header holding {@code format-version:} and
 * {@code ontology: mondo}, before its first block; otherwise (an empty file, an HTML page,
 * another ontology) it is refused with an {@link IllegalStateException}. So is a file that is
 * not UTF-8, one with a block header missing its closing ']', and one with [Term] blocks but no
 * [Typedef] or [Instance] block after the last of them: mondo.obo puts its [Typedef] blocks
 * after all its terms, so such a file was most likely cut off among its terms.
 *
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 * Created 7/25/2025
 */
public class MondoOBOFileParser {
	private static final String MONDO_PREFIX = "MONDO:";
	private static final String BYTE_ORDER_MARK = "\uFEFF";
	private static final Set<String> BLOCKS_AFTER_TERMS = new HashSet<>(Arrays.asList("[Typedef]", "[Instance]"));
	private static final Pattern MONDO_ID = Pattern.compile("MONDO:\\d{7}");

	private Path filePath;

	public MondoOBOFileParser(Path filePath) {
		this.filePath = filePath;
	}

	public List<MondoTerm> parseOBOFile() throws IOException {
		try {
			return parseUTF8OBOFile();
		} catch (CharacterCodingException e) {
			throw new IllegalStateException("The Mondo file " + getFilePath() + " is not UTF-8 text: " + e, e);
		}
	}

	private List<MondoTerm> parseUTF8OBOFile() throws IOException {
		List<MondoTerm> terms = new ArrayList<>();
		try (BufferedReader reader = Files.newBufferedReader(getFilePath())) {
			String line;
			MondoTerm currentTerm = null;
			boolean inFileHeader = true;
			boolean hasFormatVersion = false;
			boolean isMondoOntology = false;
			boolean firstLine = true;
			boolean hasTermBlock = false;
			boolean hasBlockAfterLastTerm = false;
			while ((line = reader.readLine()) != null) {
				if (firstLine && line.startsWith(BYTE_ORDER_MARK)) {
					line = line.substring(BYTE_ORDER_MARK.length());
				}
				firstLine = false;
				line = line.trim();
				if (line.isEmpty()) {
					continue;
				}

				if (inFileHeader && !isBlockHeader(line)) {
					hasFormatVersion |= line.startsWith("format-version:");
					isMondoOntology |= line.startsWith("ontology:") &&
						firstToken(valueOf(line, "ontology:")).equals("mondo");
				} else if (isBlockHeader(line)) {
					if (inFileHeader) {
						checkFileHeader(hasFormatVersion, isMondoOntology);
						inFileHeader = false;
					}
					addIfCurrentMondoTerm(terms, currentTerm);
					// Lines of a block other than [Term] (e.g. [Typedef]) belong to no term.
					String blockName = blockName(line);
					boolean isTermBlock = blockName.equals("[Term]");
					hasTermBlock |= isTermBlock;
					// Only a complete [Typedef] or [Instance] header line shows the terms before it
					// are complete; the block it starts may itself be cut off.
					hasBlockAfterLastTerm = !isTermBlock && BLOCKS_AFTER_TERMS.contains(blockName);
					currentTerm = isTermBlock ? new MondoTerm() : null;
				} else if (currentTerm != null) {
					parseTermLine(currentTerm, line);
				}
			}
			if (inFileHeader) {
				checkFileHeader(hasFormatVersion, isMondoOntology);
			}
			if (hasTermBlock && !hasBlockAfterLastTerm) {
				throw new IllegalStateException("The Mondo file " + getFilePath() + " looks cut off: no block " +
					"(such as [Typedef]) follows its last [Term], though mondo.obo puts them after all its terms");
			}
			addIfCurrentMondoTerm(terms, currentTerm);
		}
		return terms;
	}

	private void checkFileHeader(boolean hasFormatVersion, boolean isMondoOntology) {
		if (!hasFormatVersion || !isMondoOntology) {
			throw new IllegalStateException("The Mondo file " + getFilePath() + " is not a Mondo OBO file: " +
				"its header, before the first block, has no " +
				(!hasFormatVersion ? "'format-version:' line" : "'ontology: mondo' line"));
		}
	}

	private static boolean isBlockHeader(String line) {
		return line.startsWith("[");
	}

	/**
	 * @return The header up to its closing bracket, e.g. "[Term]" for "[Term] ! a comment"
	 */
	private String blockName(String header) {
		int end = header.indexOf(']');
		if (end < 0) {
			throw new IllegalStateException("The Mondo file " + getFilePath() + " looks cut off or malformed: " +
				"a block header has no closing ']'");
		}
		return header.substring(0, end + 1);
	}

	private static void addIfCurrentMondoTerm(List<MondoTerm> terms, MondoTerm term) {
		if (term != null && term.isMondoTerm() && !term.hasDuplicateId() && term.getName() != null &&
			!term.isObsolete()) {
			terms.add(term);
		}
	}

	private static void parseTermLine(MondoTerm term, String line) {
		if (line.startsWith("id:")) {
			term.setRawId(firstToken(valueOf(line, "id:")));
		} else if (line.startsWith("name:")) {
			term.setName(valueOf(line, "name:"));
		} else if (line.startsWith("def:")) {
			term.setDef(valueOf(line, "def:"));
		} else if (line.startsWith("is_obsolete:")) {
			// Once marked obsolete, a term stays obsolete, whatever a later is_obsolete: line says.
			if (firstToken(valueOf(line, "is_obsolete:")).equals("true")) {
				term.setObsolete(true);
			}
		} else if (line.startsWith("xref:")) {
			term.addXRef(MondoXRef.parse(valueOf(line, "xref:")));
		}
	}

	private static String valueOf(String line, String tag) {
		return line.substring(tag.length()).trim();
	}

	/**
	 * @return The value without a trailing modifier ({...}) or comment (! ...): the values
	 * read through this (an id, a boolean) contain no whitespace.
	 */
	private static String firstToken(String value) {
		String token = value.split("[\\s{!]", 2)[0];
		return token;
	}

	private Path getFilePath() {
		return this.filePath;
	}

	public static class MondoTerm {
		private String rawId;
		private String name;
		private String def;
		private boolean obsolete;
		private boolean duplicateId;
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
		 * to this term. A DOID cross-reference is kept only when its qualifier includes the source
		 * MONDO:equivalentTo, or MONDO:equivalentObsolete (the DOID term is obsolete but was
		 * equivalent to this one). Any other qualifier, or none, is not an equivalence.
		 * Obsolete terms are left out by {@link MondoOBOFileParser#parseOBOFile()}, not here.
		 */
		public List<String> getDiseaseOntologyXRefs() {
			return this.xrefs.stream()
				.filter(MondoXRef::isDiseaseOntology)
				.filter(MondoXRef::isEquivalent)
				.map(MondoXRef::getIdentifier)
				.collect(Collectors.toList());
		}

		private boolean isMondoTerm() {
			return this.rawId != null && MONDO_ID.matcher(this.rawId).matches();
		}

		private boolean hasDuplicateId() {
			return this.duplicateId;
		}

		private void setRawId(String rawId) {
			if (this.rawId != null) {
				this.duplicateId = true;
			}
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
	 * Its form is: identifier, optional quoted description, optional {qualifier}, optional ! comment.
	 */
	static class MondoXRef {
		private static final Pattern SOURCE = Pattern.compile("(?<![\\w:])source\\s*=\\s*\"([^\"]*)\"");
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
			String identifier = value.split("[\\s{!]", 2)[0];
			int qualifierStart = skipWhitespace(value, afterDescription(value, identifier.length()));

			Set<String> sources = new HashSet<>();
			// A qualifier only right after the identifier and description: a '{' further on is
			// in a comment, or in a malformed description.
			if (qualifierStart < value.length() && value.charAt(qualifierStart) == '{') {
				int qualifierEnd = value.indexOf('}', qualifierStart);
				// A qualifier with no closing brace (a line cut off) names no source.
				if (qualifierEnd >= 0) {
					Matcher matcher = SOURCE.matcher(value.substring(qualifierStart, qualifierEnd));
					while (matcher.find()) {
						sources.add(matcher.group(1));
					}
				}
			}
			return new MondoXRef(identifier, sources);
		}

		/**
		 * @return The index just after the xref's optional quoted description, which may itself
		 * contain '{' ({@code DOID:4 "a {b" {source=...}}), or {@code from} if it has none.
		 */
		private static int afterDescription(String value, int from) {
			int i = skipWhitespace(value, from);
			if (i >= value.length() || value.charAt(i) != '"') {
				return from;
			}
			for (i = i + 1; i < value.length(); i++) {
				if (value.charAt(i) == '\\') {
					i++;
				} else if (value.charAt(i) == '"') {
					return i + 1;
				}
			}
			return value.length();
		}

		private static int skipWhitespace(String value, int from) {
			int i = from;
			while (i < value.length() && Character.isWhitespace(value.charAt(i))) {
				i++;
			}
			return i;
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
