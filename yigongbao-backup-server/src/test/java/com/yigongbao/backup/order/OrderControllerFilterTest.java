package com.yigongbao.backup.order;

import cn.dev33.satoken.stp.StpUtil;
import cn.dev33.satoken.SaManager;
import cn.dev33.satoken.context.SaTokenContextForThreadLocal;
import cn.dev33.satoken.context.SaTokenContextForThreadLocalStorage;
import cn.dev33.satoken.context.model.SaStorage;
import cn.dev33.satoken.context.model.SaResponse;
import cn.dev33.satoken.context.model.SaRequest;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.yigongbao.backup.storage.api.ArtifactStore;
import com.yigongbao.backup.storage.api.VolumeArtifactStore;
import com.yigongbao.backup.storage.location.ArtifactReplicaResolver;
import com.yigongbao.backup.storage.lease.StorageVolumeReadLeaseService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import java.util.HashMap;
import java.util.Map;
import java.util.List;

class OrderControllerFilterTest {
    @AfterEach
    void logout() {
        SaTokenContextForThreadLocalStorage.clearBox();
    }

    @Test
    void localStorageFiltersUseCurrentArtifactVolumeInsteadOfSnapshotRollups() {
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                new org.apache.ibatis.builder.MapperBuilderAssistant(
                        new com.baomidou.mybatisplus.core.MybatisConfiguration(), "orderStorageFilterTest"),
                OrderSnapshotEntity.class);
        SaManager.setSaTokenContext(new SaTokenContextForThreadLocal());
        SaTokenContextForThreadLocalStorage.setBox(mock(SaRequest.class), mock(SaResponse.class), storage());
        StpUtil.login(1L);
        OrderSnapshotMapper snapshots = mock(OrderSnapshotMapper.class);
        when(snapshots.selectPage(any(), any())).thenAnswer(invocation -> invocation.getArgument(0));
        OrderController controller = new OrderController(snapshots, mock(AssetMapper.class),
                mock(OrderPackageMapper.class), mock(ArtifactStore.class));

        controller.list(1, 20, null, null, null, null, null, null, "PRESENT", "PRESENT", "ABSENT");

        verify(snapshots).selectPage(any(Page.class), argThat(query -> {
            String sql = query.getSqlSegment();
            return sql.contains("bk_artifact_copy") && sql.contains("bk_storage_volume")
                    && sql.contains("HOT") && sql.contains("COLD")
                    && !sql.contains("hot_rollup") && !sql.contains("cold_rollup");
        }));
    }

    @Test
    void rejectsUnknownStorageRollupFilter() {
        SaManager.setSaTokenContext(new SaTokenContextForThreadLocal());
        SaTokenContextForThreadLocalStorage.setBox(mock(SaRequest.class), mock(SaResponse.class), storage());
        StpUtil.login(1L);
        OrderController controller = new OrderController(mock(OrderSnapshotMapper.class),
                mock(AssetMapper.class), mock(OrderPackageMapper.class), mock(ArtifactStore.class));

        assertThatThrownBy(() -> controller.list(1, 20, null, null, null, null,
                null, null, "NOT_A_STATE", null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("云端存储状态");
    }

    @Test
    void appliesUnifiedKeywordAndStructuredBusinessFiltersWithoutReadingJson() {
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                new org.apache.ibatis.builder.MapperBuilderAssistant(
                        new com.baomidou.mybatisplus.core.MybatisConfiguration(), "orderSnapshotTest"),
                OrderSnapshotEntity.class);
        SaManager.setSaTokenContext(new SaTokenContextForThreadLocal());
        SaTokenContextForThreadLocalStorage.setBox(mock(SaRequest.class), mock(SaResponse.class), storage());
        StpUtil.login(1L);
        OrderSnapshotMapper snapshots = mock(OrderSnapshotMapper.class);
        when(snapshots.selectPage(any(), any())).thenAnswer(invocation -> invocation.getArgument(0));
        OrderController controller = new OrderController(snapshots, mock(AssetMapper.class),
                mock(OrderPackageMapper.class), mock(ArtifactStore.class));

        controller.list(1, 20, "检索词", "2026-11-01", "2026-11-30", 2030,
                "11.1", 1, null, null, null);

        verify(snapshots).selectPage(any(Page.class), argThat(query -> {
            String sql = query.getSqlSegment();
            return sql.contains("order_code") && sql.contains("public_order_code")
                    && sql.contains("org_name") && sql.contains("hospital_name")
                    && sql.contains("patient_name") && sql.contains("operator_name")
                    && sql.contains("doctor_name") && sql.contains("rebuild_project_names")
                    && sql.contains("business_type") && sql.contains("needs_physical_delivery")
                    && sql.contains("status");
        }));
    }

    @Test
    void currentReplicaFilterAcceptsDiagnosticPartialState() {
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                new org.apache.ibatis.builder.MapperBuilderAssistant(
                        new com.baomidou.mybatisplus.core.MybatisConfiguration(), "orderDiagnosticStorageFilterTest"),
                OrderSnapshotEntity.class);
        SaManager.setSaTokenContext(new SaTokenContextForThreadLocal());
        SaTokenContextForThreadLocalStorage.setBox(mock(SaRequest.class), mock(SaResponse.class), storage());
        StpUtil.login(1L);
        OrderSnapshotMapper snapshots = mock(OrderSnapshotMapper.class);
        when(snapshots.selectPage(any(), any())).thenAnswer(invocation -> invocation.getArgument(0));
        OrderController controller = new OrderController(snapshots,
                mock(AssetMapper.class), mock(OrderPackageMapper.class), mock(ArtifactStore.class));

        controller.list(1, 20, null, null, null, null,
                null, null, null, "PARTIAL", null);

        verify(snapshots).selectPage(any(Page.class), argThat(query -> {
            String sql = query.getSqlSegment();
            return sql.contains("state IN ('VERIFIED','PRESENT')")
                    && sql.contains("state NOT IN ('VERIFIED','PRESENT')");
        }));
    }

    @Test
    void exposesCompleteFixedFilterOptionsWithoutReadingOrderSnapshots() {
        SaManager.setSaTokenContext(new SaTokenContextForThreadLocal());
        SaTokenContextForThreadLocalStorage.setBox(mock(SaRequest.class), mock(SaResponse.class), storage());
        StpUtil.login(1L);
        OrderSnapshotMapper snapshots = mock(OrderSnapshotMapper.class);
        OrderController controller = new OrderController(snapshots, mock(AssetMapper.class),
                mock(OrderPackageMapper.class), mock(ArtifactStore.class));

        Map<String, List<Map<String, Object>>> options = controller.filterOptions().data();

        assertThat(options.get("orderStatuses"))
                .extracting(option -> option.get("value"))
                .contains(1010, 2010, 8010, 9010);
        assertThat(options.get("businessTypes"))
                .extracting(option -> option.get("value"))
                .containsExactly("11.1", "11.2", "11.3", "11.4");
        assertThat(options.get("physicalDeliveries"))
                .extracting(option -> option.get("value"))
                .containsExactly(0, 1, 2);
        assertThat(options.get("storageStates"))
                .extracting(option -> option.get("value"))
                .contains("PRESENT", "ABSENT", "CLEARED", "ERROR");
        assertThat(options.get("localReplicaStates"))
                .extracting(option -> option.get("value"))
                .containsExactly("PRESENT", "PARTIAL", "ERROR", "ABSENT");
        verifyNoInteractions(snapshots);
    }

    @Test
    void overviewAndBusinessFiltersAreCombinedInOnePagedSnapshotQuery() {
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                new org.apache.ibatis.builder.MapperBuilderAssistant(
                        new com.baomidou.mybatisplus.core.MybatisConfiguration(), "combinedOrderFilterTest"),
                OrderSnapshotEntity.class);
        SaManager.setSaTokenContext(new SaTokenContextForThreadLocal());
        SaTokenContextForThreadLocalStorage.setBox(mock(SaRequest.class), mock(SaResponse.class), storage());
        StpUtil.login(1L);
        OrderSnapshotMapper snapshots = mock(OrderSnapshotMapper.class);
        when(snapshots.selectPage(any(), any())).thenAnswer(invocation -> invocation.getArgument(0));
        OrderOverviewFilterMapper overview = mock(OrderOverviewFilterMapper.class);
        OrderController controller = new OrderController(snapshots, mock(AssetMapper.class),
                mock(OrderPackageMapper.class), mock(VolumeArtifactStore.class),
                mock(ArtifactReplicaResolver.class), mock(OrderStorageLocationService.class),
                mock(StorageVolumeReadLeaseService.class), overview);

        controller.list(1, 20, "patient", "2026-11-01", "2026-11-30", 2030,
                "11.1", 1, null, null, null, "REAL", false, "UNREADABLE");

        verify(snapshots).selectPage(any(Page.class), argThat(query -> {
            String sql = query.getSqlSegment().toLowerCase();
            return sql.contains("patient_name") && sql.contains("business_type")
                    && sql.contains("backup_mode") && sql.contains("not exists")
                    && sql.contains("snapshot_status");
        }));
        verifyNoInteractions(overview);
    }

    private static SaStorage storage() {
        Map<String, Object> values = new HashMap<>();
        return new SaStorage() {
            public Object getSource() { return values; }
            public Object get(String key) { return values.get(key); }
            public SaStorage set(String key, Object value) { values.put(key, value); return this; }
            public SaStorage delete(String key) { values.remove(key); return this; }
        };
    }
    @org.junit.jupiter.api.Test
    void locationReplyOmitsTheFrozenKeyAndKeepsTheReadableVolume() throws Exception {
        var packages = org.mockito.Mockito.mock(OrderPackageMapper.class);
        var locations = org.mockito.Mockito.mock(OrderStorageLocationService.class);
        var pkg = new OrderPackageEntity();
        pkg.setStorageKey("orders/20261202/REAL-42-87.zip");
        org.mockito.Mockito.when(packages.selectOne(org.mockito.ArgumentMatchers.any())).thenReturn(pkg);
        var location = new OrderStorageLocationService.LocationView(7L, "Cold A", "COLD", pkg.getStorageKey(),
                "OFFLINE", false, "offline", "ENABLED", null, null, null, "Shelf 4", null, null, null, "ABSENT", "PRESENT", null);
        org.mockito.Mockito.when(locations.locate(pkg)).thenReturn(location);
        try (var auth = org.mockito.Mockito.mockStatic(cn.dev33.satoken.stp.StpUtil.class)) {
            var reply = new OrderStorageLocationController(packages, locations).location(7L);
            var data = new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(reply.data());
            assertThat(data.path("physicalLocation").asText()).isEqualTo("Shelf 4");
            assertThat(data.toString()).doesNotContain("REAL-42");
            assertThat(pkg.getStorageKey()).isEqualTo("orders/20261202/REAL-42-87.zip");
        }
    }

    @org.junit.jupiter.api.Test
    void replacesOnlyOrderTokensAndKeepsIndependentBusinessIdentifiers() {
        assertThat(SnapshotDisplay.text("M12345-01-batch-9123456.stl", "12345", "PUB-A"))
                .isEqualTo("MPUB-A-01-batch-9123456.stl");
        var projected = SnapshotDisplay.json("{\"productCode\":\"12345\",\"batchNo\":\"12345\",\"orderCode\":\"12345\",\"fileName\":\"M12345.stl\"}",
                "12345", "PUB-A");
        assertThat(projected).isEqualTo("{\"productCode\":\"12345\",\"batchNo\":\"12345\",\"orderCode\":\"PUB-A\",\"fileName\":\"MPUB-A.stl\"}");
        assertThat(SnapshotDisplay.text("V-12345.stl", "12345", "V-12345")).isEqualTo("V-12345.stl");
    }

    @org.junit.jupiter.api.Test
    void legacySnapshotUsesPublicCodeFromRawWithoutChangingRecoveryData() {
        OrderSnapshotEntity snapshot = new OrderSnapshotEntity();
        snapshot.setOrderCode("REAL-0042");
        snapshot.setOrderRawJson("{\"orderCode\":\"REAL-0042\",\"publicOrderCode\":\"PUBLIC9\"}");
        snapshot.setRelatedBusinessJson("{\"files\":[{\"name\":\"REAL-0042.stl\"}]}");
        snapshot.setStorageKey("orders/REAL-0042.zip");
        var view = SnapshotDisplay.forConsole(snapshot);
        org.assertj.core.api.Assertions.assertThat(view.getOrderCode()).isEqualTo("PUBLIC9");
        org.assertj.core.api.Assertions.assertThat(view.getOrderRawJson()).doesNotContain("REAL-0042", "publicOrderCode");
        org.assertj.core.api.Assertions.assertThat(view.getRelatedBusinessJson()).contains("PUBLIC9.stl");
        org.assertj.core.api.Assertions.assertThat(view.getStorageKey()).isEqualTo("orders/PUBLIC9.zip");
        org.assertj.core.api.Assertions.assertThat(snapshot.getStorageKey()).isEqualTo("orders/REAL-0042.zip");
        org.assertj.core.api.Assertions.assertThat(snapshot.getOrderRawJson()).contains("REAL-0042");
    }

    @org.junit.jupiter.api.Test
    void projectsFilenameButPreservesNumericAndStringIdsInEmbeddedEvidence() {
        String projected = SnapshotDisplay.json(
                "{\"id\":12345,\"fileId\":\"12345\",\"name\":\"12345.zip\",\"nested\":[{\"orderCode\":\"12345\"}]}",
                "12345", "PUB");
        org.assertj.core.api.Assertions.assertThat(projected).contains("\"id\":12345", "\"fileId\":\"12345\"",
                "\"name\":\"PUB.zip\"", "\"orderCode\":\"PUB\"");
    }


    @Test
    void snapshotDetailProjectsEveryHumanFacingFieldAndLeavesRecoveryEvidenceIntact() {
        var snapshots = mock(OrderSnapshotMapper.class);
        var controller = new OrderController(snapshots, mock(AssetMapper.class),
                mock(OrderPackageMapper.class), mock(ArtifactStore.class));
        var snapshot = new OrderSnapshotEntity();
        snapshot.setId(42L);
        snapshot.setOrderCode("REAL-42");
        snapshot.setPublicOrderCode("PUBLIC9");
        snapshot.setDesignerRemark("请复核 REAL-42");
        snapshot.setDataEvaluationOpinion("评估 REAL-42");
        snapshot.setRebuildProjectNames("重建 REAL-42");
        snapshot.setDesignAuditJson("{\"comment\":\"审核 REAL-42\",\"fileId\":\"immutable\"}");
        snapshot.setRegionalAuditJson("{\"result\":\"REAL-42\"}");
        snapshot.setRebuildProjectListJson("[{\"name\":\"模型 REAL-42\"}]");
        snapshot.setStorageUnavailableReason("卷包含 REAL-42");
        snapshot.setOrderRawJson("{\"orderCode\":\"REAL-42\"}");
        when(snapshots.selectById(42L)).thenReturn(snapshot);
        try (var auth = mockStatic(StpUtil.class)) {
            var response = controller.detail(42L).getBody();
            var json = new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(response);
            assertThat(json.toString()).doesNotContain("REAL-42");
            assertThat(json.at("/data/designerRemark").asText()).isEqualTo("请复核 PUBLIC9");
            assertThat(json.at("/data/designAuditJson").asText()).contains("审核 PUBLIC9", "immutable");
            assertThat(snapshot.getDesignAuditJson()).contains("审核 REAL-42");
            assertThat(snapshot.getOrderRawJson()).contains("REAL-42");
        }
    }

}
