package com.yigongbao.backup.job;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 验证任务及订单日志均通过受控的分页查询读取。 */
class JobExecutionLogQueryServiceTest {

    @Test
    void rejectsInvalidPageParametersBeforeQueryingLogs() {
        JobExecutionLogQueryService service = new JobExecutionLogQueryService(mock(JobExecutionLogMapper.class));

        assertThatThrownBy(() -> service.page(99L, 31L, 0L, 20L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("日志分页参数非法");
    }

    @Test
    void returnsTaskScopedLogPage() {
        JobExecutionLogMapper mapper = mock(JobExecutionLogMapper.class);
        when(mapper.selectPage(any(Page.class), any())).thenAnswer(invocation -> {
            Page<JobExecutionLogEntity> page = invocation.getArgument(0);
            page.setTotal(1L);
            page.setRecords(java.util.List.of(new JobExecutionLogEntity()));
            return page;
        });
        JobExecutionLogQueryService service = new JobExecutionLogQueryService(mapper);

        JobExecutionLogQueryService.LogPage result = service.page(99L, null, 1L, 20L);

        org.assertj.core.api.Assertions.assertThat(result.total()).isEqualTo(1L);
        org.assertj.core.api.Assertions.assertThat(result.records()).hasSize(1);
    }

    @Test
    void doesNotReturnUnattributedHistoricalOrderTextOrRawContext() {
        JobExecutionLogMapper mapper = mock(JobExecutionLogMapper.class);
        JobExecutionLogEntity event = new JobExecutionLogEntity();
        event.setJobId(99L);
        event.setSourceOrderId(31L);
        event.setMessage("订单 REAL-31 恢复失败");
        event.setDetailJson("{\"storageKey\":\"archive/REAL-31.zip\"}");
        when(mapper.selectPage(any(Page.class), any())).thenAnswer(invocation -> {
            Page<JobExecutionLogEntity> page = invocation.getArgument(0);
            page.setTotal(1L);
            page.setRecords(java.util.List.of(event));
            return page;
        });
        var result = new JobExecutionLogQueryService(mapper).page(99L, 31L, 1L, 20L);
        var projected = result.records().getFirst();
        org.assertj.core.api.Assertions.assertThat(projected.getMessage()).doesNotContain("REAL-31");
        org.assertj.core.api.Assertions.assertThat(projected.getDetailJson()).isEqualTo("{}");
    }
    @Test
    void taskEventUsesEveryReferencedOrdersOwnCodeAndPreservesMachineEvidence() {
        JobExecutionLogMapper mapper = mock(JobExecutionLogMapper.class);
        when(mapper.displayOrders(99L)).thenReturn(java.util.List.of(
                new JobOrderDisplay(31L, "REAL-A", "PUBLIC-A"),
                new JobOrderDisplay(32L, "REAL-B", "PUBLIC-B")));
        JobExecutionLogEntity event = new JobExecutionLogEntity();
        event.setJobId(99L);
        event.setMessage("REAL-A、REAL-B");
        event.setDetailJson("{\"orders\":[\"REAL-A\",\"REAL-B\"],\"sourceOrderId\":31,\"assetId\":\"REAL-B\",\"objectKey\":\"archive/REAL-A.zip\"}");
        when(mapper.selectPage(any(Page.class), any())).thenAnswer(invocation -> {
            Page<JobExecutionLogEntity> page = invocation.getArgument(0);
            page.setRecords(java.util.List.of(event)); page.setTotal(1);
            return page;
        });
        var projected = new JobExecutionLogQueryService(mapper).taskPage(99L, 1, 20).records().getFirst();
        org.assertj.core.api.Assertions.assertThat(projected.getMessage()).isEqualTo("PUBLIC-A、PUBLIC-B");
        org.assertj.core.api.Assertions.assertThat(projected.getDetailJson())
                .isEqualTo("{\"orders\":[\"PUBLIC-A\",\"PUBLIC-B\"],\"sourceOrderId\":31,\"assetId\":\"REAL-B\"}");
        org.assertj.core.api.Assertions.assertThat(event.getMessage()).isEqualTo("REAL-A、REAL-B");
    }
    @Test
    void oldSnapshotColumnMayAlreadyContainTheDisplayCode() {
        var row = new JobOrderEntity();
        row.setSourceOrderId(7L);
        var snapshot = new com.yigongbao.backup.order.OrderSnapshotEntity();
        snapshot.setSourceOrderId(7L);
        snapshot.setOrderCode("PUBLIC-7");
        snapshot.setOrderRawJson("{\"orderCode\":\"REAL-7\",\"publicOrderCode\":\"PUBLIC-7\"}");
        var reference = JobOrderDisplay.from(row, snapshot);
        org.assertj.core.api.Assertions.assertThat(reference.displayText("REAL-7-01.stl", null)).isEqualTo("PUBLIC-7-01.stl");
    }

    @Test
    void ordinaryTaskEventsStayReadableWithoutOrderRows() {
        var result = project(java.util.List.of(),
                event(null, "TASK_CLAIMED", "任务已领取", "{\"leaseSeconds\":60}"),
                event(null, "TASK_STARTED", "任务执行开始｜最大任务级重试次数=3", "{\"retryLimit\":3}"),
                event(null, "ARCHIVE_VERIFY_STARTED", "开始校验冷备封存清单", "{\"archiveId\":8,\"fileCount\":41}"));
        org.assertj.core.api.Assertions.assertThat(result).extracting(JobExecutionLogEntity::getMessage)
                .containsExactly("任务已领取", "任务执行开始｜最大任务级重试次数=3", "开始校验冷备封存清单");
        org.assertj.core.api.Assertions.assertThat(result).extracting(JobExecutionLogEntity::getDetailJson)
                .containsExactly("{\"leaseSeconds\":60}", "{\"retryLimit\":3}", "{\"archiveId\":8,\"fileCount\":41}");
    }

    @Test
    void onlyUnresolvedReferencesLoseFreeTextInMixedBatches() {
        var result = project(java.util.List.of(new JobOrderDisplay(31L, "REAL-A", "PUBLIC-A"),
                        new JobOrderDisplay(32L, "REAL-B", null)),
                event(31L, "FILE_UPLOAD_FAILED", "REAL-A 文件上传超时", "{\"reason\":\"REAL-A 超时\"}"),
                event(null, "RESTORE_ORDER_STARTED", "订单 REAL-A 开始", "{\"sourceOrderId\":31}"),
                event(32L, "FILE_UPLOAD_FAILED", "REAL-B 上传失败", "{\"reason\":\"REAL-B 上传失败\"}"),
                event(null, "RESTORE_TARGETS_CONFIRMED", "REAL-A、REAL-B", "{\"orders\":[{\"orderId\":31},{\"orderId\":32}],\"orderCount\":2}"),
                event(null, "RESTORE_TARGETS_CONFIRMED", "REAL-A、UNKNOWN", "{\"sourceOrderId\":31,\"orders\":[\"REAL-A\",\"UNKNOWN\"]}"),
                event(null, "TASK_STARTED", "任务执行开始｜最大任务级重试次数=3", "{\"retryLimit\":3}"));
        org.assertj.core.api.Assertions.assertThat(result.get(0).getMessage()).isEqualTo("PUBLIC-A 文件上传超时");
        org.assertj.core.api.Assertions.assertThat(result.get(0).getDetailJson()).isEqualTo("{\"reason\":\"PUBLIC-A 超时\"}");
        org.assertj.core.api.Assertions.assertThat(result.get(1).getMessage()).isEqualTo("订单 PUBLIC-A 开始");
        org.assertj.core.api.Assertions.assertThat(result.get(2).getMessage()).doesNotContain("REAL-B");
        org.assertj.core.api.Assertions.assertThat(result.get(2).getDetailJson()).doesNotContain("REAL-B");
        org.assertj.core.api.Assertions.assertThat(result.get(3).getMessage()).doesNotContain("REAL-A", "REAL-B");
        org.assertj.core.api.Assertions.assertThat(result.get(3).getDetailJson()).contains("\"orderCount\":2");
        org.assertj.core.api.Assertions.assertThat(result.get(4).getMessage()).doesNotContain("UNKNOWN", "REAL-A");
        org.assertj.core.api.Assertions.assertThat(result.get(4).getDetailJson()).doesNotContain("UNKNOWN");
        org.assertj.core.api.Assertions.assertThat(result.get(5).getDetailJson()).contains("\"retryLimit\":3");
    }

    @Test
    void unknownExplicitReferencesAreHiddenEvenWithCompleteJobRows() {
        var result = project(java.util.List.of(new JobOrderDisplay(31L, "REAL-A", "PUBLIC-A")),
                event(31L, "FILE_UPLOAD_FAILED", "REAL-A 和 UNKNOWN", "{\"sourceOrderIds\":[31,88],\"orderCode\":1234567}"));
        org.assertj.core.api.Assertions.assertThat(result.getFirst().getMessage()).doesNotContain("UNKNOWN", "REAL-A");
        org.assertj.core.api.Assertions.assertThat(result.getFirst().getDetailJson()).doesNotContain("1234567");
    }

    private static JobExecutionLogEntity event(Long source, String code, String message, String details) {
        var row = new JobExecutionLogEntity();
        row.setSourceOrderId(source);
        row.setEventCode(code);
        row.setMessage(message);
        row.setDetailJson(details);
        return row;
    }

    @Test
    void batchEventsRequireAnExplicitBatchAndProjectNumericCodes() {
        var result = project(java.util.List.of(new JobOrderDisplay(31L, "123456", "PUBLIC-A"),
                        new JobOrderDisplay(32L, "789012", "PUBLIC-B"), new JobOrderDisplay(33L, null, null)),
                event(null, "RESTORE_TARGETS_CONFIRMED", "123456、789012", "{\"orders\":[123456,789012]}"),
                event(null, "RESTORE_TARGETS_CONFIRMED", "123456、UNKNOWN", "{\"sourceOrderId\":31}"));
        org.assertj.core.api.Assertions.assertThat(result.getFirst().getMessage()).isEqualTo("PUBLIC-A、PUBLIC-B");
        org.assertj.core.api.Assertions.assertThat(result.getFirst().getDetailJson()).isEqualTo("{\"orders\":[\"PUBLIC-A\",\"PUBLIC-B\"]}");
        org.assertj.core.api.Assertions.assertThat(result.getLast().getMessage()).doesNotContain("UNKNOWN");
    }

    @Test
    void taskClaimAndPreflightRetainTypedOperationalDiagnosticsWithoutOrderEvidence() {
        var result = project(java.util.List.of(),
                event(null, "TASK_CLAIMED", "任务已领取", """
                        {"jobType":"COLD_IMPORT","leaseSeconds":60,"jobNo":"4a106da9-66b7-47ca-bf1e-f44ce75ada7f",
                        "executor":"backup-d19fb03d-f66b-4985-ad43-bd69e2d896ca","reason":"REAL-7"}"""),
                event(null, "BACKUP_STORAGE_PREFLIGHT_FAILED", "预检失败 REAL-7", "{\"failureCode\":\"STORAGE_VOLUME_UNAVAILABLE\",\"orderCount\":2}"));
        org.assertj.core.api.Assertions.assertThat(result.getFirst().getDetailJson())
                .contains("COLD_IMPORT", "leaseSeconds", "4a106da9-66b7-47ca-bf1e-f44ce75ada7f",
                        "backup-d19fb03d-f66b-4985-ad43-bd69e2d896ca").doesNotContain("REAL-7");
        org.assertj.core.api.Assertions.assertThat(result.getLast().getDetailJson()).contains("STORAGE_VOLUME_UNAVAILABLE");
        org.assertj.core.api.Assertions.assertThat(result.getLast().getMessage()).doesNotContain("REAL-7");
    }

    @Test
    void summaryNeverPassesThroughUnmappedNumericCodes() {
        var projection = new JobDisplayMessages(java.util.List.of(new JobOrderDisplay(31L, "100", "9100")));
        var summary = projection.summary("{\"orderNo\":123456,\"orders\":[100,9100,123456]}");
        org.assertj.core.api.Assertions.assertThat(summary).isEqualTo("{\"orderNo\":null,\"orders\":[\"9100\",\"9100\",null]}");
    }

    private static java.util.List<JobExecutionLogEntity> project(java.util.List<JobOrderDisplay> orders, JobExecutionLogEntity... events) {
        JobExecutionLogMapper mapper = mock(JobExecutionLogMapper.class);
        when(mapper.displayOrders(99L)).thenReturn(orders);
        when(mapper.selectPage(any(Page.class), any())).thenAnswer(call -> {
            Page<JobExecutionLogEntity> page = call.getArgument(0);
            page.setRecords(java.util.List.of(events));
            return page;
        });
        return new JobExecutionLogQueryService(mapper).page(99L, null, 1L, 20L).records();
    }
}
