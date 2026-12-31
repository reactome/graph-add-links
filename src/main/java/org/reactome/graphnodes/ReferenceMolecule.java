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

    private static Map<String, ReferenceMolecule> referenceMoleculeCache = new LinkedHashMap<>();
    private static ReferenceDatabase referenceDatabase;

    public static synchronized Map<String, ReferenceMolecule> fetchReferenceMoleculesForChEBIIdentifiers(
        Set<String> chebiIdentifiers) {

        Set<String> unfetchedIdentifiers = getUnfetchedIdentifiers(chebiIdentifiers);
        if (!unfetchedIdentifiers.isEmpty()) {
            referenceMoleculeCache.putAll(indexByIdentifier(queryReferenceMolecules(unfetchedIdentifiers)));
        }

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

    private static Set<String> getUnfetchedIdentifiers(Set<String> chebiIdentifiers) {
        Objects.requireNonNull(chebiIdentifiers, "chebiIdentifiers must not be null");
        Set<String> unfetchedIdentifiers = new LinkedHashSet<>();
        for (String chebiIdentifier : chebiIdentifiers) {
            Objects.requireNonNull(chebiIdentifier, "chebiIdentifiers must not contain null");
            if (!referenceMoleculeCache.containsKey(chebiIdentifier)) {
                unfetchedIdentifiers.add(chebiIdentifier);
            }
        }

        return unfetchedIdentifiers;
    }

    private static Map<String, ReferenceMolecule> indexByIdentifier(
        Set<ReferenceMolecule> referenceMolecules) {

        Map<String, ReferenceMolecule> byIdentifier = new LinkedHashMap<>();
        for (ReferenceMolecule referenceMolecule : referenceMolecules) {
            String identifier = referenceMolecule.getIdentifier();
            if (identifier == null) {
                throw new IllegalStateException("Found ReferenceMolecule with null identifier");
            }
            ReferenceMolecule previous = byIdentifier.get(identifier);
            if (previous == null) {
                byIdentifier.put(identifier, referenceMolecule);
            } else if (previous.getDbId() != referenceMolecule.getDbId()) {
                throw new IllegalStateException(
                    "Found more than one ReferenceMolecule with identifier " + identifier
                );
            }
        }
        return byIdentifier;
    }

    private static Set<ReferenceMolecule> queryReferenceMolecules(Set<String> chebiIdentifiers) {
        Set<String> chebiIdentifiersWithoutPrefix = chebiIdentifiers.stream()
            .map(chebiIdentifier -> chebiIdentifier.replace("CHEBI:",""))
            .collect(Collectors.toSet());


        return ReactomeGraphDatabase.getSession()
            .run(getReferenceMoleculeDataQuery(chebiIdentifiersWithoutPrefix))
            .stream()
            .map(record -> {
                long dbId = record.get("dbId").asLong();
                String identifier = record.get("identifier").asString();

                return new ReferenceMolecule(dbId, identifier);
            })
            .collect(Collectors.toSet());
    }

    private static String getReferenceMoleculeDataQuery(Set<String> chebiIdentifiers) {
        return "MATCH (rm:ReferenceMolecule) " +
            getFilterStatementForChEBIIdentifiers(chebiIdentifiers) +
            " RETURN rm.dbId as dbId, rm.identifier as identifier";
    }

    private static String getFilterStatementForChEBIIdentifiers(Collection<String> chebiIdentifiers) {
        final String noFilter = "";

        return chebiIdentifiers != null && !chebiIdentifiers.isEmpty() ?
            String.format("WHERE rm.identifier IN %s", formatAsCypherList(chebiIdentifiers)) :
            noFilter;
    }

    private static String formatAsCypherList(Collection<String> stringList) {
        return "[" + String.join(", ", stringList.stream().map(string -> "\"" + string + "\"").collect(Collectors.toList())) + "]";
    }

    private static String getReferenceDatabaseQuery() {
        return "MATCH (rd:ReferenceDatabase) WHERE rd.displayName = '" + REFERENCE_DATABASE_NAME + "'RETURN rd";
    }
}
