package com.yigongbao.backup.order;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yigongbao.backup.audit.AuditLogService;
import com.yigongbao.backup.job.JobEntity;
import com.yigongbao.backup.job.PersistentJobCoordinator;
import com.yigongbao.backup.storage.api.VolumeArtifactStore;
import com.yigongbao.backup.storage.lease.StorageVolumeReadLeaseService;
import com.yigongbao.backup.storage.location.ArtifactReplicaResolver.ReadableArtifactReplica;
import com.yigongbao.backup.storage.volume.ActiveVolumeSelectionService;
import com.yigongbao.backup.storage.volume.StorageVolumeEntity;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.InputStreamResource;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class SupplementControllerLegacyNameTest {
    private static final String ORIGINAL_NAME = "REAL-7.stl";
    private static final String KEY = "supplements/PUBLIC-7/REAL-7.stl";
    private final SupplementService supplements = mock(SupplementService.class);
    private final OrderSnapshotMapper snapshots = mock(OrderSnapshotMapper.class);
    private final VolumeArtifactStore store = mock(VolumeArtifactStore.class);
    private final ActiveVolumeSelectionService volumes = mock(ActiveVolumeSelectionService.class);
    private final PersistentJobCoordinator jobs = mock(PersistentJobCoordinator.class);
    private final StorageVolumeReadLeaseService leases = mock(StorageVolumeReadLeaseService.class);
    private final SupplementStagingService staging = mock(SupplementStagingService.class);
    private final ObjectMapper json = new ObjectMapper();
    private final SupplementController controller = new SupplementController(supplements, snapshots, store,
            volumes, jobs, null, json, leases, staging, mock(AuditLogService.class));

    @BeforeEach
    void legacySnapshotUsesPublicColumnAsLocator() {
        var snapshot = new OrderSnapshotEntity();
        snapshot.setId(42L);
        snapshot.setOrderCode("PUBLIC-7");
        snapshot.setOrderRawJson("{\"orderCode\":\"REAL-7\",\"publicOrderCode\":\"PUBLIC-7\"}");
        when(snapshots.selectById(42L)).thenReturn(snapshot);
    }

    @Test
    void listProjectsFilenameAndKeyAfterLookupByStoredCode() throws Exception {
        when(supplements.listForSnapshot(42L, "PUBLIC-7")).thenReturn(List.of(
                new SupplementService.SupplementInfo("id", ORIGINAL_NAME, 1, 8L, KEY, null, null, null, true, null)));
        try (var auth = mockStatic(StpUtil.class)) {
            var file = controller.list("42").data().getFirst();
            assertThat(file.fileName()).isEqualTo("PUBLIC-7.stl");
            assertThat(file.storageKey()).isEqualTo("supplements/PUBLIC-7/PUBLIC-7.stl");
        }
    }

    @Test
    void uploadProjectsResponseAndPreservesOriginalTaskPayload(@TempDir Path dir) throws Exception {
        var file = new MockMultipartFile("file", ORIGINAL_NAME, "application/octet-stream", new byte[]{42});
        when(supplements.validateUpload(ORIGINAL_NAME, 1)).thenReturn(ORIGINAL_NAME);
        var volume = new StorageVolumeEntity();
        volume.setId(8L);
        when(volumes.selectActiveForNewBackup(1)).thenReturn(volume);
        when(staging.create()).thenReturn(dir.resolve("stage"));
        when(jobs.create(eq("SUPPLEMENT_UPLOAD"), anyString(), eq(0L), anyString(), eq(8L)))
                .thenAnswer(call -> {
                    String config = call.getArgument(3);
                    var payload = json.readValue(config, SupplementUploadJobHandler.Payload.class);
                    assertThat(payload.orderCode()).isEqualTo("PUBLIC-7");
                    assertThat(payload.fileName()).isEqualTo(ORIGINAL_NAME);
                    var job = new JobEntity();
                    job.setConfigSnapshotJson(config);
                    return job;
                });
        try (var auth = mockStatic(StpUtil.class)) {
            assertThat(controller.upload("42", file).data().fileName()).isEqualTo("PUBLIC-7.stl");
        }
    }

    @Test
    void downloadUsesOriginalReplicaAndProjectsContentDisposition(@TempDir Path dir) throws Exception {
        var file = new BkSupplementFileEntity();
        file.setId(28L);
        file.setOriginalFilename(ORIGINAL_NAME);
        file.setSha256("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855");
        when(supplements.requireForSnapshot(42L, "id")).thenReturn(file);
        var lease = mock(StorageVolumeReadLeaseService.LeasedArtifact.class);
        when(leases.acquire(eq("SUPPLEMENT_FILE"), eq(28L), eq("DOWNLOAD"), anyString(), any())).thenReturn(lease);
        when(lease.replica()).thenReturn(new ReadableArtifactReplica(1L, "SUPPLEMENT_FILE", 28L, 8L, KEY, file.getSha256(), "HOT"));
        when(store.resolve(8L, KEY)).thenReturn(Files.createFile(dir.resolve("original.stl")));
        when(leases.wrap(any(), eq(lease))).thenAnswer(call -> call.getArgument(0));
        try (var auth = mockStatic(StpUtil.class)) {
            var response = controller.download("42", "id", mock(HttpServletRequest.class));
            try (var stream = ((InputStreamResource) response.getBody()).getInputStream()) {
                assertThat(stream.readAllBytes()).isEmpty();
                assertThat(response.getHeaders().getContentDisposition().getFilename()).isEqualTo("PUBLIC-7.stl");
            }
        }
    }
}
