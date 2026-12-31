package org.reactome.resource.complexportal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.neo4j.driver.Record;
import org.neo4j.driver.Result;
import org.neo4j.driver.Session;
import org.neo4j.driver.Value;
import org.reactome.graphdb.ReactomeGraphDatabase;
import org.reactome.graphnodes.Complex;
import org.reactome.graphnodes.IdentifierNode;
import org.reactome.referencecreators.MockReferenceDatabaseParsing;
import org.reactome.resource.complexportalhuman.ComplexPortalHumanReferenceCreator;
import org.reactome.resource.complexportalsars.ComplexPortalSARSReferenceCreator;
import org.reactome.resource.complexportalsarscov2.ComplexPortalSARSCov2ReferenceCreator;

import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

@ExtendWith(MockReferenceDatabaseParsing.class)
public class ComplexPortalReferenceCreatorTest {
    private static final String COMPLEX_QUERY =
        "MATCH (c:Complex) RETURN c.dbId as dbId, c.stId as stableId";

    @Test
    public void humanCreatorUsesComplexNodesFromTheGraph() {
        assertGetsComplexNode(new ComplexPortalHumanReferenceCreator(Collections.emptyMap()));
    }

    @Test
    public void sarsCreatorUsesComplexNodesFromTheGraph() {
        assertGetsComplexNode(new ComplexPortalSARSReferenceCreator(Collections.emptyMap()));
    }

    @Test
    public void sarscov2CreatorUsesComplexNodesFromTheGraph() {
        assertGetsComplexNode(new ComplexPortalSARSCov2ReferenceCreator(Collections.emptyMap()));
    }

    private static void assertGetsComplexNode(ComplexPortalReferenceCreator creator) {
        Value dbId = mock(Value.class);
        when(dbId.asLong()).thenReturn(123L);
        Value stableId = mock(Value.class);
        when(stableId.asString()).thenReturn("R-HSA-123");
        Record record = mock(Record.class);
        when(record.get("dbId")).thenReturn(dbId);
        when(record.get("stableId")).thenReturn(stableId);
        Result result = mock(Result.class);
        when(result.stream()).thenReturn(Stream.of(record));
        Session session = mock(Session.class);
        when(session.run(COMPLEX_QUERY)).thenReturn(result);

        List<IdentifierNode> sourceNodes;
        try (MockedStatic<ReactomeGraphDatabase> graphDatabase = mockStatic(ReactomeGraphDatabase.class)) {
            graphDatabase.when(ReactomeGraphDatabase::getSession).thenReturn(session);

            sourceNodes = creator.getIdentifierNodes();
        }

        assertEquals(1, sourceNodes.size());
        assertTrue(sourceNodes.get(0) instanceof Complex);
        assertEquals(123L, sourceNodes.get(0).getDbId());
        assertEquals("R-HSA-123", sourceNodes.get(0).getIdentifier());
    }
}
