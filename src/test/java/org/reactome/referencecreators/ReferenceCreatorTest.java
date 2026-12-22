package org.reactome.referencecreators;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.MockitoAnnotations;
import org.reactome.graphnodes.*;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/**
 * Tests for ReferenceCreator to ensure duplicate identifier prevention, and that a source node appearing in
 * several rows (as MondoReferenceCreator's one row per (Event or PhysicalEntity, Disease Ontology term) does)
 * keeps the external identifiers of every row.
 *
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 * Created 11/03/2025
 */
@ExtendWith(MockReferenceDatabaseParsing.class)
public class ReferenceCreatorTest {

    /** Disease Ontology id to MONDO ids, as MondoFileProcessor builds it. */
    private static final Map<String, List<String>> DO_TO_MONDO = new HashMap<>();
    static {
        DO_TO_MONDO.put("DOID:162", Collections.singletonList("0004992"));
        DO_TO_MONDO.put("DOID:3068", Collections.singletonList("0018177"));
        DO_TO_MONDO.put("DOID:3187", Collections.singletonList("0002544"));
        DO_TO_MONDO.put("DOID:9999", Collections.singletonList("0004992"));
    }

    @TempDir
    Path tempDir;

    @Mock
    private ReferenceDatabase mockReferenceDatabase;

    private TestReferenceCreator referenceCreator;

    @BeforeEach
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        when(mockReferenceDatabase.getDisplayName()).thenReturn("TestDB");
        when(mockReferenceDatabase.getDbId()).thenReturn(100L);
    }

    /**
     * Tests that when multiple IdentifierNode objects have the same dbId,
     * they are mapped correctly by dbId rather than object identity,
     * and that their external identifiers are listed once each.
     * This is the core fix for the duplicate identifiers bug.
     */
    @Test
    public void testSourceNodesMappedByDbIdNotObjectIdentity() throws IOException, URISyntaxException {
        // Create two different objects with the same dbId (simulating isoform/canonical protein)
        IdentifierNode sourceNode1 = new TestIdentifierNode(1L, "PROTEIN_1");
        IdentifierNode sourceNode2 = new TestIdentifierNode(1L, "PROTEIN_1"); // Same dbId, different object

        Map<String, Set<String>> sourceToRefMap = new HashMap<>();
        sourceToRefMap.put("PROTEIN_1", new HashSet<>(Arrays.asList("EXT_ID_1", "EXT_ID_2")));

        List<IdentifierNode> sourceNodes = Arrays.asList(sourceNode1, sourceNode2);

        // The bug would create duplicate entries because it mapped by object identity
        // The fix maps by dbId, so both objects should map to the same key
        Map<Long, List<? extends IdentifierNode>> result =
            ReferenceCreator.externalIdentifiersBySource(sourceNodes, externalIdentifiersFrom(sourceToRefMap));

        // Should have only one entry (keyed by dbId=1)
        assertThat(result.size(), is(1));
        assertThat(result.containsKey(1L), is(true));

        // Both rows have the same identifiers, so each should be listed only once
        assertThat(identifiers(result.get(1L)), containsInAnyOrder("EXT_ID_1", "EXT_ID_2"));
    }

    /**
     * Tests that when the same source node appears in several rows with different identifiers,
     * the external identifiers of every row are kept rather than only those of the last row.
     */
    @Test
    public void testSourceNodeInSeveralRowsKeepsEveryRowsExternalIdentifiers() {
        IdentifierNode row1 = new TestIdentifierNode(1L, "TERM_1");
        IdentifierNode row2 = new TestIdentifierNode(1L, "TERM_2");

        Map<String, Set<String>> sourceToRefMap = new HashMap<>();
        sourceToRefMap.put("TERM_1", new HashSet<>(Collections.singletonList("EXT_ID_1")));
        sourceToRefMap.put("TERM_2", new HashSet<>(Collections.singletonList("EXT_ID_2")));

        Map<Long, List<? extends IdentifierNode>> result = ReferenceCreator.externalIdentifiersBySource(
            Arrays.asList(row1, row2), externalIdentifiersFrom(sourceToRefMap));

        assertThat(result.size(), is(1));
        assertThat(identifiers(result.get(1L)), containsInAnyOrder("EXT_ID_1", "EXT_ID_2"));
    }

    /**
     * Tests that writeCSV writes an external identifier shared by several source nodes to the identifiers CSV once,
     * and writes a relationship line for each source node that maps to it.
     */
    @Test
    public void writeCSVWritesASharedExternalIdentifierOnceAndARelationshipPerSource()
        throws IOException, URISyntaxException {

        // ReferenceCreator remembers written lines across instances, so this test's identifier is its own
        String sharedIdentifier = "SHARED_EXT_ID_" + UUID.randomUUID();
        Map<String, Set<String>> sourceToRefMap = new HashMap<>();
        sourceToRefMap.put("PROTEIN_1", new HashSet<>(Collections.singletonList(sharedIdentifier)));
        sourceToRefMap.put("PROTEIN_2", new HashSet<>(Collections.singletonList(sharedIdentifier)));
        sourceToRefMap.put("PROTEIN_3", new HashSet<>(Collections.singletonList(sharedIdentifier)));
        List<IdentifierNode> sourceNodes = Arrays.asList(
            new TestIdentifierNode(1L, "PROTEIN_1"),
            new TestIdentifierNode(2L, "PROTEIN_2"),
            new TestIdentifierNode(3L, "PROTEIN_3")
        );
        referenceCreator = new TestReferenceCreator(
            "TestResource", sourceToRefMap, sourceNodes, mockReferenceDatabase, tempDir);

        InstanceEdit runEdit = mock(InstanceEdit.class);
        when(runEdit.getDbId()).thenReturn(999L);
        try (MockedStatic<InstanceEdit> instanceEdit = mockStatic(InstanceEdit.class)) {
            instanceEdit.when(InstanceEdit::get).thenReturn(runEdit);

            referenceCreator.writeCSV();
        }

        long externalDbId = TestReferenceCreator.externalDbId(sharedIdentifier);
        List<String> identifierLines = Files.readAllLines(tempDir.resolve("TestResource_Identifiers.csv"));
        assertThat(identifierLines.size(), is(2));
        assertThat(identifierLines.get(1), startsWith(externalDbId + ","));
        assertThat(identifierLines.get(1), containsString("," + sharedIdentifier + ","));

        List<String> relationshipLines = Files.readAllLines(tempDir.resolve("TestResource_Relationships.csv"));
        assertThat(relationshipLines.subList(1, relationshipLines.size()), contains(
            "1," + externalDbId + ",100,999",
            "2," + externalDbId + ",100,999",
            "3," + externalDbId + ",100,999"
        ));
    }

    @Test
    public void anObjectWithSeveralDiseaseTermsGetsEachTermsMondo() {
        // One row per (object, DO term), as MondoReferenceCreator queries them.
        List<IdentifierNode> rows = Arrays.asList(
            new Event(1996341L, "DOID:162"),
            new Event(1996341L, "DOID:3068"),
            new Event(1996341L, "DOID:3187")
        );

        Map<Long, List<? extends IdentifierNode>> bySource =
            ReferenceCreator.externalIdentifiersBySource(rows, ReferenceCreatorTest::mondoFor);

        assertThat(identifiers(bySource.get(1996341L)), containsInAnyOrder("0004992", "0018177", "0002544"));
    }

    @Test
    public void aMondoReachedThroughTwoTermsIsListedOnce() {
        List<IdentifierNode> rows = Arrays.asList(
            new Event(42L, "DOID:162"),
            new Event(42L, "DOID:9999")
        );

        Map<Long, List<? extends IdentifierNode>> bySource =
            ReferenceCreator.externalIdentifiersBySource(rows, ReferenceCreatorTest::mondoFor);

        assertThat(identifiers(bySource.get(42L)), contains("0004992"));
    }

    @Test
    public void objectsAreKeptApart() {
        List<IdentifierNode> rows = Arrays.asList(
            new Event(1L, "DOID:162"),
            new Event(2L, "DOID:3187")
        );

        Map<Long, List<? extends IdentifierNode>> bySource =
            ReferenceCreator.externalIdentifiersBySource(rows, ReferenceCreatorTest::mondoFor);

        assertThat(identifiers(bySource.get(1L)), contains("0004992"));
        assertThat(identifiers(bySource.get(2L)), contains("0002544"));
    }

    private static List<? extends IdentifierNode> mondoFor(IdentifierNode source) {
        return DO_TO_MONDO.getOrDefault(source.getIdentifier(), Collections.emptyList()).stream()
            .map(mondo -> new Event(0L, mondo))
            .collect(Collectors.toList());
    }

    /** External identifiers for a source node from a source identifier to external identifiers map. */
    private static java.util.function.Function<IdentifierNode, List<? extends IdentifierNode>> externalIdentifiersFrom(
        Map<String, Set<String>> sourceToRefMap) {

        return sourceNode -> sourceToRefMap.getOrDefault(sourceNode.getIdentifier(), Collections.emptySet()).stream()
            .map(id -> new TestIdentifierNode(200L + id.hashCode() % 1000, id))
            .collect(Collectors.toList());
    }

    private static List<String> identifiers(List<? extends IdentifierNode> nodes) {
        return nodes.stream().map(IdentifierNode::getIdentifier).collect(Collectors.toList());
    }

    // Test implementation of ReferenceCreator for testing purposes
    private static class TestReferenceCreator extends ReferenceCreator {
        private List<IdentifierNode> testSourceNodes;
        private ReferenceDatabase testReferenceDatabase;
        private Path csvDirectory;

        public TestReferenceCreator(String resourceName,
                                   Map<String, Set<String>> sourceToRefMap,
                                   List<IdentifierNode> sourceNodes,
                                   ReferenceDatabase referenceDatabase,
                                   Path csvDirectory) throws IllegalArgumentException {
            super(resourceName, sourceToRefMap);
            this.testSourceNodes = sourceNodes;
            this.testReferenceDatabase = referenceDatabase;
            this.csvDirectory = csvDirectory;
        }

        static long externalDbId(String identifier) {
            return 200L + identifier.hashCode() % 1000;
        }

        @Override
        protected List<? extends IdentifierNode> fetchExternalIdentifiersForSourceIdentifierNode(IdentifierNode sourceNode) {
            Set<String> identifierValues = getIdentifierValues(sourceNode);
            return identifierValues.stream()
                .map(id -> new TestIdentifierNode(externalDbId(id), id))
                .collect(Collectors.toList());
        }

        @Override
        Path getReferenceCreatorCSVDirectory() {
            return csvDirectory;
        }

        @Override
        protected List<? extends IdentifierNode> getIdentifierNodes() {
            return testSourceNodes;
        }

        @Override
        public ReferenceDatabase getReferenceDatabase() {
            return testReferenceDatabase;
        }

        @Override
        public void readCSV() throws IOException, URISyntaxException {
            // No-op for testing
        }
    }

    // Test implementation of IdentifierNode
    private static class TestIdentifierNode extends IdentifierNode {
        public TestIdentifierNode(long dbId, String identifier) {
            super(dbId, identifier);
        }

        public TestIdentifierNode(String identifier) {
            super(identifier);
        }

        @Override
        public String getSchemaClass() {
            return "TestIdentifier";
        }

        @Override
        public Set<String> getLabels() {
            Set<String> labels = new LinkedHashSet<>();
            labels.add("DatabaseObject");
            labels.add("TestIdentifier");
            return labels;
        }
    }
}
