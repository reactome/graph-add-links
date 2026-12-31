package org.reactome.resource.complexportalsarscov2;

import org.reactome.resource.complexportal.ComplexPortalReferenceCreator;

import java.util.Map;
import java.util.Set;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 11/19/2023
 */
public class ComplexPortalSARSCov2ReferenceCreator extends ComplexPortalReferenceCreator {

    public ComplexPortalSARSCov2ReferenceCreator(Map<String, Set<String>> sourceIdentifierToResourceIdentifiers) {
        super("ComplexPortalSARSCov2", sourceIdentifierToResourceIdentifiers);
    }
}
