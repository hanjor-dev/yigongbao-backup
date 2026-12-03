package com.yigongbao.backup.restore;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yigongbao.backup.config.RuntimeConfigService;
import com.yigongbao.backup.job.*;
import com.yigongbao.backup.order.OrderSnapshotEntity;
import com.yigongbao.backup.order.OrderSnapshotMapper;
import com.yigongbao.backup.storage.api.VolumeArtifactStore;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.mockito.Mockito.*;

class RestoreJobHandlerIdentityTest {
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "PUBLIC-7")
    void aggregateUploadUsesOriginalSnapshotIdentity(String visible, @TempDir Path dir) throws Exception {
        var zip = dir.resolve("order.zip");
        try (var out = new ZipOutputStream(Files.newOutputStream(zip))) {
            out.putNextEntry(new ZipEntry("a.txt"));
            out.write(42);
        }
        var snapshot = new OrderSnapshotEntity();
        snapshot.setId(4L);
        snapshot.setSourceOrderId(7L);
        snapshot.setOrderCode("ORIGINAL-7");
        snapshot.setPublicOrderCode(visible);
        var snapshots = mock(OrderSnapshotMapper.class);
        when(snapshots.selectBatchIds(List.of(4L))).thenReturn(List.of(snapshot));
        var frozen = new JobOrderEntity();
        frozen.setSnapshotId(4L);
        frozen.setSourceStorageVolumeId(8L);
        frozen.setSourceStorageKey("original/location.zip");
        var jobs = mock(PersistentJobService.class);
        when(jobs.listAllRestoreOrders(1L)).thenReturn(List.of(frozen));
        var store = mock(VolumeArtifactStore.class);
        when(store.resolve(8L, "original/location.zip")).thenReturn(zip);
        ObjectProvider<OnlineRestoreClient> clients = mock(ObjectProvider.class);
        var client = mock(OnlineRestoreClient.class);
        when(clients.getIfAvailable()).thenReturn(client);
        when(client.prepare("7")).thenReturn(new OnlineRestoreClient.Session("session", List.of("a.txt")));
        var handler = new RestoreJobHandler(snapshots, null, store, null, clients,
                new ObjectMapper(), jobs, mock(RuntimeConfigService.class), null);
        var job = new JobEntity();
        job.setId(1L);
        job.setConfigSnapshotJson("{\"orderSnapshotIds\":[4],\"conflictPolicy\":\"REJECT\"}");
        var context = mock(JobExecutionContext.class);

        handler.execute(context, job);

        verify(context).fileStarted(7L, "ORIGINAL-7", "RESTORE_UPLOAD", Files.size(zip));
        verify(context).fileSucceeded(7L, Files.size(zip));
        verify(client).commit(any());
    }
}
