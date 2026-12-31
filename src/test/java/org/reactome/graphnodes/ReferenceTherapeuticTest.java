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
class ReferenceTherapeuticTest {

    @BeforeEach
    void resetCache() throws Exception {
        clearCache();
    }

    @AfterEach
    void clearCache() throws Exception {
        Field field = ReferenceTherapeutic.class.getDeclaredField("referenceTherapeuticCache");
        field.setAccessible(true);
        Object cache = field.get(null);
        if (cache instanceof Map) {
            ((Map<?, ?>) cache).clear();
        } else {
            ((Set<?>) cache).clear();
        }
    }

    @Test
    void emptyIdentifiersReturnExistingCacheWithoutQuerying() {
        Session session = mock(Session.class);
        Result result = resultOf(record(1L, "GTPL1"));
        when(session.run(anyString())).thenReturn(result);

        try (MockedStatic<ReactomeGraphDatabase> database = mockStatic(ReactomeGraphDatabase.class)) {
            database.when(ReactomeGraphDatabase::getSession).thenReturn(session);
            ReferenceTherapeutic.fetchReferenceTherapeuticForGuideToPharmacologyIdentifiers(
                Collections.singleton("GTPL1")
            );

            Map<String, ReferenceTherapeutic> resultAfterEmptyRequest = ReferenceTherapeutic
                .fetchReferenceTherapeuticForGuideToPharmacologyIdentifiers(Collections.emptySet());

            assertEquals(Collections.singleton("GTPL1"), resultAfterEmptyRequest.keySet());
            verify(session, times(1)).run(anyString());
        }
    }

    @Test
    void fetchesOnlyMissingIdentifiersAndReturnsFullCache() {
        Session session = mock(Session.class);
        Result firstResult = resultOf(record(1L, "GTPL1"));
        Result secondResult = resultOf(record(2L, "GTPL2"));
        when(session.run(anyString())).thenAnswer(invocation -> {
            String query = invocation.getArgument(0);
            return query.contains("GTPL2") ? secondResult : firstResult;
        });

        try (MockedStatic<ReactomeGraphDatabase> database = mockStatic(ReactomeGraphDatabase.class)) {
            database.when(ReactomeGraphDatabase::getSession).thenReturn(session);
            ReferenceTherapeutic.fetchReferenceTherapeuticForGuideToPharmacologyIdentifiers(
                Collections.singleton("GTPL1")
            );
            Map<String, ReferenceTherapeutic> result = ReferenceTherapeutic
                .fetchReferenceTherapeuticForGuideToPharmacologyIdentifiers(
                    new HashSet<>(Arrays.asList("GTPL1", "GTPL2"))
                );

            ArgumentCaptor<String> queries = ArgumentCaptor.forClass(String.class);
            verify(session, times(2)).run(queries.capture());
            List<String> queryValues = queries.getAllValues();
            assertTrue(queryValues.get(0).contains("\"GTPL1\""));
            assertTrue(queryValues.get(1).contains("\"GTPL2\""));
            assertFalse(queryValues.get(1).contains("\"GTPL1\""));
            assertEquals(new HashSet<>(Arrays.asList("GTPL1", "GTPL2")), result.keySet());
        }
    }

    @Test
    void duplicateIdentifierWithDifferentDbIdsFailsWithoutCaching() {
        Session session = mock(Session.class);
        Result duplicateResult = resultOf(record(1L, "GTPL1"), record(2L, "GTPL1"));
        Result singleResult = resultOf(record(1L, "GTPL1"));
        when(session.run(anyString())).thenReturn(duplicateResult, singleResult);

        try (MockedStatic<ReactomeGraphDatabase> database = mockStatic(ReactomeGraphDatabase.class)) {
            database.when(ReactomeGraphDatabase::getSession).thenReturn(session);

            IllegalStateException exception = assertThrows(IllegalStateException.class, () ->
                ReferenceTherapeutic.fetchReferenceTherapeuticForGuideToPharmacologyIdentifiers(
                    Collections.singleton("GTPL1")
                )
            );
            assertEquals("Found more than one ReferenceTherapeutic with identifier GTPL1", exception.getMessage());

            Map<String, ReferenceTherapeutic> retry = ReferenceTherapeutic
                .fetchReferenceTherapeuticForGuideToPharmacologyIdentifiers(Collections.singleton("GTPL1"));
            assertEquals(1L, retry.get("GTPL1").getDbId());
            verify(session, times(2)).run(anyString());
        }
    }

    @Test
    void duplicateIdentifierWithSameDbIdIsAccepted() {
        Session session = mock(Session.class);
        Result result = resultOf(record(1L, "GTPL1"), record(1L, "GTPL1"));
        when(session.run(anyString())).thenReturn(result);

        try (MockedStatic<ReactomeGraphDatabase> database = mockStatic(ReactomeGraphDatabase.class)) {
            database.when(ReactomeGraphDatabase::getSession).thenReturn(session);

            Map<String, ReferenceTherapeutic> fetched = ReferenceTherapeutic
                .fetchReferenceTherapeuticForGuideToPharmacologyIdentifiers(Collections.singleton("GTPL1"));

            assertEquals(1, fetched.size());
            assertEquals(1L, fetched.get("GTPL1").getDbId());
        }
    }

    @Test
    void nullInputsAreRejectedBeforeQuerying() {
        Session session = mock(Session.class);
        Result result = resultOf(record(1L, "GTPL1"));
        when(session.run(anyString())).thenReturn(result);

        try (MockedStatic<ReactomeGraphDatabase> database = mockStatic(ReactomeGraphDatabase.class)) {
            database.when(ReactomeGraphDatabase::getSession).thenReturn(session);
            ReferenceTherapeutic.fetchReferenceTherapeuticForGuideToPharmacologyIdentifiers(
                Collections.singleton("GTPL1")
            );

            assertThrows(NullPointerException.class, () ->
                ReferenceTherapeutic.fetchReferenceTherapeuticForGuideToPharmacologyIdentifiers(null)
            );
            assertThrows(NullPointerException.class, () ->
                ReferenceTherapeutic.fetchReferenceTherapeuticForGuideToPharmacologyIdentifiers(
                    new HashSet<>(Arrays.asList("GTPL2", null))
                )
            );

            Map<String, ReferenceTherapeutic> cached = ReferenceTherapeutic
                .fetchReferenceTherapeuticForGuideToPharmacologyIdentifiers(Collections.emptySet());
            assertEquals(Collections.singleton("GTPL1"), cached.keySet());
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
                ReferenceTherapeutic.fetchReferenceTherapeuticForGuideToPharmacologyIdentifiers(
                    Collections.singleton("GTPL1")
                )
            );
            assertEquals("Found ReferenceTherapeutic with null identifier", exception.getMessage());
        }
    }

    @Test
    void partialDatabaseResponseCachesOnlyReturnedNodesAndRefetchesMissingOnes() {
        Session session = mock(Session.class);
        Result partialResult = resultOf(record(1L, "GTPL1"));
        Result missingResult = resultOf(record(2L, "GTPL2"));
        when(session.run(anyString())).thenReturn(partialResult, missingResult);

        try (MockedStatic<ReactomeGraphDatabase> database = mockStatic(ReactomeGraphDatabase.class)) {
            database.when(ReactomeGraphDatabase::getSession).thenReturn(session);

            Map<String, ReferenceTherapeutic> partial = ReferenceTherapeutic
                .fetchReferenceTherapeuticForGuideToPharmacologyIdentifiers(
                    new HashSet<>(Arrays.asList("GTPL1", "GTPL2"))
                );
            assertEquals(Collections.singleton("GTPL1"), partial.keySet());

            Map<String, ReferenceTherapeutic> complete = ReferenceTherapeutic
                .fetchReferenceTherapeuticForGuideToPharmacologyIdentifiers(
                    new HashSet<>(Arrays.asList("GTPL1", "GTPL2"))
                );
            assertEquals(new HashSet<>(Arrays.asList("GTPL1", "GTPL2")), complete.keySet());

            ArgumentCaptor<String> queries = ArgumentCaptor.forClass(String.class);
            verify(session, times(2)).run(queries.capture());
            assertTrue(queries.getAllValues().get(0).contains("GTPL1"));
            assertTrue(queries.getAllValues().get(0).contains("GTPL2"));
            assertTrue(queries.getAllValues().get(1).contains("GTPL2"));
            assertFalse(queries.getAllValues().get(1).contains("GTPL1"));
        }
    }

    @Test
    void failedBatchWithConflictingDuplicateDoesNotCacheOtherNodes() {
        Session session = mock(Session.class);
        Result conflictingResult = resultOf(
            record(1L, "GTPL1"), record(2L, "GTPL2"), record(3L, "GTPL2")
        );
        Result cleanResult = resultOf(record(1L, "GTPL1"), record(2L, "GTPL2"));
        when(session.run(anyString())).thenReturn(conflictingResult, cleanResult);

        try (MockedStatic<ReactomeGraphDatabase> database = mockStatic(ReactomeGraphDatabase.class)) {
            database.when(ReactomeGraphDatabase::getSession).thenReturn(session);

            assertThrows(IllegalStateException.class, () ->
                ReferenceTherapeutic.fetchReferenceTherapeuticForGuideToPharmacologyIdentifiers(
                    new HashSet<>(Arrays.asList("GTPL1", "GTPL2"))
                )
            );

            Map<String, ReferenceTherapeutic> retry = ReferenceTherapeutic
                .fetchReferenceTherapeuticForGuideToPharmacologyIdentifiers(
                    new HashSet<>(Arrays.asList("GTPL1", "GTPL2"))
                );
            assertEquals(new HashSet<>(Arrays.asList("GTPL1", "GTPL2")), retry.keySet());

            ArgumentCaptor<String> queries = ArgumentCaptor.forClass(String.class);
            verify(session, times(2)).run(queries.capture());
            assertTrue(queries.getAllValues().get(1).contains("GTPL1"));
            assertTrue(queries.getAllValues().get(1).contains("GTPL2"));
        }
    }

    @Test
    void concurrentRequestsForSameIdentifierQueryOnce() throws Exception {
        Session session = mock(Session.class);
        Result result = resultOf(record(1L, "GTPL1"));
        when(session.run(anyString())).thenReturn(result);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        Session previousSession = getGraphDatabaseSession();
        try {
            setGraphDatabaseSession(session);
            Future<Map<String, ReferenceTherapeutic>> first = executor.submit(() -> {
                start.await();
                return ReferenceTherapeutic.fetchReferenceTherapeuticForGuideToPharmacologyIdentifiers(
                    Collections.singleton("GTPL1")
                );
            });
            Future<Map<String, ReferenceTherapeutic>> second = executor.submit(() -> {
                start.await();
                return ReferenceTherapeutic.fetchReferenceTherapeuticForGuideToPharmacologyIdentifiers(
                    Collections.singleton("GTPL1")
                );
            });

            start.countDown();
            assertEquals(1L, first.get(10, TimeUnit.SECONDS).get("GTPL1").getDbId());
            assertEquals(1L, second.get(10, TimeUnit.SECONDS).get("GTPL1").getDbId());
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
}
