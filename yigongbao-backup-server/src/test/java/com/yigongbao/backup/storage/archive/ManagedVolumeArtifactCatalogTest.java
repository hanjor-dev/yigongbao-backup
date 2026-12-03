package com.yigongbao.backup.storage.archive;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class ManagedVolumeArtifactCatalogTest {
    @Test void normalizesRelativeKeysAndRejectsEscapes() {
        assertThat(ManagedVolumeArtifactCatalog.normalizeStorageKey("orders\\1\\a.zip")).isEqualTo("orders/1/a.zip");
        assertThatThrownBy(() -> ManagedVolumeArtifactCatalog.normalizeStorageKey("../secret"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("非法");
        assertThatThrownBy(() -> ManagedVolumeArtifactCatalog.normalizeStorageKey("D:/secret"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("非法");
    }


    @Test void previewKeepsTheReasonWithoutExposingTheFrozenOrderPath() {
        var copies = org.mockito.Mockito.mock(com.yigongbao.backup.storage.location.ArtifactCopyMapper.class);
        var copy = new com.yigongbao.backup.storage.location.ArtifactCopyEntity();
        copy.setState("CORRUPTED");
        copy.setStorageKey("orders/20261202/REAL-42.zip");
        org.mockito.Mockito.when(copies.selectList(org.mockito.ArgumentMatchers.any())).thenReturn(java.util.List.of(copy));
        var catalog = new ManagedVolumeArtifactCatalog(copies, null, null, null, null);
        assertThatThrownBy(() -> catalog.preview(1L)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CORRUPTED").hasMessageNotContaining("REAL-42");
        assertThat(copy.getStorageKey()).isEqualTo("orders/20261202/REAL-42.zip");
    }

    @Test void normalizesHistoricalSupplementArtifactType() {
        assertThat(ManagedVolumeArtifactCatalog.normalizeArtifactType("SUPPLEMENT"))
                .isEqualTo("SUPPLEMENT_FILE");
        assertThat(ManagedVolumeArtifactCatalog.normalizeArtifactType("SUPPLEMENT_FILE"))
                .isEqualTo("SUPPLEMENT_FILE");
    }
}
