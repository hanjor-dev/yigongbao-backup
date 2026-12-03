package com.yigongbao.backup.order;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Console projection, applied only after the underlying storage object has been located. */
public final class SnapshotDisplay {
    private static final ObjectMapper JSON = new ObjectMapper();
    private SnapshotDisplay() {}

    public static String code(OrderSnapshotEntity row) {
        if (row == null) return null;
        if (row.getPublicOrderCode() != null && !row.getPublicOrderCode().isBlank()) return row.getPublicOrderCode();
        String value = jsonCode(row.getDisplayJson());
        return value == null ? jsonCode(row.getOrderRawJson()) : value;
    }

    public static String jsonCode(String text) {
        return value(text, "publicOrderCode");
    }

    private static String value(String text, String field) {
        if (text == null || text.isBlank()) return null;
        try {
            String value = JSON.readTree(text).path(field).asText("");
            return value.isBlank() ? null : value;
        } catch (Exception invalid) { return null; }
    }

    public static String realCode(OrderSnapshotEntity row) {
        if (row == null) return null;
        String raw = value(row.getOrderRawJson(), "orderCode");
        if (raw != null) return raw;
        return row.getOrderCode();
    }

    public static String text(String text, String real, String visible) {
        if (text == null || real == null || real.isBlank()) return text;
        if (real.equals(visible) || !text.contains(real)) return text;
        String replacement = Objects.toString(visible, "订单");
        String alternatives = token(real);
        if (visible != null && visible.length() > real.length() && visible.contains(real)) {
            alternatives = Pattern.quote(visible) + "|" + alternatives;
        }
        return Pattern.compile(alternatives).matcher(text).replaceAll(match ->
                Matcher.quoteReplacement(match.group().equals(real) ? replacement : match.group()));
    }

    /** Numeric order codes may immediately follow a model letter, but must span the full number. */
    public static String token(String code) {
        String adjacent = code.chars().allMatch(Character::isDigit) ? "[0-9]" : "[A-Za-z0-9]";
        return "(?<!" + adjacent + ")" + Pattern.quote(code) + "(?!" + adjacent + ")";
    }

    private static final Set<String> OTHER_IDENTIFIERS = Set.of(
            "recordno", "recordcode", "flowcardno", "flowcardcode", "cardno", "cardcode",
            "productno", "productnumber", "productcode", "batchno", "batchcode", "lotno",
            "productionbatchno", "materialbatchno", "logisticsno", "logisticscode", "trackingno",
            "trackingnumber", "waybillno", "expressno", "udi", "udicode", "certno", "deviceno",
            "secondarydeviceno", "printdevicecode");

    public static boolean preserveIdentifier(String field) {
        String key = field.replace("_", "").toLowerCase(Locale.ROOT);
        return key.endsWith("id") || key.endsWith("ids") || key.endsWith("hash")
                || key.endsWith("sha256") || key.endsWith("revision") || OTHER_IDENTIFIERS.contains(key);
    }

    public static String json(String input, String real, String visible) {
        if (input == null) return null;
        try {
            JsonNode node = project(JSON.readTree(input), null, real, visible);
            return node.toString();
        } catch (Exception invalid) { return null; }
    }

    private static JsonNode project(JsonNode node, String key, String real, String visible) {
        if (node instanceof ObjectNode object) {
            boolean hadPublic = object.remove("publicOrderCode") != null;
            if (hadPublic && !object.has("orderNo")) object.put("orderCode", visible);
            object.fields().forEachRemaining(entry -> {
                String field = entry.getKey();
                if ("orderNo".equals(field) || "orderCode".equals(field) || "order_code".equals(field))
                    entry.setValue(visible == null ? JSON.getNodeFactory().nullNode() : JSON.getNodeFactory().textNode(visible));
                else
                    entry.setValue(project(entry.getValue(), field, real, visible));
            });
        } else if (node instanceof com.fasterxml.jackson.databind.node.ArrayNode array) {
            for (int i = 0; i < array.size(); i++) array.set(i, project(array.get(i), key, real, visible));
        } else if (node.isTextual()) {
            String field = key == null ? "" : key.toLowerCase(java.util.Locale.ROOT);
            if (!preserveIdentifier(field))
                return JSON.getNodeFactory().textNode(text(node.textValue(), real, visible));
        }
        return node;
    }

    // Structured enum values, independent contact numbers and evidence keys retain their meaning.
    private static final Set<String> SNAPSHOT_CODES = Set.of(
            "orderCode", "publicOrderCode", "businessType", "operatorPhone", "doctorPhone",
            "backupMode", "backupCompleteness", "patientGender", "sourceStatus", "snapshotStatus",
            "cloudRollup", "hotRollup", "coldRollup", "storageTier", "storageMountStatus",
            "storageAdminStatus", "storageOperationStatus");

    public static OrderSnapshotEntity forConsole(OrderSnapshotEntity source) {
        OrderSnapshotEntity row = new OrderSnapshotEntity();
        org.springframework.beans.BeanUtils.copyProperties(source, row);
        String real = realCode(source), visible = code(source);
        var fields = org.springframework.beans.PropertyAccessorFactory.forBeanPropertyAccess(row);
        for (var property : fields.getPropertyDescriptors()) {
            String key = property.getName();
            if (property.getPropertyType() != String.class || property.getWriteMethod() == null
                    || preserveIdentifier(key) || SNAPSHOT_CODES.contains(key)) continue;
            String original = (String) fields.getPropertyValue(key);
            if (original == null) continue;
            fields.setPropertyValue(key, key.endsWith("Json")
                    ? json(original, real, visible) : text(original, real, visible));
        }
        row.setOrderCode(visible);
        row.setPublicOrderCode(visible);
        return row;
    }
}
