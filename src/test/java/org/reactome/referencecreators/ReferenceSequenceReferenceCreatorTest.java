package org.reactome.referencecreators;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.reactome.graphdb.MockGraphDatabaseSession;
import org.reactome.graphnodes.ReferenceDNASequence;
import org.reactome.graphnodes.ReferenceDatabase;
import org.reactome.graphnodes.ReferenceRNASequence;
import org.reactome.graphnodes.ReferenceSequence;
import org.reactome.graphnodes.ReferenceSequence.ReferenceSequenceType;

import java.util.*;
import java.util.stream.Collectors;

import static org.hamcrest.CoreMatchers.*;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.mockito.Mockito.mock;

/**
 * Tests that ReferenceSequenceReferenceCreator makes one ReferenceSequence per identifier and reference database,
 * of the creator's type and with the source's gene names, so a sequence shared by several sources is written once.
 */
@ExtendWith({MockReferenceDatabaseParsing.class, MockGraphDatabaseSession.class})
public class ReferenceSequenceReferenceCreatorTest {

    @Test
    public void dnaCreatorMakesADnaSequenceWithTheSourcesGeneNames() {
        ReferenceSequence source = source("SOURCE_1", "GENE1", "GENE2");
        ReferenceSequenceReferenceCreator creator =
            creator("TestResource", ReferenceSequenceType.DNA, mapping("SOURCE_1", "RS_ID_1"));

        List<ReferenceSequence> sequences = creator.fetchExternalIdentifiersForSourceIdentifierNode(source);

        assertThat(sequences.size(), is(1));
        assertThat(sequences.get(0), instanceOf(ReferenceDNASequence.class));
        assertThat(sequences.get(0).getIdentifier(), is("RS_ID_1"));
        assertThat(sequences.get(0).getGeneNames(), is(Arrays.asList("GENE1", "GENE2")));
    }

    @Test
    public void rnaCreatorMakesAnRnaSequence() {
        ReferenceSequenceReferenceCreator creator =
            creator("TestResource", ReferenceSequenceType.RNA, mapping("SOURCE_1", "RS_ID_1"));

        List<ReferenceSequence> sequences =
            creator.fetchExternalIdentifiersForSourceIdentifierNode(source("SOURCE_1", "GENE1"));

        assertThat(sequences.size(), is(1));
        assertThat(sequences.get(0), instanceOf(ReferenceRNASequence.class));
    }

    @Test
    public void sourcesSharingAnIdentifierGetTheSameSequence() {
        Map<String, Set<String>> sourceToReference = mapping("SOURCE_1", "SHARED_RS_ID");
        sourceToReference.putAll(mapping("SOURCE_2", "SHARED_RS_ID"));
        ReferenceSequenceReferenceCreator creator =
            creator("TestResource", ReferenceSequenceType.DNA, sourceToReference);

        ReferenceSequence fromSource1 =
            creator.fetchExternalIdentifiersForSourceIdentifierNode(source("SOURCE_1", "GENE1")).get(0);
        ReferenceSequence fromSource2 =
            creator.fetchExternalIdentifiersForSourceIdentifierNode(source("SOURCE_2", "GENE1")).get(0);

        assertThat(fromSource1, is(sameInstance(fromSource2)));
    }

    @Test
    public void differentIdentifiersGetDifferentSequences() {
        Map<String, Set<String>> sourceToReference = new HashMap<>();
        sourceToReference.put("SOURCE_1", new HashSet<>(Arrays.asList("RS_ID_1", "RS_ID_2")));
        ReferenceSequenceReferenceCreator creator =
            creator("TestResource", ReferenceSequenceType.DNA, sourceToReference);

        List<ReferenceSequence> sequences =
            creator.fetchExternalIdentifiersForSourceIdentifierNode(source("SOURCE_1", "GENE1"));

        assertThat(sequences.stream().map(ReferenceSequence::getIdentifier).collect(Collectors.toList()),
            containsInAnyOrder("RS_ID_1", "RS_ID_2"));
        assertThat(sequences.get(0), is(not(sameInstance(sequences.get(1)))));
    }

    @Test
    public void theSameIdentifierInTwoReferenceDatabasesGetsTwoSequences() {
        ReferenceSequenceReferenceCreator creator1 =
            creator("TestResource1", ReferenceSequenceType.DNA, mapping("SOURCE_1", "RS_ID_1"));
        ReferenceSequenceReferenceCreator creator2 =
            creator("TestResource2", ReferenceSequenceType.DNA, mapping("SOURCE_1", "RS_ID_1"));

        ReferenceSequence fromDatabase1 =
            creator1.fetchExternalIdentifiersForSourceIdentifierNode(source("SOURCE_1", "GENE1")).get(0);
        ReferenceSequence fromDatabase2 =
            creator2.fetchExternalIdentifiersForSourceIdentifierNode(source("SOURCE_1", "GENE1")).get(0);

        assertThat(fromDatabase1, is(not(sameInstance(fromDatabase2))));
        assertThat(fromDatabase1.getReferenceDatabase(), is(sameInstance(creator1.getReferenceDatabase())));
        assertThat(fromDatabase2.getReferenceDatabase(), is(sameInstance(creator2.getReferenceDatabase())));
    }

    private static ReferenceSequenceReferenceCreator creator(
        String resourceName, ReferenceSequenceType type, Map<String, Set<String>> sourceToReference) {

        return new ReferenceSequenceReferenceCreator(resourceName, sourceToReference, type);
    }

    private static Map<String, Set<String>> mapping(String sourceIdentifier, String referenceIdentifier) {
        Map<String, Set<String>> sourceToReference = new HashMap<>();
        sourceToReference.put(sourceIdentifier, new HashSet<>(Collections.singletonList(referenceIdentifier)));
        return sourceToReference;
    }

    /** A source sequence with gene names; the creator takes the names from it. */
    private static ReferenceSequence source(String identifier, String... geneNames) {
        return new ReferenceDNASequence(identifier, mock(ReferenceDatabase.class), Arrays.asList(geneNames));
    }
}
