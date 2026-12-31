package org.reactome.graphnodes;

import org.mockito.MockedStatic;
import org.neo4j.driver.Record;
import org.neo4j.driver.Result;
import org.neo4j.driver.Session;
import org.neo4j.driver.Value;
import org.reactome.graphdb.ReactomeGraphDatabase;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/**
 * Helpers for the ReferenceTherapeutic and ReferenceMolecule source node lookup tests: a mocked graph database
 * session that answers every query with the given (dbId, identifier) rows, and access to the classes' static state.
 */
final class SourceNodeLookupTestSupport {
    private SourceNodeLookupTestSupport() {}

    /** A row of a source node query result. */
    static final class Row {
        final long dbId;
        final String identifier;

        Row(long dbId, String identifier) {
            this.dbId = dbId;
            this.identifier = identifier;
        }
    }

    static Row row(long dbId, String identifier) {
        return new Row(dbId, identifier);
    }

    /**
     * Mocks ReactomeGraphDatabase.getSession to return the given session; the caller closes the returned mock.
     */
    static MockedStatic<ReactomeGraphDatabase> mockSession(Session session) {
        MockedStatic<ReactomeGraphDatabase> mockedStatic = mockStatic(ReactomeGraphDatabase.class);
        mockedStatic.when(ReactomeGraphDatabase::getSession).thenReturn(session);
        return mockedStatic;
    }

    /**
     * A session holding the given rows, as the graph would: a query returns the rows whose identifier is in the
     * query's "IN [...]" list, or every row if the query has no such list.
     */
    static Session sessionReturning(Row... rows) {
        Session session = mock(Session.class);
        when(session.run(anyString())).thenAnswer(invocation -> resultOf(invocation.getArgument(0), rows));
        return session;
    }

    private static Result resultOf(String query, Row... rows) {
        Matcher inList = Pattern.compile("IN \\[([^\\]]*)\\]").matcher(query);
        Set<String> queriedIdentifiers = null;
        if (inList.find()) {
            queriedIdentifiers = new HashSet<>();
            for (String quotedIdentifier : inList.group(1).split(",")) {
                queriedIdentifiers.add(quotedIdentifier.trim().replace("\"", ""));
            }
        }

        List<Record> records = new ArrayList<>();
        for (Row row : rows) {
            if (queriedIdentifiers != null && !queriedIdentifiers.contains(row.identifier)) {
                continue;
            }
            Value dbId = mock(Value.class);
            when(dbId.asLong()).thenReturn(row.dbId);
            Value identifier = mock(Value.class);
            when(identifier.asString()).thenReturn(row.identifier);

            Record record = mock(Record.class);
            when(record.get("dbId")).thenReturn(dbId);
            when(record.get("identifier")).thenReturn(identifier);
            records.add(record);
        }
        Result result = mock(Result.class);
        when(result.stream()).thenAnswer(invocation -> records.stream());
        return result;
    }

    static void clearCache(Class<?> nodeClass, String cacheFieldName) throws ReflectiveOperationException {
        Object cache = staticField(nodeClass, cacheFieldName).get(null);
        if (cache instanceof Map) {
            ((Map<?, ?>) cache).clear();
        } else {
            ((Collection<?>) cache).clear();
        }
    }

    static void setStaticField(Class<?> nodeClass, String fieldName, Object value) throws ReflectiveOperationException {
        staticField(nodeClass, fieldName).set(null, value);
    }

    private static Field staticField(Class<?> nodeClass, String fieldName) throws NoSuchFieldException {
        Field field = nodeClass.getDeclaredField(fieldName);
        field.setAccessible(true);
        return field;
    }
}
