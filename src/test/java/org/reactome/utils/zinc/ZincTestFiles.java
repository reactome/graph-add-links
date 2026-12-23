package org.reactome.utils.zinc;

/**
 * Contents of files and pages ZINC15 serves, for tests.
 */
final class ZincTestFiles {

    private ZincTestFiles() {}

    /**
     * The start of orthologs.csv?count=all as ZINC15 served it (Internet Archive copy of 2024-07-07), with its
     * "\r\n" line endings and a quoted description containing commas.
     */
    static final String ORTHOLOGS_CSV =
        "name,description,uniprot,chembl,gene_name\r\n" +
        "MGA_HUMAN,Maltase-glucoamylase,O43451,CHEMBL2074,MGAM\r\n" +
        "ABCC9_HUMAN,Sulfonylurea receptor 2,O60706,CHEMBL1971,ABCC9\r\n" +
        "TRXR1_RAT,\"Thioredoxin reductase 1, cytoplasmic\",O89049,CHEMBL6035,TXNRD1\r\n";

    /** orthologs.txt:uniprot?count=all: one UniProt accession per line, no header. */
    static final String UNIPROT_LIST = "O43451\r\nO60706\r\nO89049\r\n";

    /** A per-ortholog substances listing (orthologs/5HT2C_HUMAN/substances/subsets/fda.csv). */
    static final String SUBSTANCES_CSV =
        "zinc_id,smiles\r\n" +
        "ZINC000000000509,CN1CCN2c3ncccc3Cc3ccccc3[C@@H]2C1\r\n";

    /** The body of ZINC15's redirect to its CAPTCHA page, as saved in place of orthologs.csv. */
    static final String CAPTCHA_REDIRECT_PAGE =
        "<!DOCTYPE HTML PUBLIC \"-//W3C//DTD HTML 3.2 Final//EN\">\n" +
        "<title>Redirecting...</title>\n" +
        "<h1>Redirecting...</h1>\n" +
        "<p>You should be redirected automatically to target URL: " +
        "<a href=\"/captcha/?next=http%3A%2F%2Fzinc15.docking.org%2Forthologs.csv%3Fcount%3Dall\">" +
        "/captcha/?next=http%3A%2F%2Fzinc15.docking.org%2Forthologs.csv%3Fcount%3Dall</a>.  If not click the link.";

    /** A CAPTCHA page itself, which only mentions /captcha/ far down. */
    static final String CAPTCHA_PAGE;
    static {
        StringBuilder page = new StringBuilder("<!DOCTYPE html>\n<html>\n<head><title>ZINC15</title></head>\n<body>\n");
        for (int i = 0; i < 130; i++) {
            page.append("<div></div>\n");
        }
        page.append("<form method=\"post\" action=\"/captcha/verify\"></form>\n</body>\n</html>\n");
        CAPTCHA_PAGE = page.toString();
    }
}
