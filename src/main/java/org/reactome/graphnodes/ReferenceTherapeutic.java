package org.reactome.graphnodes;

import org.reactome.graphdb.ReactomeGraphDatabase;

import java.util.*;
import java.util.stream.Collectors;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 12/6/2023
 */
public class ReferenceTherapeutic extends IdentifierNode {
    private static Map<String, ReferenceTherapeutic> referenceTherapeuticCache = new LinkedHashMap<>();

    public static synchronized Map<String, ReferenceTherapeutic> fetchReferenceTherapeuticForGuideToPharmacologyIdentifiers(
        Set<String> guideToPharmacologyIdentifiers) {

        Set<String> unfetchedIdentifiers = getUnfetchedIdentifiers(guideToPharmacologyIdentifiers);
        if (!unfetchedIdentifiers.isEmpty()) {
            referenceTherapeuticCache.putAll(indexByIdentifier(queryReferenceTherapeutics(unfetchedIdentifiers)));
        }

        return new LinkedHashMap<>(referenceTherapeuticCache);
    }

    public ReferenceTherapeutic(long dbId, String identifier) {
        super(dbId, identifier);
    }

    @Override
    public String getSchemaClass() {
        return "ReferenceTherapeutic";
    }

    @Override
    public Set<String> getLabels() {
        Set<String> labels = new LinkedHashSet<>();
        labels.addAll(super.getLabels());
        labels.add(getSchemaClass());
        return labels;
    }

    private static Set<String> getUnfetchedIdentifiers(Set<String> guideToPharmacologyIdentifiers) {
        Objects.requireNonNull(guideToPharmacologyIdentifiers, "guideToPharmacologyIdentifiers must not be null");
        Set<String> unfetchedIdentifiers = new LinkedHashSet<>();
        for (String guideToPharmacologyIdentifier : guideToPharmacologyIdentifiers) {
            Objects.requireNonNull(guideToPharmacologyIdentifier, "guideToPharmacologyIdentifiers must not contain null");
            if (!referenceTherapeuticCache.containsKey(guideToPharmacologyIdentifier)) {
                unfetchedIdentifiers.add(guideToPharmacologyIdentifier);
            }
        }

        return unfetchedIdentifiers;
    }

    private static Map<String, ReferenceTherapeutic> indexByIdentifier(
        Set<ReferenceTherapeutic> referenceTherapeutics) {

        Map<String, ReferenceTherapeutic> byIdentifier = new LinkedHashMap<>();
        for (ReferenceTherapeutic referenceTherapeutic : referenceTherapeutics) {
            String identifier = referenceTherapeutic.getIdentifier();
            if (identifier == null) {
                throw new IllegalStateException("Found ReferenceTherapeutic with null identifier");
            }
            ReferenceTherapeutic previous = byIdentifier.get(identifier);
            if (previous == null) {
                byIdentifier.put(identifier, referenceTherapeutic);
            } else if (previous.getDbId() != referenceTherapeutic.getDbId()) {
                throw new IllegalStateException(
                    "Found more than one ReferenceTherapeutic with identifier " + identifier
                );
            }
        }
        return byIdentifier;
    }

    private static Set<ReferenceTherapeutic> queryReferenceTherapeutics(Set<String> guideToPharmacologyIdentifiers) {
        return ReactomeGraphDatabase.getSession()
            .run(getReferenceTherapeuticDataQuery(guideToPharmacologyIdentifiers))
            .stream()
            .map(record -> {
                long dbId = record.get("dbId").asLong();
                String identifier = record.get("identifier").asString();

                return new ReferenceTherapeutic(dbId, identifier);
            })
            //.peek(System.out::println)
            .collect(Collectors.toSet());

    }

    private static String getReferenceTherapeuticDataQuery(Set<String> guideToPharmacologyIdentifiers) {
        return "MATCH (rt:ReferenceTherapeutic)-[:referenceDatabase]-(rd:ReferenceDatabase) " +
            "WHERE rd.displayName = 'Guide to Pharmacology - Ligands' " +
            getFilterStatementForGuideToPharmacologyIdentifiers(guideToPharmacologyIdentifiers) +
            " RETURN rt.dbId as dbId, rt.identifier as identifier";
    }

    private static String getFilterStatementForGuideToPharmacologyIdentifiers(
        Collection<String> guideToPharmacologyIdentifiers) {

        final String noFilter = "";

        return guideToPharmacologyIdentifiers != null && !guideToPharmacologyIdentifiers.isEmpty() ?
            String.format("AND rt.identifier IN %s", formatAsCypherList(guideToPharmacologyIdentifiers)) :
            noFilter;
    }

    private static String formatAsCypherList(Collection<String> stringList) {
        return "[" + String.join(", ", stringList.stream().map(string -> "\"" + string + "\"").collect(Collectors.toList())) + "]";
    }
}
