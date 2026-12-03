package com.yigongbao.backup.job;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yigongbao.backup.order.OrderSnapshotEntity;
import com.yigongbao.backup.order.SnapshotDisplay;

record JobOrderDisplay(Long sourceOrderId, String real, String visible) {
    private static final ObjectMapper JSON = new ObjectMapper();

    static JobOrderDisplay from(JobOrderEntity order, OrderSnapshotEntity snapshot) {
        if (snapshot != null && !java.util.Objects.equals(order.getSourceOrderId(), snapshot.getSourceOrderId())) {
            snapshot = null;
        }
        String code = snapshot == null ? null : SnapshotDisplay.code(snapshot);
        if (code == null) code = SnapshotDisplay.jsonCode(order.getOrderBusinessJson());
        String real = SnapshotDisplay.realCode(snapshot);
        if (real == null || real.isBlank() || real.equals(code)) {
            String orderReal = businessCode(order.getOrderBusinessJson());
            if (orderReal != null) real = orderReal;
        }
        if (real == null || real.isBlank()) real = order.getOrderCode();
        return new JobOrderDisplay(order.getSourceOrderId(), real, code);
    }

    private static String businessCode(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            JsonNode node = JSON.readTree(json);
            for (String key : new String[]{"orderNo", "orderCode", "order_code"}) {
                String value = node.path(key).asText("");
                if (!value.isBlank()) return value;
            }
        } catch (Exception ignored) {
            // Some old evidence has no parseable order metadata.
        }
        return null;
    }

    String displayText(String value, String fallback) {
        if (value == null || value.isBlank()) return value;
        if (real == null || real.isBlank()) return fallback;
        return SnapshotDisplay.text(value, real, visible);
    }
}
