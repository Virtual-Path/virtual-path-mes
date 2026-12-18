package com.mes.common.security;

import org.springframework.util.StringUtils;

/**
 * WebSocket 握手鉴权辅助工具。
 *
 * <p>浏览器的 {@code WebSocket} API 无法自定义 {@code Authorization} 头，因此握手阶段
 * 允许以两种方式携带 JWT：</p>
 * <ol>
 *     <li><b>子协议头</b>（推荐）：{@code Sec-WebSocket-Protocol: bearer, &lt;token&gt;}
 *         或 {@code Sec-WebSocket-Protocol: bearer.&lt;token&gt;}；</li>
 *     <li><b>查询参数</b>（兼容期保留）：{@code /ws/dashboard?token=&lt;token&gt;}。</li>
 * </ol>
 *
 * <p><b>安全约束</b>：{@code ?token=} 与 {@code Sec-WebSocket-Protocol} 仅在 WebSocket 路径上被读取，
 * 普通 HTTP 接口永远只看 {@code Authorization} 头。查询参数形式的 Token 会进入网关/后端的访问日志与
 * {@code Referer}，因此不能推广到全部路径。</p>
 */
public final class WebSocketTokenSupport {

    /** 子协议请求头 */
    public static final String SEC_WEBSOCKET_PROTOCOL = "Sec-WebSocket-Protocol";

    /** 存放 Token 的查询参数名（仅 WebSocket 路径使用） */
    public static final String TOKEN_QUERY_PARAM = "token";

    /** 子协议中表示「本值是 Token」的前缀 */
    private static final String BEARER_SUBPROTOCOL = "bearer";

    private WebSocketTokenSupport() {
    }

    /**
     * 判断路径是否命中 WebSocket 路径模式（支持 {@code /**} 结尾的前缀通配）。
     *
     * @param path    请求路径（不含 query）
     * @param pattern 路径模式，如 {@code /ws/**}、{@code /api/ws/**}
     */
    public static boolean matchesPath(String path, String pattern) {
        if (!StringUtils.hasText(path) || !StringUtils.hasText(pattern)) {
            return false;
        }
        String p = pattern.trim();
        if (p.endsWith("/**")) {
            String prefix = p.substring(0, p.length() - 3);
            return path.equals(prefix) || path.startsWith(prefix + "/");
        }
        if (p.endsWith("/")) {
            return path.startsWith(p);
        }
        return path.equals(p) || path.startsWith(p + "/");
    }

    /**
     * 从 {@code Authorization} 头提取 Bearer Token，不是合法 Bearer 格式返回 null。
     */
    public static String extractBearer(String authorizationHeader) {
        if (!StringUtils.hasText(authorizationHeader)) {
            return null;
        }
        String header = authorizationHeader.trim();
        if (!header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return null;
        }
        String token = header.substring(7).trim();
        return token.isEmpty() ? null : token;
    }

    /**
     * 从原始 query 字符串（{@code ?a=1&token=xxx}）中提取 token 参数。
     */
    public static String extractQueryToken(String rawQuery) {
        if (!StringUtils.hasText(rawQuery)) {
            return null;
        }
        String query = rawQuery.startsWith("?") ? rawQuery.substring(1) : rawQuery;
        for (String pair : query.split("&")) {
            int idx = pair.indexOf('=');
            if (idx <= 0) {
                continue;
            }
            String name = pair.substring(0, idx);
            if (TOKEN_QUERY_PARAM.equalsIgnoreCase(name.trim())) {
                String value = urlDecode(pair.substring(idx + 1));
                return value == null || value.isEmpty() ? null : value;
            }
        }
        return null;
    }

    /**
     * 从 {@code Sec-WebSocket-Protocol} 头中提取 Token。
     *
     * <p>兼容两种写法：{@code "bearer, eyJ..."} 与 {@code "bearer.eyJ..."}。
     * 只接受「看起来像 JWT」（含两个 {@code .}）的候选值，避免把合法子协议名（如 {@code bearer}）当成 Token。</p>
     */
    public static String extractSubProtocolToken(String header) {
        if (!StringUtils.hasText(header)) {
            return null;
        }
        String[] candidates = header.split(",");
        for (String raw : candidates) {
            String candidate = raw.trim();
            if (candidate.isEmpty()) {
                continue;
            }
            // "bearer.<token>" / "bearer:<token>"
            int dot = candidate.indexOf('.');
            if (dot > 0 && BEARER_SUBPROTOCOL.equalsIgnoreCase(candidate.substring(0, dot))) {
                String value = candidate.substring(dot + 1).trim();
                if (looksLikeJwt(value)) {
                    return value;
                }
            }
            // "bearer, <token>" ——跳过协议名本身
            if (!BEARER_SUBPROTOCOL.equalsIgnoreCase(candidate) && looksLikeJwt(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    /** 粗判是否为 JWT（三段式） */
    private static boolean looksLikeJwt(String value) {
        if (!StringUtils.hasText(value) || value.chars().anyMatch(Character::isWhitespace)) {
            return false;
        }
        int first = value.indexOf('.');
        int second = first < 0 ? -1 : value.indexOf('.', first + 1);
        return first > 0 && second > first + 1 && value.indexOf('.', second + 1) < 0;
    }

    private static String urlDecode(String value) {
        try {
            return java.net.URLDecoder.decode(value, java.nio.charset.StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            // 非法转义序列时按原样返回，后续 JWT 解析会拒绝
            return value;
        }
    }
}