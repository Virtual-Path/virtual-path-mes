package com.mes.dashboard.exception;

import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory registry of devices currently marked as degraded by a {@code DEGRADE} exception case.
 *
 * <p>Kept intentionally dependency-free (no Redis required) so degraded state survives within the
 * dashboard process and is visible through {@code GET /dashboard/exceptions/degraded}. A case
 * marked DEGRADED registers its device here; resolving that case clears the flag.</p>
 */
@Component
public class DegradedStateRegistry {

    private final Map<String, Map<String, Object>> degraded = new ConcurrentHashMap<>();

    public void markDegraded(String deviceId, Long caseId, String title) {
        if (deviceId == null || deviceId.isBlank()) {
            return;
        }
        String key = deviceId.trim().toLowerCase(Locale.ROOT);
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("deviceId", deviceId.trim());
        entry.put("caseId", caseId == null ? null : String.valueOf(caseId));
        entry.put("title", title);
        entry.put("degradedAt", LocalDateTime.now().toString());
        degraded.put(key, entry);
    }

    /** Clears the degraded flag when it belongs to the given case (or when {@code caseId} is null). */
    public boolean clear(String deviceId, Long caseId) {
        if (deviceId == null || deviceId.isBlank()) {
            return false;
        }
        String key = deviceId.trim().toLowerCase(Locale.ROOT);
        Map<String, Object> entry = degraded.get(key);
        if (entry == null) {
            return false;
        }
        Object existingCase = entry.get("caseId");
        if (caseId != null && existingCase != null && !String.valueOf(caseId).equals(String.valueOf(existingCase))) {
            return false;
        }
        degraded.remove(key);
        return true;
    }

    public boolean isDegraded(String deviceId) {
        return deviceId != null && degraded.containsKey(deviceId.trim().toLowerCase(Locale.ROOT));
    }

    public List<Map<String, Object>> snapshot() {
        List<Map<String, Object>> list = new ArrayList<>(degraded.values());
        list.sort((a, b) -> String.valueOf(a.get("deviceId")).compareToIgnoreCase(String.valueOf(b.get("deviceId"))));
        return list;
    }

    public void clearAll() {
        degraded.clear();
    }
}
