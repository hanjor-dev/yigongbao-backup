package com.yigongbao.backup.storage.archive;

import java.util.List;

/** Converts stored archive diagnostics into messages suitable for the console. */
public final class ArchiveDiagnostics {
    private ArchiveDiagnostics() {}

    private static final List<String> KEYED_REASONS = List.of(
            "同一路径存在冲突的副本台账", "受管文件缺少订单创建时间", "受管文件缺少大小或 SHA-256",
            "非法卷内路径", "ZIP 包含非法路径");

    public static String forDisplay(String message) {
        return forDisplay(null, message);
    }

    public static String forDisplay(String failureCode, String message) {
        if (message == null || message.isBlank()) return message;
        for (String reason : KEYED_REASONS) {
            if (message.contains(reason + "：")) return reason;
        }
        int pathMarker = message.indexOf("，路径=");
        if (pathMarker >= 0 && message.startsWith("存储卷存在不可封存副本状态："))
            return message.substring(0, pathMarker);
        if ("VERIFY_IO_ERROR".equals(failureCode) || message.startsWith("VERIFY_IO_ERROR") || message.contains("/") || message.contains("\\"))
            return "封存文件处理失败，请检查对应卷和封存明细";
        return message;
    }
}
