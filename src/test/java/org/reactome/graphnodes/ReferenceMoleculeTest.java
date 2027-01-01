package org.reactome.graphnodes;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.neo4j.driver.Session;
import org.reactome.graphdb.ReactomeGraphDatabase;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.reactome.graphnodes.ReferenceMolecule.fetchReferenceMoleculesForChEBIIdentifiers;
import static org.reactome.graphnodes.SourceNodeLookupTestSupport.*;

/**
 * Tests that the ChEBI ReferenceMolecule lookup never runs an unfiltered query, recognises cached identifiers whether
 * or not they carry the "CHEBI:" prefix, and fails clearly when two graph nodes share an identifier (issue #68).
 */
public class ReferenceMoleculeTest {

    @BeforeEach
    public void resetReferenceMoleculeState() throws ReflectiveOperationException {
        clearCache(ReferenceMolecule.class, "referenceMoleculeCache");
        // Set so that creating a ReferenceMolecule does not query the graph for the ChEBI reference database
        setStaticField(ReferenceMolecule.class, "referenceDatabase", mock(ReferenceDatabase.class));
    }

    @AfterEach
    public void clearReferenceMoleculeState() throws ReflectiveOperationException {
        clearCache(ReferenceMolecule.class, "referenceMoleculeCache");
        setStaticField(ReferenceMolecule.class, "referenceDatabase", null);
    }

    @Test
    public void noIdentifiersRunsNoQuery() {
        Session session = sessionReturning(row(1L, "15377"));
        try (MockedStatic<ReactomeGraphDatabase> ignored = mockSession(session)) {
            Map<String, ReferenceMolecule> referenceMolecules =
                fetchReferenceMoleculesForChEBIIdentifiers(Collections.emptySet());

            assertThat(referenceMolecules.entrySet(), is(empty()));
            verify(session, never()).run(anyString());
        }
    }

    @Test
    public void identifiersAllCachedRunsNoSecondQueryAndDoesNotFail() {
        Session session = sessionReturning(row(1L, "15377"), row(2L, "16236"));
        try (MockedStatic<ReactomeGraphDatabase> ignored = mockSession(session)) {
            fetchReferenceMoleculesForChEBIIdentifiers(identifiers("15377", "16236"));

            Map<String, ReferenceMolecule> referenceMolecules =
                fetchReferenceMoleculesForChEBIIdentifiers(identifiers("15377"));

            verify(session, times(1)).run(anyString());
            assertThat(referenceMolecules.keySet(), containsInAnyOrder("15377", "16236"));
            assertThat(referenceMolecules.get("15377").getDbId(), is(1L));
        }
    }

    @Test
    public void prefixedIdentifierOfACachedMoleculeRunsNoSecondQuery() {
        Session session = sessionReturning(row(1L, "15377"));
        try (MockedStatic<ReactomeGraphDatabase> ignored = mockSession(session)) {
            fetchReferenceMoleculesForChEBIIdentifiers(identifiers("CHEBI:15377"));
            fetchReferenceMoleculesForChEBIIdentifiers(identifiers("CHEBI:15377"));

            ArgumentCaptor<String> queries = ArgumentCaptor.forClass(String.class);
            verify(session, times(1)).run(queries.capture());
            assertThat(queries.getValue(), containsString("rm.identifier IN [\"15377\"]"));
        }
    }

    @Test
    public void queryIsFilteredToTheIdentifiersNotYetCached() {
        Session session = sessionReturning(row(1L, "15377"), row(3L, "16236"));
        try (MockedStatic<ReactomeGraphDatabase> ignored = mockSession(session)) {
            fetchReferenceMoleculesForChEBIIdentifiers(identifiers("15377"));
            fetchReferenceMoleculesForChEBIIdentifiers(identifiers("15377", "CHEBI:16236"));

            ArgumentCaptor<String> queries = ArgumentCaptor.forClass(String.class);
            verify(session, times(2)).run(queries.capture());
            assertThat(queries.getAllValues().get(0), containsString("rm.identifier IN [\"15377\"]"));
            assertThat(queries.getAllValues().get(1), containsString("rm.identifier IN [\"16236\"]"));
        }
    }

    @Test
    public void sameNodeReturnedTwiceIsKeptOnce() {
        Session session = sessionReturning(row(1L, "15377"), row(1L, "15377"));
        try (MockedStatic<ReactomeGraphDatabase> ignored = mockSession(session)) {
            Map<String, ReferenceMolecule> referenceMolecules =
                fetchReferenceMoleculesForChEBIIdentifiers(identifiers("15377"));

            assertThat(referenceMolecules.keySet(), contains("15377"));
            assertThat(referenceMolecules.get("15377").getDbId(), is(1L));
        }
    }

    @Test
    public void queryReturnsDistinctRows() {
        Session session = sessionReturning(row(1L, "15377"));
        try (MockedStatic<ReactomeGraphDatabase> ignored = mockSession(session)) {
            fetchReferenceMoleculesForChEBIIdentifiers(identifiers("15377"));

            ArgumentCaptor<String> query = ArgumentCaptor.forClass(String.class);
            verify(session).run(query.capture());
            assertThat(query.getValue(), containsString("RETURN DISTINCT rm.dbId"));
        }
    }

    @Test
    public void twoNodesSharingAnIdentifierFailWithAClearMessage() {
        Session session = sessionReturning(row(1L, "15377"), row(2L, "15377"));
        try (MockedStatic<ReactomeGraphDatabase> ignored = mockSession(session)) {
            IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> fetchReferenceMoleculesForChEBIIdentifiers(identifiers("15377")));

            assertThat(exception.getMessage(), 
                containsString("ReferenceMolecules share the identifier 15377: dbIds 1 and 2"));
        }
    }

    private static LinkedHashSet<String> identifiers(String... identifiers) {
        return new LinkedHashSet<>(Arrays.asList(identifiers));
    }
}
