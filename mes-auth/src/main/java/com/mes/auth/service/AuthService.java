package com.mes.auth.service;

import com.mes.auth.dto.LoginDTO;
import com.mes.auth.dto.RegisterDTO;
import com.mes.auth.dto.UpdatePasswordDTO;
import com.mes.auth.dto.UpdateUserDTO;
import com.mes.auth.entity.User;
import com.mes.auth.mapper.UserMapper;
import com.mes.auth.security.PasswordPolicy;
import com.mes.common.exception.BizException;
import com.mes.common.exception.ErrorCode;
import com.mes.common.result.Result;
import com.mes.common.security.RedisTokenBlacklistChecker;
import com.mes.common.security.UserContext;
import com.mes.common.service.AuditService;
import com.mes.common.utils.JwtUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 认证服务类
 * 处理用户登录、注册、Token验证等业务逻辑
 *
 * <p>Token 黑名单的读写已下沉到公共模块 {@link RedisTokenBlacklistChecker}，
 * 所有服务（含网关）共享同一份 Redis 键与 TTL 语义。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    private static final String LOGIN_FAIL_KEY = "auth:fail:";
    /** 连续登录失败超过该次数则锁定账户 */
    private static final int LOGIN_FAIL_LIMIT = 5;
    /** 账户锁定时长（秒） */
    private static final long LOGIN_LOCK_SECONDS = 900L;
    /** Redis 不可用时启用的本地兜底计数上限，避免内存无限增长 */
    private static final int LOCAL_FAIL_CACHE_MAX = 10_000;

    /**
     * 登录失败统一文案：<b>不区分「用户不存在」与「密码错误」</b>，
     * 防止攻击者通过响应差异枚举有效用户名。
     */
    private static final String GENERIC_LOGIN_ERROR = "用户名或密码错误";

    /** 用户不存在时用于「等时」的假 BCrypt 摘要，避免因跳过 BCrypt 计算泄露用户是否存在 */
    private static final String DUMMY_PASSWORD_HASH =
            "$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy";

    private final UserMapper userMapper;
    private final JwtUtils jwtUtils;
    private final StringRedisTemplate redisTemplate;
    private final RedisTokenBlacklistChecker tokenBlacklist;
    private final PasswordPolicy passwordPolicy;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private AuditService auditService;

    /**
     * Redis 不可用时的本地兜底登录失败计数（key=用户名）。
     * 仅在读取 Redis 抛异常时才会被用于判定锁定，正常路径完全依赖 Redis。
     */
    private final Map<String, long[]> localFailCounter = new ConcurrentHashMap<>();

    /**
     * 用户登录
     * @param dto 登录请求参数
     * @return 登录结果（包含Token）
     */
    public Result<Map<String, Object>> login(LoginDTO dto) {
        String username = dto.getUsername();
        // 检查账户是否被锁定
        if (isAccountLocked(username)) {
            auditLogin(username, null, "DENIED", "account_locked");
            throw new BizException(ErrorCode.USER_LOCKED);
        }

        // 根据用户名查询用户
        User user = userMapper.selectByUsername(username);
        if (user == null) {
            // 与「密码错误」保持完全一致的失败处理：等时 BCrypt + 失败计数 + 同一错误码/文案
            passwordEncoder.matches(dto.getPassword(), DUMMY_PASSWORD_HASH);
            recordLoginFail(username);
            auditLogin(username, null, "FAILURE", "unknown_user");
            throw new BizException(ErrorCode.USER_PASSWORD_ERROR.getCode(), GENERIC_LOGIN_ERROR);
        }

        // 已离职/禁用账号（status != 1）与密码错误保持同一响应，避免枚举账号状态
        if (user.getStatus() != null && user.getStatus() != 1) {
            passwordEncoder.matches(dto.getPassword(), DUMMY_PASSWORD_HASH);
            log.warn("禁用账号尝试登录 - 用户名: {}", username);
            recordLoginFail(username);
            auditLogin(username, user.getId(), "FAILURE", "account_disabled");
            throw new BizException(ErrorCode.USER_PASSWORD_ERROR.getCode(), GENERIC_LOGIN_ERROR);
        }

        // 验证密码（统一使用 BCrypt，数据库不应存在明文密码）
        String storedPassword = user.getPassword();
        String inputPassword = dto.getPassword();
        boolean matched = storedPassword != null && passwordEncoder.matches(inputPassword, storedPassword);

        if (!matched) {
            log.warn("密码验证失败 - 用户名: {}", username);
            recordLoginFail(username);
            auditLogin(username, user.getId(), "FAILURE", "bad_password");
            throw new BizException(ErrorCode.USER_PASSWORD_ERROR.getCode(), GENERIC_LOGIN_ERROR);
        }
        // 登录成功，清除失败计数
        clearLoginFail(username);
        auditLogin(username, user.getId(), "SUCCESS", "password");

        // 生成Token
        Map<String, Object> claims = new HashMap<>();
        claims.put("role", user.getRole());
        claims.put("tokenVersion", user.getTokenVersion() == null ? 0 : user.getTokenVersion());
        String token = jwtUtils.generateToken(user.getId(), user.getUsername(), claims);

        // 返回结果
        Map<String, Object> result = new HashMap<>();
        result.put("token", token);
        result.put("userId", user.getId());
        result.put("username", user.getUsername());
        result.put("role", user.getRole());
        return Result.ok(result);
    }

    /**
     * 用户登出：将当前Token加入黑名单，使其立即失效
     * @param token JWT令牌
     */
    public void logout(String token) {
        tokenBlacklist.blacklist(stripBearer(token));
        if (auditService != null) {
            Long userId = UserContext.getUserId();
            auditService.record("auth.logout", "user", userId == null ? null : String.valueOf(userId),
                    "SUCCESS", Map.of());
        }
    }

    private void auditLogin(String username, Long userId, String result, String reason) {
        if (auditService == null) {
            return;
        }
        auditService.record("auth.login", userId, username, userId == null ? "ANONYMOUS" : "USER",
                "user", userId == null ? username : String.valueOf(userId), result,
                Map.of("reason", reason == null ? "" : reason), null);
    }

    /** 兼容 controller 传入裸 token 或带 "Bearer " 前缀的旧调用方式（大小写不敏感、带 trim） */
    private String stripBearer(String token) {
        if (token == null) {
            return null;
        }
        String trimmed = token.trim();
        if (trimmed.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return trimmed.substring(7).trim();
        }
        return trimmed;
    }

    /**
     * 检查账户是否被锁定。
     *
     * <p>正常情况以 Redis 计数为准；<b>Redis 不可用时降级</b>为本地兜底计数，
     * 兜底计数同样失效（返回未锁定）时会输出 WARN——降级不会静默发生。
     * 配合网关的登录限流（RequestRateLimiter）构成第二道防线。</p>
     */
    private boolean isAccountLocked(String username) {
        if (username == null) {
            return false;
        }
        try {
            String count = redisTemplate.opsForValue().get(LOGIN_FAIL_KEY + username);
            return count != null && Integer.parseInt(count) >= LOGIN_FAIL_LIMIT;
        } catch (Exception e) {
            // Redis 不可用：降级为查本地兜底计数，并显式告警
            log.warn("查询登录失败计数失败（Redis 不可用，降级为本地计数，防暴力破解能力下降）: {}", e.getMessage());
            return isLocallyLocked(username);
        }
    }

    /**
     * 记录一次登录失败（Redis 为主计数，本地计数作为 Redis 宕机时的兜底）
     */
    private void recordLoginFail(String username) {
        if (username == null) {
            return;
        }
        bumpLocalCounter(username);
        try {
            String key = LOGIN_FAIL_KEY + username;
            Boolean created = redisTemplate.opsForValue().setIfAbsent(key, "1", Duration.ofSeconds(LOGIN_LOCK_SECONDS));
            if (Boolean.TRUE.equals(created)) {
                return;
            }
            Long count = redisTemplate.opsForValue().increment(key);
            if (count != null && count >= LOGIN_FAIL_LIMIT) {
                log.warn("用户 {} 登录失败次数达到 {}，账户已锁定{}分钟", username, count, LOGIN_LOCK_SECONDS / 60);
            }
        } catch (Exception e) {
            log.warn("记录登录失败次数失败（Redis 不可用，已改用本地兜底计数）: {}", e.getMessage());
        }
    }

    /**
     * 登录成功时清除失败计数
     */
    private void clearLoginFail(String username) {
        if (username == null) {
            return;
        }
        localFailCounter.remove(username);
        try {
            redisTemplate.delete(LOGIN_FAIL_KEY + username);
        } catch (Exception e) {
            log.warn("清除登录失败计数失败: {}", e.getMessage());
        }
    }

    /** 本地兜底计数自增，返回当前次数 */
    private long bumpLocalCounter(String username) {
        long now = System.currentTimeMillis();
        if (localFailCounter.size() >= LOCAL_FAIL_CACHE_MAX) {
            localFailCounter.entrySet()
                    .removeIf(e -> e.getValue()[1] <= now);
            if (localFailCounter.size() >= LOCAL_FAIL_CACHE_MAX) {
                log.warn("本地登录失败计数达到上限 {}，清空以释放内存", LOCAL_FAIL_CACHE_MAX);
                localFailCounter.clear();
            }
        }
        long[] slot = localFailCounter.computeIfAbsent(username, k -> new long[]{0, now + LOGIN_LOCK_SECONDS * 1000});
        return ++slot[0];
    }

    /** 本地兜底计数是否已达锁定阈值 */
    private boolean isLocallyLocked(String username) {
        long[] slot = localFailCounter.get(username);
        if (slot == null) {
            return false;
        }
        if (slot[1] <= System.currentTimeMillis()) {
            localFailCounter.remove(username, slot);
            return false;
        }
        return slot[0] >= LOGIN_FAIL_LIMIT;
    }

    /**
     * 用户注册。
     *
     * <p>{@code /auth/register} 是公开接口（网关白名单内，仅有 IP 限流），因此：</p>
     * <ul>
     *     <li>先做服务端<b>密码强度校验</b>（{@link PasswordPolicy}），弱口令直接拒绝；</li>
     *     <li>用户名重复时<b>不</b>返回「用户名已存在」，只写服务端日志后按成功返回，
     *         避免接口被用于枚举系统内已有账号。</li>
     * </ul>
     *
     * @param dto 注册请求参数
     * @return true=新用户已创建；false=用户名已被占用（对外表现一致）
     */
    public boolean register(RegisterDTO dto) {
        // 1) 先校验密码强度：无论用户名是否存在，弱密码都不被接受
        String violation = passwordPolicy.violationReason(dto.getPassword());
        if (violation != null) {
            log.warn("注册请求密码强度不足: {}", violation);
            throw new BizException(ErrorCode.PARAM_ERROR.getCode(), violation);
        }
        // 2) 再查用户名；重复时不暴露差异
        User existUser = userMapper.selectByUsername(dto.getUsername());
        if (existUser != null) {
            log.info("注册请求：用户名已存在，忽略本次请求（对外返回与成功一致，防用户名枚举）");
            return false;
        }
        // 创建新用户 (密码BCrypt加密)
        User user = new User();
        user.setUsername(dto.getUsername());
        user.setPassword(passwordEncoder.encode(dto.getPassword()));
        user.setRealName(dto.getRealName());
        user.setPhone(dto.getPhone());
        user.setEmail(dto.getEmail());
        user.setStatus(1);
        user.setRole("USER");
        user.setRoleId(userMapper.selectRoleIdByCode("USER"));
        user.setTokenVersion(0);
        userMapper.insert(user);
        log.info("新用户注册成功: username={}", user.getUsername());
        return true;
    }

    /**
     * 根据用户ID获取用户信息
     * @param userId 用户ID
     * @return 用户信息
     */
    public User getUserInfo(Long userId) {
        return userMapper.selectById(userId);
    }

    /**
     * 根据Token获取用户信息
     * @param token JWT令牌
     * @return 用户信息
     */
    public User getUserInfoFromToken(String token) {
        try {
            // 解析Token获取用户ID
            Long userId = jwtUtils.getUserId(stripBearer(token));
            User user = userMapper.selectById(userId);
            if (user != null) {
                // 双保险：即使序列化注解被误改，也不返回密码哈希
                user.setPassword(null);
            }
            return user;
        } catch (Exception e) {
            log.error("解析Token失败", e);
            throw new BizException(ErrorCode.TOKEN_INVALID);
        }
    }

    /**
     * 更新用户个人资料
     * @param token JWT令牌
     * @param dto 更新内容
     */
    @Transactional
    public void updateUserProfile(String token, UpdateUserDTO dto) {
        Long userId = jwtUtils.getUserId(stripBearer(token));
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(ErrorCode.USER_NOT_FOUND);
        }
        // 更新字段
        if (dto.getRealName() != null) {
            user.setRealName(dto.getRealName());
        }
        if (dto.getNickname() != null) {
            user.setNickname(dto.getNickname());
        }
        if (dto.getPhone() != null) {
            user.setPhone(dto.getPhone());
        }
        if (dto.getEmail() != null) {
            user.setEmail(dto.getEmail());
        }
        if (dto.getAvatar() != null) {
            user.setAvatar(dto.getAvatar());
        }
        if (dto.getDepartment() != null) {
            user.setDepartment(dto.getDepartment());
        }
        if (dto.getPosition() != null) {
            user.setPosition(dto.getPosition());
        }
        userMapper.updateById(user);
        log.info("用户 {} 更新个人资料成功", user.getUsername());
    }

    /**
     * 修改密码
     * @param token JWT令牌
     * @param dto 密码修改内容
     */
    @Transactional
    public void changePassword(String token, UpdatePasswordDTO dto) {
        Long userId = jwtUtils.getUserId(stripBearer(token));
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(ErrorCode.USER_NOT_FOUND);
        }
        // 验证当前密码
        if (!passwordEncoder.matches(dto.getOldPassword(), user.getPassword())) {
            throw new BizException(ErrorCode.USER_PASSWORD_ERROR.getCode(), "当前密码错误");
        }
        // 验证新密码和确认密码
        if (!dto.getNewPassword().equals(dto.getConfirmPassword())) {
            throw new BizException(ErrorCode.PARAM_ERROR.getCode(), "两次输入的密码不一致");
        }
        // 新密码同样走服务端强度校验，避免注册口的策略被「改密」绕过
        String violation = passwordPolicy.violationReason(dto.getNewPassword());
        if (violation != null) {
            throw new BizException(ErrorCode.PARAM_ERROR.getCode(), violation);
        }
        // 更新密码并递增 Token 版本号，使该用户所有已签发 Token 立即失效
        user.setPassword(passwordEncoder.encode(dto.getNewPassword()));
        user.setTokenVersion((user.getTokenVersion() == null ? 0 : user.getTokenVersion()) + 1);
        userMapper.updateById(user);
        // 同时将当前Token加入黑名单（双重保险）
        logout(token);
        log.info("用户 {} 修改密码成功，已吊销其全部旧 Token", user.getUsername());
        if (auditService != null) {
            auditService.record("auth.password.change", "user", String.valueOf(userId), "SUCCESS", Map.of());
        }
    }

    public Map<String, Object> getSettings(String token) {
        Long userId = jwtUtils.getUserId(stripBearer(token));
        User user = userMapper.selectById(userId);
        if (user == null) throw new BizException(ErrorCode.USER_NOT_FOUND);
        Map<String, Object> settings = new HashMap<>();
        if (user.getSettings() != null && !user.getSettings().isEmpty()) {
            try {
                com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
                Map<String, Object> parsed = mapper.readValue(user.getSettings(), HashMap.class);
                if (parsed != null) {
                    settings = parsed;
                }
            } catch (Exception e) {
                log.warn("读取设置失败: {}", e.getMessage());
            }
        }
        settings.putIfAbsent("compactMode", false);
        settings.putIfAbsent("animation", true);
        settings.putIfAbsent("autoRefresh", 30);
        settings.putIfAbsent("wsPush", true);
        settings.putIfAbsent("deviceAlarmNotify", true);
        settings.putIfAbsent("orderNotify", true);
        settings.putIfAbsent("qualityNotify", true);
        return settings;
    }

    @Transactional
    public void saveSettings(String token, Map<String, Object> settings) {
        Long userId = jwtUtils.getUserId(stripBearer(token));
        User user = userMapper.selectById(userId);
        if (user == null) throw new BizException(ErrorCode.USER_NOT_FOUND);
        try {
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            user.setSettings(mapper.writeValueAsString(settings));
            userMapper.updateById(user);
            log.info("用户 {} 保存设置成功", user.getUsername());
        } catch (Exception e) {
            log.warn("保存设置失败: {}", e.getMessage());
            throw new BizException("保存设置失败，请稍后重试");
        }
    }
}
