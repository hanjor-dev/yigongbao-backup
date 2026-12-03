package com.yigongbao.backup.job;

import com.yigongbao.backup.order.SnapshotDisplay;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** 历史任务的一段事件可能同时引用多笔订单，必须按同一任务证据一次性转换。 */
final class JobDisplayMessages {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final Set<Long> sources = new HashSet<>();
    private final Set<String> visibleCodes = new HashSet<>();
    private final Map<String, String> codes = new HashMap<>();
    private final Pattern pattern;
    private final boolean complete;

    JobDisplayMessages(Collection<JobOrderDisplay> orders) {
        boolean known = !orders.isEmpty();
        for (var order : orders) {
            if (order.real() == null || order.real().isBlank() || order.visible() == null || order.visible().isBlank()) {
                known = false;
                if (order.real() != null && !order.real().isBlank()) codes.put(order.real(), "订单");
            } else {
                sources.add(order.sourceOrderId());
                visibleCodes.add(order.visible());
                codes.merge(order.real(), order.visible(), (a, b) -> a.equals(b) ? a : "订单");
            }
        }
        complete = known;
        Set<String> tokens = new HashSet<>(codes.keySet());
        tokens.addAll(visibleCodes);
        pattern = tokens.isEmpty() ? null : Pattern.compile(tokens.stream()
                .sorted(Comparator.comparingInt(String::length).reversed()).map(SnapshotDisplay::token)
                .collect(Collectors.joining("|")));
    }

    boolean hasCompleteEvidence() {
        return complete;
    }

    void projectEvent(JobExecutionLogEntity event) {
        JsonNode details;
        try {
            details = JSON.readTree(event.getDetailJson() == null ? "{}" : event.getDetailJson());
        } catch (Exception invalid) {
            details = null;
        }
        Long source = event.getSourceOrderId();
        String code = event.getEventCode() == null ? "" : event.getEventCode();
        if (details != null && details.isObject() && (source == null || sources.contains(source))
                && hasOnlyKnownReferences(details)
                && (complete || source != null || hasExplicitScope(code, details))) {
            event.setMessage(text(event.getMessage()));
            project(details);
            event.setDetailJson(details.toString());
            return;
        }
        // 未能归属的自由文本可能引用多个订单，只返回事件类型和已知安全的运行指标。
        ObjectNode metrics = JSON.createObjectNode();
        if (details != null && details.isObject()) {
            details.fields().forEachRemaining(field -> {
                if (SAFE_METRICS.contains(field.getKey()) && field.getValue().isIntegralNumber())
                    metrics.set(field.getKey(), field.getValue());
            });
        }
        if (details != null && code.equals("TASK_CLAIMED")) {
            if (JOB_TYPES.contains(details.path("jobType").asText())) metrics.set("jobType", details.get("jobType"));
            if (JOB_NUMBER.matcher(details.path("jobNo").asText()).matches()) metrics.set("jobNo", details.get("jobNo"));
            if (EXECUTOR.matcher(details.path("executor").asText()).matches()) metrics.set("executor", details.get("executor"));
        }
        if (details != null && code.equals("BACKUP_STORAGE_PREFLIGHT_FAILED")
                && "STORAGE_VOLUME_UNAVAILABLE".equals(details.path("failureCode").asText())) {
            metrics.set("failureCode", details.get("failureCode"));
        }
        event.setMessage(switch (code) {
            case "TASK_CLAIMED" -> "任务已领取";
            case "TASK_STARTED" -> metrics.has("retryLimit") ? "任务执行开始｜最大任务级重试次数=" + metrics.get("retryLimit") : "任务执行开始";
            case "TASK_SUCCEEDED" -> "任务执行成功";
            case "TASK_FAILED" -> "任务执行失败";
            case "TASK_CANCELLED" -> "任务执行已取消";
            case "TASK_RETRY_SCHEDULED" -> "任务执行失败，已进入任务级重试";
            case "ARCHIVE_VERIFY_STARTED" -> "开始校验冷备封存清单";
            case "ARCHIVE_VERIFY_FAILED" -> "冷备封存校验失败";
            case "ARCHIVE_SUCCEEDED" -> "冷备封存提交完成";
            case "ARCHIVE_COMMIT_FAILED" -> "冷备封存提交失败";
            case "ARCHIVE_CANCELLED" -> "冷备封存已取消";
            case "BACKUP_STORAGE_PREFLIGHT_FAILED" -> "存储前置检查失败";
            default -> "任务执行事件";
        });
        event.setDetailJson(metrics.toString());
    }

    private static final Set<String> SAFE_METRICS = Set.of("archiveId", "fileCount", "leaseSeconds", "fencingToken",
            "retryLimit", "nextRetry", "retryPhase", "attempt", "durationMillis", "orderCount", "orderTotal",
            "orderIndex", "attemptedOrders", "processedOrders", "succeededOrders", "skippedOrders",
            "failedOrders", "retryPendingOrders", "progressPercent", "archiveBytes", "packageBytes", "sourceBytes");

    private static final Set<String> JOB_TYPES = Set.of("ORDER_BACKUP", "MANUAL_BACKUP", "DEGRADED_BACKUP", "RESTORE",
            "COLD_WRITE", "COLD_IMPORT", "CLEANUP_DRY_RUN", "CLEANUP_EXECUTE", "AUTO_CLEANUP", "VOLUME_ARCHIVE", "SUPPLEMENT_UPLOAD");
    private static final Pattern JOB_NUMBER = Pattern.compile("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}");
    private static final Pattern EXECUTOR = Pattern.compile("backup-" + JOB_NUMBER.pattern());
    private static final Set<String> ORDER_CODE_KEYS = Set.of("orderNo", "orderCode", "order_code", "publicOrderCode");

    // 只有这些任务级事件的生产方保证正文描述 detail.sourceOrderId 对应的一笔订单。
    private static final Set<String> SINGLE_ORDER_EVENTS = Set.of("BACKUP_ORDER_STARTED", "BACKUP_ORDER_SUCCEEDED",
            "BACKUP_AUTO_DEGRADED_QUEUED", "BACKUP_ORDER_RETRY_QUEUED", "BACKUP_ORDER_FAILED",
            "BACKUP_ORDER_RETRY_SUCCEEDED", "BACKUP_ORDER_RETRY_FAILED", "AUTO_DEGRADED_BACKUP_SUCCEEDED",
            "BACKUP_TARGET_ORDER_IDENTIFIED", "RESTORE_ORDER_STARTED", "RESTORE_ORDER_SKIPPED",
            "RESTORE_ORDER_SUCCEEDED", "RESTORE_ORDER_RETRY_QUEUED", "RESTORE_ORDER_FAILED");

    private static boolean hasExplicitScope(String eventCode, JsonNode details) {
        if (SINGLE_ORDER_EVENTS.contains(eventCode)) return details.hasNonNull("sourceOrderId");
        return "RESTORE_TARGETS_CONFIRMED".equals(eventCode) && details.path("orders").isArray()
                && !details.path("orders").isEmpty();
    }

    private boolean hasOnlyKnownReferences(JsonNode node) {
        if (node.isArray()) {
            for (JsonNode entry : node) if (!hasOnlyKnownReferences(entry)) return false;
        } else if (node.isObject()) {
            var fields = node.fields();
            while (fields.hasNext()) {
                var field = fields.next();
                String key = field.getKey();
                JsonNode value = field.getValue();
                if ("orderId".equals(key) || "sourceOrderId".equals(key)) {
                    if (!knownSource(value)) return false;
                } else if (key.endsWith("OrderIds") || "orderIds".equals(key)) {
                    if (!value.isArray()) return false;
                    for (JsonNode id : value) if (!knownSource(id)) return false;
                } else if ("orders".equals(key)) {
                    if (!value.isArray()) return false;
                    for (JsonNode order : value) {
                        if (order.isObject()) {
                            if (!(order.hasNonNull("orderId") || order.hasNonNull("sourceOrderId")) || !hasOnlyKnownReferences(order))
                                return false;
                        } else if (!knownCode(order)) return false;
                    }
                } else if (ORDER_CODE_KEYS.contains(key)) {
                    if (!value.isNull() && !"-".equals(value.asText()) && !knownCode(value)) return false;
                } else if (!hasOnlyKnownReferences(value)) return false;
            }
        }
        return true;
    }

    private boolean knownCode(JsonNode value) {
        String code = value.asText();
        return (codes.containsKey(code) && !"订单".equals(codes.get(code))) || visibleCodes.contains(code);
    }

    private JsonNode displayCode(JsonNode value) {
        String code = value.asText();
        String visible = codes.getOrDefault(code, visibleCodes.contains(code) || "-".equals(code) ? code : null);
        return visible == null ? JSON.getNodeFactory().nullNode() : JSON.getNodeFactory().textNode(visible);
    }

    private boolean knownSource(JsonNode id) {
        if (id.isIntegralNumber()) return id.canConvertToLong() && sources.contains(id.longValue());
        if (!id.isTextual()) return false;
        try {
            return sources.contains(Long.parseLong(id.textValue()));
        } catch (NumberFormatException invalid) {
            return false;
        }
    }

    String text(String input) {
        if (input == null || pattern == null) return input;
        return pattern.matcher(input).replaceAll(match -> Matcher.quoteReplacement(codes.getOrDefault(match.group(), match.group())));
    }

    String json(String input) {
        if (input == null || input.isBlank()) return "{}";
        try {
            JsonNode node = JSON.readTree(input);
            project(node);
            return node.toString();
        } catch (Exception invalid) {
            return "{}";
        }
    }

    private void project(JsonNode node) {
        if (node instanceof ObjectNode object) {
            object.remove(List.of("storageKey", "sourceStorageKey", "objectKey", "tempPath", "simulationPath", "publicOrderCode"));
            object.fields().forEachRemaining(entry -> {
                String key = entry.getKey().toLowerCase(java.util.Locale.ROOT);
                if (SnapshotDisplay.preserveIdentifier(key)) return;
                JsonNode child = entry.getValue();
                if (ORDER_CODE_KEYS.contains(entry.getKey())) {
                    object.set(entry.getKey(), displayCode(child));
                } else if (child.isTextual()) {
                    object.put(entry.getKey(), text(child.textValue()));
                } else if ("orders".equals(key) && child instanceof ArrayNode orders) {
                    for (int i = 0; i < orders.size(); i++) {
                        JsonNode order = orders.get(i);
                        if (order.isValueNode() && !order.isNull()) {
                            orders.set(i, displayCode(order));
                        } else project(order);
                    }
                } else project(child);
            });
        } else if (node instanceof ArrayNode array) {
            for (int i = 0; i < array.size(); i++) {
                JsonNode child = array.get(i);
                if (child.isTextual()) array.set(i, JSON.getNodeFactory().textNode(text(child.textValue())));
                else project(child);
            }
        }
    }

    /** 缺少可靠关联时仍传回计数及执行模式，剔除会携带多个编号的自由文本。 */
    String summary(String input) {
        if (input == null) return null;
        if (complete) return json(input);
        try {
            JsonNode result = JSON.readTree(input);
            ObjectNode summary = JSON.createObjectNode();
            result.fields().forEachRemaining(entry -> {
                if (entry.getValue().isNumber() || entry.getValue().isBoolean()) summary.set(entry.getKey(), entry.getValue());
                if (entry.getKey().equals("executionMode") && List.of("REAL", "METADATA_SIMULATION").contains(entry.getValue().asText()))
                    summary.set(entry.getKey(), entry.getValue());
            });
            return summary.toString();
        } catch (Exception invalid) {
            return "{}";
        }
    }
}
