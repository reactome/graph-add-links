package org.reactome.resource.complexportal;

import org.reactome.graphdb.ReactomeGraphDatabase;
import org.reactome.graphnodes.Complex;
import org.reactome.graphnodes.IdentifierNode;
import org.reactome.referencecreators.DatabaseIdentifierReferenceCreator;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Base for the ComplexPortal reference creators. Each uses the same Reactome Complex source nodes and maps them to
 * ComplexPortal identifiers from its own resource file.
 */
public abstract class ComplexPortalReferenceCreator extends DatabaseIdentifierReferenceCreator {
    private List<IdentifierNode> complexes;

    protected ComplexPortalReferenceCreator(
        String resourceName, Map<String, Set<String>> sourceIdentifierToResourceIdentifiers) {

        super(resourceName, sourceIdentifierToResourceIdentifiers);
    }

    @Override
    protected List<IdentifierNode> getIdentifierNodes() {
        if (this.complexes == null) {
            this.complexes = queryComplexes();
        }
        return this.complexes;
    }

    private List<IdentifierNode> queryComplexes() {
        return ReactomeGraphDatabase.getSession()
            .run("MATCH (c:Complex) RETURN c.dbId as dbId, c.stId as stableId")
            .stream()
            .map(record -> {
                long dbId = record.get("dbId").asLong();
                String stableId = record.get("stableId").asString();

                return new Complex(dbId, stableId);
            })
            .collect(Collectors.toList());
    }
}
