package org.reactome.retrievers;

import org.junit.jupiter.api.Test;
import org.reactome.DownloadInfo;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class GuideToPharmacologyFileRetrieverTest {

    @Test
    public void ligandsDownloadUsesFileQueryParameter() throws IOException {
        DownloadInfo.Downloadable downloadable = new DownloadInfo("GTPLigands").getDownloadables().get(0);

        assertEquals(
            "https://www.guidetopharmacology.org/gtopdb-downloads?file=ligand_id_mapping.csv",
            new GuideToPharmacologyFileRetriever(downloadable).getResourceFileRemoteURL().toString()
        );
    }

    @Test
    public void targetsDownloadUsesFileQueryParameter() throws IOException {
        DownloadInfo.Downloadable downloadable = new DownloadInfo("GTPTargets").getDownloadables().get(0);

        assertEquals(
            "https://www.guidetopharmacology.org/gtopdb-downloads?file=targets_and_families.csv",
            new GuideToPharmacologyFileRetriever(downloadable).getResourceFileRemoteURL().toString()
        );
    }

    @Test
    public void onlyPharmacoDBGuideToPharmacologyDownloadIsDetected() {
        List<DownloadInfo.Downloadable> downloadables = new DownloadInfo("PharmacoDB").getDownloadables();

        assertTrue(GuideToPharmacologyFileRetriever.isGuideToPharmacologyDownload(downloadables.get(0)));
        assertFalse(GuideToPharmacologyFileRetriever.isGuideToPharmacologyDownload(downloadables.get(1)));
    }
}
