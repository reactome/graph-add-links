package org.reactome.resource.pharosligands;

import org.json.JSONArray;
import org.json.JSONObject;
import org.reactome.DownloadInfo;
import org.reactome.retrievers.BasicFileRetriever;
import org.reactome.retrievers.Retriever;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/**
 * @author Joel Weiser (joel.weiser@oicr.on.ca)
 *         Created 12/19/2023
 */
public class PharosLigandsFileRetriever implements Retriever {
    //private static final String SKIP_AMOUNT_TOKEN = "##SKIPAMOUNT##";
    //private static final String TOP_AMOUNT_TOKEN = "##TOPAMOUNT##";

    private DownloadInfo downloadInfo;

    private BasicFileRetriever pharosLigandsBasicFileRetriever;

    public PharosLigandsFileRetriever() {
        this.downloadInfo = new DownloadInfo("PharosLigands");
        this.pharosLigandsBasicFileRetriever = new PharosLigandsBasicFileRetriever(
            getDownloadInfo().getDownloadables().get(0)
        );
    }

    @Override
    public void downloadFiles() throws IOException {
        this.pharosLigandsBasicFileRetriever.downloadFileIfNeeded();
    }

    @Override
    public DownloadInfo getDownloadInfo() {
        return this.downloadInfo;
    }

    public static class PharosLigandsBasicFileRetriever extends BasicFileRetriever {
        public PharosLigandsBasicFileRetriever(DownloadInfo.Downloadable downloadable) {
            super(downloadable);
        }

        @Override
        public void downloadFile() throws IOException {
            writeLocalFile(outputStream -> {
                // Closed (and so flushed) before the file is moved into place
                try (OutputStreamWriter localFileOutputStreamWriter = new OutputStreamWriter(outputStream)) {
                    writeLigandsData(localFileOutputStreamWriter);
                }
            });
        }

        private void writeLigandsData(OutputStreamWriter localFileOutputStreamWriter) throws IOException {
            int requestNumber = 0;
            int totalCount = 0;
            int retrievedCount = 0;
            while (true) {
                URL url = getDownloadable().getBaseRemoteURL();
                HttpURLConnection httpURLConnection = (HttpURLConnection) url.openConnection();
                httpURLConnection.setRequestMethod("POST");
                httpURLConnection.setRequestProperty("Content-Type", "application/json");
                httpURLConnection.setDoOutput(true);

                OutputStream outputStream = httpURLConnection.getOutputStream();
                outputStream.write(getGraphQLQuery(requestNumber).getBytes());
                outputStream.flush();

                if (httpURLConnection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                    throw new RuntimeException("GraphQL query failed: " + httpURLConnection.getResponseCode());
                }

                LigandsPage page = getLigandsPage(httpURLConnection.getInputStream());
                if (requestNumber == 0) {
                    totalCount = page.getTotalCount();
                } else if (page.getTotalCount() != totalCount) {
                    throw new RuntimeException(
                        "Pharos ligand count changed during download: expected " + totalCount +
                        ", got " + page.getTotalCount()
                    );
                }

                if (page.getRetrievedCount() == 0) {
                    break;
                }

                retrievedCount += page.getRetrievedCount();
                if (retrievedCount > totalCount) {
                    break;
                }

                for (String ligandDatum : page.getLigandsData()) {
                    localFileOutputStreamWriter.write(ligandDatum);
                }

                requestNumber += 1;
            }

            if (retrievedCount != totalCount) {
                throw new RuntimeException(
                    "Downloaded " + retrievedCount + " Pharos ligands but the API reported " + totalCount
                );
            }
        }

        private String getGraphQLQuery(int requestNumber) {
            final int queryBatchSize = 1000;
            final int skipAmount = queryBatchSize * requestNumber;

            return "{ \"query\": \"query {"
                + "  ligands(filter: {facets: [{facet:\\\"Data Source\\\" values:[\\\"Guide to Pharmacology\\\"]}]}){"
                + "    count"
                + "    ligands(top:" + queryBatchSize + " skip:" + skipAmount + "){"
                + "      ligid"
                + "      name"
                + "      isdrug"
                + "      synonyms {"
                + "        name"
                + "        value"
                + "      }"
                + "    }"
                + "  }"
                + "}\"}";
        }

        private LigandsPage getLigandsPage(InputStream httpURLConnectionInputStream) throws IOException {
            JSONObject jsonObject = new JSONObject(getJSONResponse(httpURLConnectionInputStream));
            JSONObject ligandsResult = (JSONObject) ((JSONObject) jsonObject.get("data")).get("ligands");
            JSONArray ligands = ligandsResult.getJSONArray("ligands");

            List<String> ligandsData = new ArrayList<>();
            for (int i = 0; i < ligands.length(); i++) {
                JSONObject ligand = ((JSONObject) ligands.get(i));
                boolean isDrug = ligand.getBoolean("isdrug");
                if (isDrug) {
                    String ligandId = ligand.getString("ligid");
                    String gtpIdentifier = getGTPIdentifierFromLigandSynonyms(ligand);

                    if (!gtpIdentifier.isEmpty() && !ligandId.isEmpty()) {
                        ligandsData.add(gtpIdentifier + "\t" + ligandId + "\n");
                    }
                }
            }
            return new LigandsPage(ligandsResult.getInt("count"), ligands.length(), ligandsData);
        }

        private static class LigandsPage {
            private final int totalCount;
            private final int retrievedCount;
            private final List<String> ligandsData;

            private LigandsPage(int totalCount, int retrievedCount, List<String> ligandsData) {
                this.totalCount = totalCount;
                this.retrievedCount = retrievedCount;
                this.ligandsData = ligandsData;
            }

            private int getTotalCount() {
                return totalCount;
            }

            private int getRetrievedCount() {
                return retrievedCount;
            }

            private List<String> getLigandsData() {
                return ligandsData;
            }
        }

        private String getJSONResponse(InputStream httpURLConnectionInputStream) throws IOException {
            BufferedReader reader = new BufferedReader(new InputStreamReader(httpURLConnectionInputStream));
            StringBuilder response = new StringBuilder();

            String line;
            while ((line = reader.readLine()) != null) {
                response.append(line);
            }
            return response.toString();
        }

        private String getGTPIdentifierFromLigandSynonyms(JSONObject ligand) {
            JSONArray synonyms = ligand.getJSONArray("synonyms");

            return toJSONObjectList(synonyms)
                .stream()
                .filter(synonym -> isGTPSynonym(synonym))
                .map(synonym -> getIdentifierValue(synonym))
                .findFirst()
                .orElse("");
        }

        private List<JSONObject> toJSONObjectList(JSONArray synonymsArray) {
            List<JSONObject> jsonObjectSynonyms = new ArrayList<>();
            for (int i = 0; i < synonymsArray.length(); i++) {
                jsonObjectSynonyms.add(synonymsArray.getJSONObject(i));
            }
            return jsonObjectSynonyms;
        }

        private boolean isGTPSynonym(JSONObject ligandSynonym) {
            return ligandSynonym.getString("name").equals("Guide to Pharmacology");
        }

        private String getIdentifierValue(JSONObject ligandSynonym) {
            return ligandSynonym.getString("value");
        }
    }
}
