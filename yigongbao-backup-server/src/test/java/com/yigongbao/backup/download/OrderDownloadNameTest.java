package com.yigongbao.backup.download;

import cn.dev33.satoken.stp.StpUtil;
import com.yigongbao.backup.audit.AuditLogService;
import com.yigongbao.backup.order.*;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import static org.mockito.Mockito.*;

class OrderDownloadNameTest {
    @Test void issuesNamesFromSnapshotWithoutChangingTheReferencedArtifacts() throws Exception {
        var snapshots = mock(OrderSnapshotMapper.class);
        var packages = mock(OrderPackageMapper.class);
        var supplements = mock(SupplementService.class);
        var tickets = mock(DownloadTicketService.class);
        var controller = new DownloadTicketController(tickets, snapshots, packages, supplements,
                null, null, mock(AuditLogService.class));
        var request = mock(HttpServletRequest.class);
        var snapshot = new OrderSnapshotEntity();
        snapshot.setOrderCode("REAL-42");
        snapshot.setDisplayJson("{\"publicOrderCode\":\"PUBLIC9\"}");
        when(snapshots.selectById(42L)).thenReturn(snapshot);
        var pkg = new OrderPackageEntity();
        pkg.setId(27L);
        when(packages.selectOne(any())).thenReturn(pkg);
        var file = new BkSupplementFileEntity();
        file.setId(28L);
        file.setOriginalFilename("模型-REAL-42.stl");
        when(supplements.requireForSnapshot(42L, "file")).thenReturn(file);
        when(tickets.issue(anyLong(), anyString(), anyString(), anyLong(), anyString()))
                .thenReturn(new DownloadTicketService.IssuedTicket("ticket", LocalDateTime.now().plusMinutes(1)));
        try (var auth = mockStatic(StpUtil.class)) {
            auth.when(StpUtil::getLoginIdAsLong).thenReturn(3L);
            controller.issueOrder(42L, request);
            controller.issueSupplement(42L, "file", request);
        }
        verify(tickets).issue(3L, "USER", "ORDER_PACKAGE", 27L, "PUBLIC9.zip");
        verify(tickets).issue(3L, "USER", "SUPPLEMENT_FILE", 28L, "模型-PUBLIC9.stl");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"ORDER_PACKAGE,PUBLIC9.zip", "SUPPLEMENT_FILE,模型-PUBLIC9.stl"})
    void oldTicketsServeOriginalBytesWithCurrentDisplayName(String type, String filename,
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
        var snapshots = mock(OrderSnapshotMapper.class);
        var packages = mock(OrderPackageMapper.class);
        var supplements = mock(SupplementService.class);
        var tickets = mock(DownloadTicketService.class);
        var leases = mock(com.yigongbao.backup.storage.lease.StorageVolumeReadLeaseService.class);
        var store = mock(com.yigongbao.backup.storage.api.VolumeArtifactStore.class);
        var controller = new DownloadTicketController(tickets, snapshots, packages, supplements,
                leases, store, mock(AuditLogService.class));
        var ticket = new DownloadTicketEntity();
        ticket.setId(13L);
        ticket.setArtifactId(27L);
        ticket.setActorUserId(3L);
        ticket.setArtifactType(type);
        ticket.setDownloadName(filename.replace("PUBLIC9", "REAL-42"));
        when(tickets.consume("old")).thenReturn(ticket);
        var lease = mock(com.yigongbao.backup.storage.lease.StorageVolumeReadLeaseService.LeasedArtifact.class);
        when(leases.acquire(eq(type), eq(27L), eq("DOWNLOAD"), eq("ticket:13"), any())).thenReturn(lease);
        when(leases.wrap(any(), eq(lease))).thenAnswer(inv -> inv.getArgument(0));
        var file = java.nio.file.Files.writeString(directory.resolve("REAL-42"), "original-bytes");
        var digest = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(java.nio.file.Files.readAllBytes(file)));
        when(lease.replica()).thenReturn(new com.yigongbao.backup.storage.location.ArtifactReplicaResolver
                .ReadableArtifactReplica(1L, type, 27L, 6L, "orders/REAL-42", digest, "HOT"));
        when(store.resolve(6L, "orders/REAL-42")).thenReturn(file);
        var pkg = new OrderPackageEntity();
        pkg.setSnapshotId(42L);
        pkg.setPackageSha256(digest);
        when(packages.selectById(27L)).thenReturn(pkg);
        var supplement = new BkSupplementFileEntity();
        supplement.setOriginalFilename("模型-REAL-42.stl");
        supplement.setSnapshotId(42L);
        supplement.setSha256(digest);
        when(supplements.findById(27L)).thenReturn(supplement);
        var snapshot = new OrderSnapshotEntity();
        snapshot.setOrderCode("REAL-42");
        snapshot.setPublicOrderCode("PUBLIC9");
        when(snapshots.selectById(42L)).thenReturn(snapshot);
        var response = controller.download("old", mock(HttpServletRequest.class));
        try (var in = ((org.springframework.core.io.Resource) response.getBody()).getInputStream()) {
            org.assertj.core.api.Assertions.assertThat(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8))
                    .isEqualTo("original-bytes");
        }
        org.assertj.core.api.Assertions.assertThat(response.getHeaders().getContentDisposition().getFilename())
                .isEqualTo(filename);
    }

}
