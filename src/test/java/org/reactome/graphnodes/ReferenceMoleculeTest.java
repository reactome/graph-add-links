package org.reactome.graphnodes;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.neo4j.driver.Record;
import org.neo4j.driver.Result;
import org.neo4j.driver.Session;
import org.neo4j.driver.Value;
import org.reactome.graphdb.ReactomeGraphDatabase;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ResourceLock("reactomeGraphDatabaseSession")
class ReferenceMoleculeTest {

    @BeforeEach
    void resetCache() throws Exception {
        clearCache();
        setStaticField("referenceDatabase", mock(ReferenceDatabase.class));
    }

    @AfterEach
    void clearCache() throws Exception {
        Field field = ReferenceMolecule.class.getDeclaredField("referenceMoleculeCache");
        field.setAccessible(true);
        Object cache = field.get(null);
        if (cache instanceof Map) {
            ((Map<?, ?>) cache).clear();
        } else {
            ((Set<?>) cache).clear();
        }
        setStaticField("referenceDatabase", null);
    }

    @Test
    void emptyIdentifiersReturnExistingCacheWithoutQuerying() {
        Session session = mock(Session.class);
        Result result = resultOf(record(1L, "12345"));
        when(session.run(anyString())).thenReturn(result);

        try (MockedStatic<ReactomeGraphDatabase> database = mockStatic(ReactomeGraphDatabase.class)) {
            database.when(ReactomeGraphDatabase::getSession).thenReturn(session);
            ReferenceMolecule.fetchReferenceMoleculesForChEBIIdentifiers(Collections.singleton("12345"));

            Map<String, ReferenceMolecule> resultAfterEmptyRequest =
                ReferenceMolecule.fetchReferenceMoleculesForChEBIIdentifiers(Collections.emptySet());

            assertEquals(Collections.singleton("12345"), resultAfterEmptyRequest.keySet());
            verify(session, times(1)).run(anyString());
        }
    }

    @Test
    void repeatedRequestForCachedIdentifierDoesNotQueryAgain() {
        Session session = mock(Session.class);
        Result result = resultOf(record(1L, "12345"));
        when(session.run(anyString())).thenReturn(result);

        try (MockedStatic<ReactomeGraphDatabase> database = mockStatic(ReactomeGraphDatabase.class)) {
            database.when(ReactomeGraphDatabase::getSession).thenReturn(session);
            ReferenceMolecule.fetchReferenceMoleculesForChEBIIdentifiers(Collections.singleton("12345"));
            ReferenceMolecule.fetchReferenceMoleculesForChEBIIdentifiers(Collections.singleton("12345"));

            verify(session, times(1)).run(anyString());
        }
    }

    @Test
    void fetchesOnlyMissingIdentifiersAndReturnsFullCache() {
        Session session = mock(Session.class);
        Result firstResult = resultOf(record(1L, "12345"));
        Result secondResult = resultOf(record(2L, "67890"));
        when(session.run(anyString())).thenAnswer(invocation -> {
            String query = invocation.getArgument(0);
            return query.contains("67890") ? secondResult : firstResult;
        });

        try (MockedStatic<ReactomeGraphDatabase> database = mockStatic(ReactomeGraphDatabase.class)) {
            database.when(ReactomeGraphDatabase::getSession).thenReturn(session);
            ReferenceMolecule.fetchReferenceMoleculesForChEBIIdentifiers(Collections.singleton("12345"));
            Map<String, ReferenceMolecule> result = ReferenceMolecule
                .fetchReferenceMoleculesForChEBIIdentifiers(new HashSet<>(Arrays.asList("12345", "67890")));

            ArgumentCaptor<String> queries = ArgumentCaptor.forClass(String.class);
            verify(session, times(2)).run(queries.capture());
            List<String> queryValues = queries.getAllValues();
            assertTrue(queryValues.get(0).contains("\"12345\""));
            assertTrue(queryValues.get(1).contains("\"67890\""));
            assertFalse(queryValues.get(1).contains("\"12345\""));
            assertEquals(new HashSet<>(Arrays.asList("12345", "67890")), result.keySet());
        }
    }

    @Test
    void duplicateIdentifierWithDifferentDbIdsFailsWithoutCaching() {
        Session session = mock(Session.class);
        Result duplicateResult = resultOf(record(1L, "12345"), record(2L, "12345"));
        Result singleResult = resultOf(record(1L, "12345"));
        when(session.run(anyString())).thenReturn(duplicateResult, singleResult);

        try (MockedStatic<ReactomeGraphDatabase> database = mockStatic(ReactomeGraphDatabase.class)) {
            database.when(ReactomeGraphDatabase::getSession).thenReturn(session);

            IllegalStateException exception = assertThrows(IllegalStateException.class, () ->
                ReferenceMolecule.fetchReferenceMoleculesForChEBIIdentifiers(Collections.singleton("12345"))
            );
            assertEquals("Found more than one ReferenceMolecule with identifier 12345", exception.getMessage());

            Map<String, ReferenceMolecule> retry = ReferenceMolecule
                .fetchReferenceMoleculesForChEBIIdentifiers(Collections.singleton("12345"));
            assertEquals(1L, retry.get("12345").getDbId());
            verify(session, times(2)).run(anyString());
        }
    }

    @Test
    void duplicateIdentifierWithSameDbIdIsAccepted() {
        Session session = mock(Session.class);
        Result result = resultOf(record(1L, "12345"), record(1L, "12345"));
        when(session.run(anyString())).thenReturn(result);

        try (MockedStatic<ReactomeGraphDatabase> database = mockStatic(ReactomeGraphDatabase.class)) {
            database.when(ReactomeGraphDatabase::getSession).thenReturn(session);

            Map<String, ReferenceMolecule> fetched = ReferenceMolecule
                .fetchReferenceMoleculesForChEBIIdentifiers(Collections.singleton("12345"));

            assertEquals(1, fetched.size());
            assertEquals(1L, fetched.get("12345").getDbId());
        }
    }

    @Test
    void nullInputsAreRejectedBeforeQuerying() {
        Session session = mock(Session.class);
        Result result = resultOf(record(1L, "12345"));
        when(session.run(anyString())).thenReturn(result);

        try (MockedStatic<ReactomeGraphDatabase> database = mockStatic(ReactomeGraphDatabase.class)) {
            database.when(ReactomeGraphDatabase::getSession).thenReturn(session);
            ReferenceMolecule.fetchReferenceMoleculesForChEBIIdentifiers(Collections.singleton("12345"));

            assertThrows(NullPointerException.class, () ->
                ReferenceMolecule.fetchReferenceMoleculesForChEBIIdentifiers(null)
            );
            assertThrows(NullPointerException.class, () ->
                ReferenceMolecule.fetchReferenceMoleculesForChEBIIdentifiers(
                    new HashSet<>(Arrays.asList("67890", null))
                )
            );

            Map<String, ReferenceMolecule> cached = ReferenceMolecule
                .fetchReferenceMoleculesForChEBIIdentifiers(Collections.emptySet());
            assertEquals(Collections.singleton("12345"), cached.keySet());
            verify(session, times(1)).run(anyString());
        }
    }

    @Test
    void nullResultIdentifierIsRejectedWithoutCaching() {
        Session session = mock(Session.class);
        Result result = resultOf(record(1L, null));
        when(session.run(anyString())).thenReturn(result);

        try (MockedStatic<ReactomeGraphDatabase> database = mockStatic(ReactomeGraphDatabase.class)) {
            database.when(ReactomeGraphDatabase::getSession).thenReturn(session);

            IllegalStateException exception = assertThrows(IllegalStateException.class, () ->
                ReferenceMolecule.fetchReferenceMoleculesForChEBIIdentifiers(Collections.singleton("12345"))
            );
            assertEquals("Found ReferenceMolecule with null identifier", exception.getMessage());
        }
    }

    @Test
    void partialDatabaseResponseCachesOnlyReturnedNodesAndRefetchesMissingOnes() {
        Session session = mock(Session.class);
        Result partialResult = resultOf(record(1L, "12345"));
        Result missingResult = resultOf(record(2L, "67890"));
        when(session.run(anyString())).thenReturn(partialResult, missingResult);

        try (MockedStatic<ReactomeGraphDatabase> database = mockStatic(ReactomeGraphDatabase.class)) {
            database.when(ReactomeGraphDatabase::getSession).thenReturn(session);

            Map<String, ReferenceMolecule> partial = ReferenceMolecule
                .fetchReferenceMoleculesForChEBIIdentifiers(new HashSet<>(Arrays.asList("12345", "67890")));
            assertEquals(Collections.singleton("12345"), partial.keySet());

            Map<String, ReferenceMolecule> complete = ReferenceMolecule
                .fetchReferenceMoleculesForChEBIIdentifiers(new HashSet<>(Arrays.asList("12345", "67890")));
            assertEquals(new HashSet<>(Arrays.asList("12345", "67890")), complete.keySet());

            ArgumentCaptor<String> queries = ArgumentCaptor.forClass(String.class);
            verify(session, times(2)).run(queries.capture());
            assertTrue(queries.getAllValues().get(0).contains("12345"));
            assertTrue(queries.getAllValues().get(0).contains("67890"));
            assertTrue(queries.getAllValues().get(1).contains("67890"));
            assertFalse(queries.getAllValues().get(1).contains("12345"));
        }
    }

    @Test
    void failedBatchWithConflictingDuplicateDoesNotCacheOtherNodes() {
        Session session = mock(Session.class);
        Result conflictingResult = resultOf(
            record(1L, "12345"), record(2L, "67890"), record(3L, "67890")
        );
        Result cleanResult = resultOf(record(1L, "12345"), record(2L, "67890"));
        when(session.run(anyString())).thenReturn(conflictingResult, cleanResult);

        try (MockedStatic<ReactomeGraphDatabase> database = mockStatic(ReactomeGraphDatabase.class)) {
            database.when(ReactomeGraphDatabase::getSession).thenReturn(session);

            assertThrows(IllegalStateException.class, () ->
                ReferenceMolecule.fetchReferenceMoleculesForChEBIIdentifiers(
                    new HashSet<>(Arrays.asList("12345", "67890"))
                )
            );

            Map<String, ReferenceMolecule> retry = ReferenceMolecule
                .fetchReferenceMoleculesForChEBIIdentifiers(new HashSet<>(Arrays.asList("12345", "67890")));
            assertEquals(new HashSet<>(Arrays.asList("12345", "67890")), retry.keySet());

            ArgumentCaptor<String> queries = ArgumentCaptor.forClass(String.class);
            verify(session, times(2)).run(queries.capture());
            assertTrue(queries.getAllValues().get(1).contains("12345"));
            assertTrue(queries.getAllValues().get(1).contains("67890"));
        }
    }

    @Test
    void concurrentRequestsForSameIdentifierQueryOnce() throws Exception {
        Session session = mock(Session.class);
        Result result = resultOf(record(1L, "12345"));
        when(session.run(anyString())).thenReturn(result);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        Session previousSession = getGraphDatabaseSession();
        try {
            setGraphDatabaseSession(session);
            Future<Map<String, ReferenceMolecule>> first = executor.submit(() -> {
                start.await();
                return ReferenceMolecule.fetchReferenceMoleculesForChEBIIdentifiers(Collections.singleton("12345"));
            });
            Future<Map<String, ReferenceMolecule>> second = executor.submit(() -> {
                start.await();
                return ReferenceMolecule.fetchReferenceMoleculesForChEBIIdentifiers(Collections.singleton("12345"));
            });

            start.countDown();
            assertEquals(1L, first.get(10, TimeUnit.SECONDS).get("12345").getDbId());
            assertEquals(1L, second.get(10, TimeUnit.SECONDS).get("12345").getDbId());
            verify(session, times(1)).run(anyString());
        } finally {
            setGraphDatabaseSession(previousSession);
            executor.shutdownNow();
        }
    }

    private static Session getGraphDatabaseSession() throws Exception {
        Field field = ReactomeGraphDatabase.class.getDeclaredField("session");
        field.setAccessible(true);
        return (Session) field.get(null);
    }

    private static void setGraphDatabaseSession(Session session) throws Exception {
        Field field = ReactomeGraphDatabase.class.getDeclaredField("session");
        field.setAccessible(true);
        field.set(null, session);
    }

    private static Result resultOf(Record... records) {
        Result result = mock(Result.class);
        when(result.stream()).thenAnswer(invocation -> Stream.of(records));
        return result;
    }

    private static Record record(long dbId, String identifier) {
        Value dbIdValue = mock(Value.class);
        when(dbIdValue.asLong()).thenReturn(dbId);
        Value identifierValue = mock(Value.class);
        when(identifierValue.asString()).thenReturn(identifier);

        Record record = mock(Record.class);
        when(record.get("dbId")).thenReturn(dbIdValue);
        when(record.get("identifier")).thenReturn(identifierValue);
        return record;
    }

    private static void setStaticField(String name, Object value) throws Exception {
        Field field = ReferenceMolecule.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(null, value);
    }
}
