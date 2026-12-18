package com.mes.dashboard.config;

import com.mes.common.security.WebSocketTokenSupport;
import com.mes.common.utils.JwtUtils;
import com.mes.dashboard.websocket.DashboardWebSocketHandler;
import io.jsonwebtoken.JwtException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.util.StringUtils;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.socket.server.support.DefaultHandshakeHandler;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * WebSocket配置
 *
 * <p>前端通过 {@code Sec-WebSocket-Protocol: mes-token, <jwt>} 传递令牌
 * （避免把 JWT 写进 query string / access log）；握手拦截器同时兼容旧版
 * {@code ?token=}。服务端回显子协议名 {@code mes-token} 以满足浏览器协商要求。</p>
 */
@Slf4j
@Configuration
@EnableWebSocket
@RequiredArgsConstructor
public class WebSocketConfig implements WebSocketConfigurer {

    private final DashboardWebSocketHandler dashboardWebSocketHandler;
    private final JwtUtils jwtUtils;

    @Value("${CORS_ALLOWED_ORIGINS:http://localhost:3000,http://localhost:5173}")
    private String allowedOriginsConfig;

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        List<String> exact = new ArrayList<>();
        List<String> patterns = new ArrayList<>();
        for (String raw : allowedOriginsConfig.split(",")) {
            String origin = raw.trim();
            if (!StringUtils.hasText(origin) || "*".equals(origin)) {
                continue;
            }
            if (origin.contains("*")) {
                patterns.add(origin);
            } else {
                exact.add(origin);
            }
        }

        var registration = registry.addHandler(dashboardWebSocketHandler, "/ws/dashboard")
                .addInterceptors(new JwtHandshakeInterceptor(jwtUtils))
                .setHandshakeHandler(new MesSubProtocolHandshakeHandler());
        if (!exact.isEmpty()) {
            registration.setAllowedOrigins(exact.toArray(new String[0]));
        }
        if (!patterns.isEmpty()) {
            registration.setAllowedOriginPatterns(patterns.toArray(new String[0]));
        }
    }

    /** 协商并回显 mes-token 子协议；若客户端未请求子协议则按默认处理。 */
    public static class MesSubProtocolHandshakeHandler extends DefaultHandshakeHandler {
        public static final String SUPPORTED_PROTOCOL = "mes-token";

        @Override
        protected String selectProtocol(List<String> requestedProtocols, WebSocketHandler webSocketHandler) {
            if (requestedProtocols != null && requestedProtocols.contains(SUPPORTED_PROTOCOL)) {
                return SUPPORTED_PROTOCOL;
            }
            return super.selectProtocol(requestedProtocols, webSocketHandler);
        }
    }

    /**
     * 握手拦截器：从子协议头或 query 参数读取 JWT，校验失败返回 401。
     */
    public static class JwtHandshakeInterceptor implements HandshakeInterceptor {

        private final JwtUtils jwtUtils;

        public JwtHandshakeInterceptor(JwtUtils jwtUtils) {
            this.jwtUtils = jwtUtils;
        }

        @Override
        public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                       WebSocketHandler wsHandler, Map<String, Object> attributes) {
            String token = WebSocketTokenSupport.extractBearer(
                    request.getHeaders().getFirst("Authorization"));
            if (token == null) {
                token = WebSocketTokenSupport.extractSubProtocolToken(
                        request.getHeaders().getFirst(WebSocketTokenSupport.SEC_WEBSOCKET_PROTOCOL));
            }
            if (token == null) {
                token = WebSocketTokenSupport.extractQueryToken(request.getURI().getRawQuery());
            }
            if (token == null) {
                log.warn("WebSocket 握手失败: 缺少 token，path={}", request.getURI().getPath());
                response.setStatusCode(HttpStatus.UNAUTHORIZED);
                return false;
            }
            try {
                var claims = jwtUtils.parseToken(token);
                attributes.put("userId", claims.getSubject());
                attributes.put("username", claims.get("username", String.class));
                return true;
            } catch (JwtException | IllegalArgumentException e) {
                // 不打印完整 URI（旧版 ?token= 形式会泄露令牌到日志）
                log.warn("WebSocket 握手失败: token 无效，path={}", request.getURI().getPath());
                response.setStatusCode(HttpStatus.UNAUTHORIZED);
                return false;
            }
        }

        @Override
        public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler wsHandler, Exception exception) {
            // no-op
        }
    }
}
