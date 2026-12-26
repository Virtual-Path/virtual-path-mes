package com.mes.auth.service;

import com.mes.common.entity.SysAuditLog;

import java.util.List;

/**
 * CSV serialization helper for audit log exports.
 */
public final class AuditExportService {

    private static final String[] HEADERS = {
            "id", "createTime", "actorType", "actorUserId", "actorName", "action",
            "resourceType", "resourceId", "result", "correlationId", "ipAddress", "detail"
    };

    private AuditExportService() {
    }

    public static String toCsv(List<SysAuditLog> rows) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.join(",", HEADERS)).append("\r\n");
        if (rows == null) {
            return sb.toString();
        }
        for (SysAuditLog row : rows) {
            sb.append(cell(row.getId()))
                    .append(',').append(cell(row.getCreateTime()))
                    .append(',').append(cell(row.getActorType()))
                    .append(',').append(cell(row.getActorUserId()))
                    .append(',').append(cell(row.getActorName()))
                    .append(',').append(cell(row.getAction()))
                    .append(',').append(cell(row.getResourceType()))
                    .append(',').append(cell(row.getResourceId()))
                    .append(',').append(cell(row.getResult()))
                    .append(',').append(cell(row.getCorrelationId()))
                    .append(',').append(cell(row.getIpAddress()))
                    .append(',').append(cell(row.getDetail()))
                    .append("\r\n");
        }
        return sb.toString();
    }

    private static String cell(Object value) {
        if (value == null) {
            return "";
        }
        String text = String.valueOf(value);
        // Prevent spreadsheet formula injection when opening exported CSV in Excel.
        if (!text.isEmpty() && "=+-@".indexOf(text.charAt(0)) >= 0) {
            text = "'" + text;
        }
        text = text.replace("\r", " ").replace("\n", " ").replace("\t", " ");
        return "\"" + text.replace("\"", "\"\"") + "\"";
    }
}
