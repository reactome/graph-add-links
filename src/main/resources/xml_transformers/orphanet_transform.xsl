<?xml version="1.0" encoding="UTF-8"?>
<xsl:stylesheet version="1.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform">
	<xsl:output method="text" indent="no" encoding="utf-8" media-type="text/plain" />
	<xsl:strip-space elements="*"/>

	<!-- Suppress text from all nodes not matched below. -->
	<xsl:template match="text()"/>

	<!-- Orphanet's genes file (en_product6.xml) lists each gene under every disorder it is associated with,
	     so the same gene appears many times; the file processor removes the duplicate rows. -->
	<xsl:template match="Gene[Smb]">
		<xsl:variable name="symbol" select="normalize-space(Smb)"/>
		<!-- Only interested in Reactome references that are UniProt accessions (skip Reactome stable ids). -->
		<xsl:for-each select="GeneExternalReferenceSourceAssociationList/GeneExternalReferenceSourceAssociation
			[ExternalReferenceSource/Source='Reactome'][not(starts-with(Reference, 'R-'))]">
			<!-- Columns: gene symbol (the Orphanet gene page identifier), Orphanet association id, UniProt id -->
			<xsl:value-of select="$symbol"/>
			<xsl:text>,</xsl:text>
			<xsl:value-of select="@id"/>
			<xsl:text>,</xsl:text>
			<xsl:value-of select="normalize-space(Reference)"/>
			<xsl:text>&#10;</xsl:text>
		</xsl:for-each>
	</xsl:template>
</xsl:stylesheet>
