package org.reactome.graphnodes;

import org.reactome.graphdb.ReactomeGraphDatabase;

import java.util.*;
import java.util.stream.Collectors;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 12/6/2023
 */
public class ReferenceTherapeutic extends IdentifierNode {
    private static final Map<String, ReferenceTherapeutic> referenceTherapeuticCache = new LinkedHashMap<>();

    public static Map<String, ReferenceTherapeutic> fetchReferenceTherapeuticForGuideToPharmacologyIdentifiers(
        Set<String> guideToPharmacologyIdentifiers) {

        referenceTherapeuticCache.putAll(fetchNonCachedReferenceTherapeutics(guideToPharmacologyIdentifiers));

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

    private static Map<String, ReferenceTherapeutic> fetchNonCachedReferenceTherapeutics(
        Set<String> guideToPharmacologyIdentifiers) {

        Set<String> unfetchedReferenceTherapeuticIdentifiers = new LinkedHashSet<>();
        for (String guideToPharmacologyIdentifier : guideToPharmacologyIdentifiers) {
            if (!referenceTherapeuticCache.containsKey(guideToPharmacologyIdentifier)) {
                unfetchedReferenceTherapeuticIdentifiers.add(guideToPharmacologyIdentifier);
            }
        }

        return queryReferenceTherapeutics(unfetchedReferenceTherapeuticIdentifiers);
    }

    /**
     * Queries the ReferenceTherapeutics with the given identifiers. With no identifiers there is nothing to look up,
     * so no query is run: an unfiltered query would return every Guide to Pharmacology ReferenceTherapeutic.
     * The same node returned more than once (as the match through its referenceDatabase could) is kept once.
     *
     * @throws IllegalStateException if two different ReferenceTherapeutics in the graph share an identifier
     */
    private static Map<String, ReferenceTherapeutic> queryReferenceTherapeutics(
        Set<String> guideToPharmacologyIdentifiers) {

        if (guideToPharmacologyIdentifiers.isEmpty()) {
            return new LinkedHashMap<>();
        }

        return ReactomeGraphDatabase.getSession()
            .run(getReferenceTherapeuticDataQuery(guideToPharmacologyIdentifiers))
            .stream()
            .map(record -> {
                long dbId = record.get("dbId").asLong();
                String identifier = record.get("identifier").asString();

                return new ReferenceTherapeutic(dbId, identifier);
            })
            .collect(Collectors.toMap(
                ReferenceTherapeutic::getIdentifier,
                rt -> rt,
                (rt1, rt2) -> {
                    if (rt1.getDbId() == rt2.getDbId()) {
                        return rt1;
                    }
                    throw new IllegalStateException(String.format(
                        "Two Guide to Pharmacology ReferenceTherapeutics share the identifier %s: dbIds %d and %d",
                        rt1.getIdentifier(), rt1.getDbId(), rt2.getDbId()
                    ));
                },
                LinkedHashMap::new
            ));
    }

    private static String getReferenceTherapeuticDataQuery(Set<String> guideToPharmacologyIdentifiers) {
        return "MATCH (rt:ReferenceTherapeutic)-[:referenceDatabase]-(rd:ReferenceDatabase) " +
            "WHERE rd.displayName = 'Guide to Pharmacology - Ligands' " +
            getFilterStatementForGuideToPharmacologyIdentifiers(guideToPharmacologyIdentifiers) +
            " RETURN DISTINCT rt.dbId as dbId, rt.identifier as identifier";
    }

    private static String getFilterStatementForGuideToPharmacologyIdentifiers(
        Collection<String> guideToPharmacologyIdentifiers) {

        return String.format("AND rt.identifier IN %s", formatAsCypherList(guideToPharmacologyIdentifiers));
    }

    private static String formatAsCypherList(Collection<String> stringList) {
        return "[" + String.join(", ", stringList.stream().map(string -> "\"" + string + "\"").collect(Collectors.toList())) + "]";
    }
}
