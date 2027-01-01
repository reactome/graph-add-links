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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.reactome.graphnodes.ReferenceTherapeutic.fetchReferenceTherapeuticForGuideToPharmacologyIdentifiers;
import static org.reactome.graphnodes.SourceNodeLookupTestSupport.*;

/**
 * Tests that the Guide to Pharmacology ReferenceTherapeutic lookup never runs an unfiltered query, and fails clearly
 * when two graph nodes share an identifier (issue #68).
 */
public class ReferenceTherapeuticTest {

    @BeforeEach
    @AfterEach
    public void clearReferenceTherapeuticCache() throws ReflectiveOperationException {
        clearCache(ReferenceTherapeutic.class, "referenceTherapeuticCache");
    }

    @Test
    public void noIdentifiersRunsNoQuery() {
        Session session = sessionReturning(row(1L, "100"));
        try (MockedStatic<ReactomeGraphDatabase> ignored = mockSession(session)) {
            Map<String, ReferenceTherapeutic> referenceTherapeutics =
                fetchReferenceTherapeuticForGuideToPharmacologyIdentifiers(Collections.emptySet());

            assertThat(referenceTherapeutics.entrySet(), is(empty()));
            verify(session, never()).run(anyString());
        }
    }

    @Test
    public void identifiersAllCachedRunsNoSecondQueryAndDoesNotFail() {
        Session session = sessionReturning(row(1L, "100"), row(2L, "200"));
        try (MockedStatic<ReactomeGraphDatabase> ignored = mockSession(session)) {
            fetchReferenceTherapeuticForGuideToPharmacologyIdentifiers(identifiers("100", "200"));

            Map<String, ReferenceTherapeutic> referenceTherapeutics =
                fetchReferenceTherapeuticForGuideToPharmacologyIdentifiers(identifiers("100"));

            verify(session, times(1)).run(anyString());
            assertThat(referenceTherapeutics.keySet(), containsInAnyOrder("100", "200"));
            assertThat(referenceTherapeutics.get("100").getDbId(), is(1L));
        }
    }

    @Test
    public void queryIsFilteredToTheIdentifiersNotYetCached() {
        Session session = sessionReturning(row(1L, "100"), row(3L, "300"));
        try (MockedStatic<ReactomeGraphDatabase> ignored = mockSession(session)) {
            fetchReferenceTherapeuticForGuideToPharmacologyIdentifiers(identifiers("100"));
            fetchReferenceTherapeuticForGuideToPharmacologyIdentifiers(identifiers("100", "300"));

            ArgumentCaptor<String> queries = ArgumentCaptor.forClass(String.class);
            verify(session, times(2)).run(queries.capture());
            assertThat(queries.getAllValues().get(0), containsString("rt.identifier IN [\"100\"]"));
            assertThat(queries.getAllValues().get(1), containsString("rt.identifier IN [\"300\"]"));
        }
    }

    @Test
    public void sameNodeReturnedTwiceIsKeptOnce() {
        Session session = sessionReturning(row(1L, "100"), row(1L, "100"));
        try (MockedStatic<ReactomeGraphDatabase> ignored = mockSession(session)) {
            Map<String, ReferenceTherapeutic> referenceTherapeutics =
                fetchReferenceTherapeuticForGuideToPharmacologyIdentifiers(identifiers("100"));

            assertThat(referenceTherapeutics.keySet(), contains("100"));
            assertThat(referenceTherapeutics.get("100").getDbId(), is(1L));
        }
    }

    @Test
    public void queryReturnsDistinctRows() {
        Session session = sessionReturning(row(1L, "100"));
        try (MockedStatic<ReactomeGraphDatabase> ignored = mockSession(session)) {
            fetchReferenceTherapeuticForGuideToPharmacologyIdentifiers(identifiers("100"));

            ArgumentCaptor<String> query = ArgumentCaptor.forClass(String.class);
            verify(session).run(query.capture());
            assertThat(query.getValue(), containsString("RETURN DISTINCT rt.dbId"));
        }
    }

    @Test
    public void twoNodesSharingAnIdentifierFailWithAClearMessage() {
        Session session = sessionReturning(row(1L, "100"), row(2L, "100"));
        try (MockedStatic<ReactomeGraphDatabase> ignored = mockSession(session)) {
            IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> fetchReferenceTherapeuticForGuideToPharmacologyIdentifiers(identifiers("100")));

            assertThat(exception.getMessage(), 
                containsString("ReferenceTherapeutics share the identifier 100: dbIds 1 and 2"));
        }
    }

    private static LinkedHashSet<String> identifiers(String... identifiers) {
        return new LinkedHashSet<>(Arrays.asList(identifiers));
    }
}
