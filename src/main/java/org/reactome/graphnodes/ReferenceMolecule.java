package org.reactome.graphnodes;

import org.neo4j.driver.Result;
import org.neo4j.driver.Value;
import org.reactome.graphdb.ReactomeGraphDatabase;

import java.util.*;
import java.util.stream.Collectors;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 12/6/2023
 */
public class ReferenceMolecule extends IdentifierNode {
    private static final String REFERENCE_DATABASE_NAME = "ChEBI";

    private static final String CHEBI_PREFIX = "CHEBI:";

    private static final Map<String, ReferenceMolecule> referenceMoleculeCache = new LinkedHashMap<>();
    private static ReferenceDatabase referenceDatabase;

    public static Map<String, ReferenceMolecule> fetchReferenceMoleculesForChEBIIdentifiers(
        Set<String> chebiIdentifiers) {

        referenceMoleculeCache.putAll(fetchNonCachedReferenceMolecules(chebiIdentifiers));

        return new LinkedHashMap<>(referenceMoleculeCache);
    }

    public ReferenceMolecule(long dbId, String identifier) {
        super(dbId, identifier);
        setReferenceDatabase(fetchReferenceDatabase());
    }

    @Override
    public String getSchemaClass() {
        return "ReferenceMolecule";
    }

    @Override
    public Set<String> getLabels() {
        Set<String> labels = new LinkedHashSet<>();
        labels.addAll(super.getLabels());
        labels.add(getSchemaClass());
        return labels;
    }

    private static ReferenceDatabase fetchReferenceDatabase() {
        if (referenceDatabase == null) {
            Result referenceDBMatchResult =
                ReactomeGraphDatabase.getSession().run(getReferenceDatabaseQuery());

            if (!referenceDBMatchResult.hasNext()) {
                throw new IllegalStateException("Can not find reference database with displayName of " + REFERENCE_DATABASE_NAME);
            }

            Value referenceDatabaseValue = referenceDBMatchResult.next().get("rd");
            List<String> names = referenceDatabaseValue.get("name").asList(Value::asString);
            String url = referenceDatabaseValue.get("url").asString();
            String accessURL = referenceDatabaseValue.get("accessUrl").asString();
            Value resourceIdentifierValue = referenceDatabaseValue.get("resourceIdentifier");
            String resourceIdentifier = !resourceIdentifierValue.isNull() ? resourceIdentifierValue.asString() : "";

            referenceDatabase = new ReferenceDatabase.ReferenceDatabaseBuilder(names, url, accessURL)
                .withResourceIdentifier(resourceIdentifier)
                .build();
        }
        return referenceDatabase;
    }

    /**
     * The graph stores ChEBI identifiers without the "CHEBI:" prefix, so the prefix is removed before the cache is
     * checked as well as before the query: otherwise a prefixed identifier would never be found in the cache.
     * This is for the lookup only: the nodes returned carry unprefixed identifiers, and ReferenceCreator matches them
     * to its mapping by those, so callers must key their mappings by unprefixed ChEBI identifiers.
     */
    private static Map<String, ReferenceMolecule> fetchNonCachedReferenceMolecules(Set<String> chebiIdentifiers) {
        Set<String> unfetchedReferenceMoleculeIdentifiers = new LinkedHashSet<>();
        for (String chebiIdentifier : chebiIdentifiers) {
            String chebiIdentifierWithoutPrefix = chebiIdentifier.replace(CHEBI_PREFIX, "");
            if (!referenceMoleculeCache.containsKey(chebiIdentifierWithoutPrefix)) {
                unfetchedReferenceMoleculeIdentifiers.add(chebiIdentifierWithoutPrefix);
            }
        }

        return queryReferenceMolecules(unfetchedReferenceMoleculeIdentifiers);
    }

    /**
     * Queries the ReferenceMolecules with the given (unprefixed) ChEBI identifiers. With no identifiers there is
     * nothing to look up, so no query is run: an unfiltered query would return every ReferenceMolecule.
     * The same node returned more than once is kept once.
     *
     * @throws IllegalStateException if two different ReferenceMolecules in the graph share an identifier
     */
    private static Map<String, ReferenceMolecule> queryReferenceMolecules(Set<String> chebiIdentifiers) {
        if (chebiIdentifiers.isEmpty()) {
            return new LinkedHashMap<>();
        }

        return ReactomeGraphDatabase.getSession()
            .run(getReferenceMoleculeDataQuery(chebiIdentifiers))
            .stream()
            .map(record -> {
                long dbId = record.get("dbId").asLong();
                String identifier = record.get("identifier").asString();

                return new ReferenceMolecule(dbId, identifier);
            })
            .collect(Collectors.toMap(
                ReferenceMolecule::getIdentifier,
                rm -> rm,
                (rm1, rm2) -> {
                    if (rm1.getDbId() == rm2.getDbId()) {
                        return rm1;
                    }
                    throw new IllegalStateException(String.format(
                        "Two ReferenceMolecules share the identifier %s: dbIds %d and %d",
                        rm1.getIdentifier(), rm1.getDbId(), rm2.getDbId()
                    ));
                },
                LinkedHashMap::new
            ));
    }

    private static String getReferenceMoleculeDataQuery(Set<String> chebiIdentifiers) {
        return "MATCH (rm:ReferenceMolecule) " +
            getFilterStatementForChEBIIdentifiers(chebiIdentifiers) +
            " RETURN DISTINCT rm.dbId as dbId, rm.identifier as identifier";
    }

    private static String getFilterStatementForChEBIIdentifiers(Collection<String> chebiIdentifiers) {
        return String.format("WHERE rm.identifier IN %s", formatAsCypherList(chebiIdentifiers));
    }

    private static String formatAsCypherList(Collection<String> stringList) {
        return "[" + String.join(", ", stringList.stream().map(string -> "\"" + string + "\"").collect(Collectors.toList())) + "]";
    }

    private static String getReferenceDatabaseQuery() {
        return "MATCH (rd:ReferenceDatabase) WHERE rd.displayName = '" + REFERENCE_DATABASE_NAME + "'RETURN rd";
    }
}
