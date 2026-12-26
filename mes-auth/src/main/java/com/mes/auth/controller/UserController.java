package com.mes.auth.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.mes.auth.dto.AssignRoleDTO;
import com.mes.auth.dto.UserCreateDTO;
import com.mes.auth.dto.UserUpdateDTO;
import com.mes.auth.entity.User;
import com.mes.auth.mapper.UserMapper;
import com.mes.auth.security.PasswordPolicy;
import com.mes.common.result.Result;
import com.mes.common.security.PermissionService;
import com.mes.common.security.RequirePermission;
import com.mes.common.security.RequireRole;
import com.mes.common.security.UserContext;
import com.mes.common.service.AuditService;
import com.mes.common.entity.SysUserPermission;
import com.mes.common.mapper.SysUserPermissionMapper;
import com.mes.common.mapper.PermissionMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 用户管理接口（仅管理员）
 */
@Slf4j
@RestController
@RequestMapping("/auth/user")
@RequiredArgsConstructor
@Tag(name = "用户管理", description = "用户CRUD接口")
@RequireRole("ADMIN")
@RequirePermission("user:manage")
public class UserController {

    private final UserMapper userMapper;
    private final PermissionService permissionService;
    private final PasswordPolicy passwordPolicy;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private AuditService auditService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private SysUserPermissionMapper sysUserPermissionMapper;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private PermissionMapper permissionMapper;

    /**
     * 获取用户列表
     */
    @GetMapping("/list")
    @Operation(summary = "获取用户列表")
    public Result<List<User>> list() {
        List<User> users = userMapper.selectList(
            new LambdaQueryWrapper<User>()
                .orderByDesc(User::getCreateTime)
        );

        for (User user : users) {
            user.setPassword(null);
        }

        return Result.ok(users);
    }

    /**
     * 获取用户详情
     */
    @GetMapping("/{id}")
    @Operation(summary = "获取用户详情")
    public Result<User> getById(@PathVariable Long id) {
        User user = userMapper.selectById(id);
        if (user == null) {
            return Result.fail(404, "用户不存在");
        }
        user.setPassword(null);
        return Result.ok(user);
    }

    /**
     * 创建用户
     */
    @PostMapping
    @Operation(summary = "创建用户")
    public Result<Void> create(@Valid @RequestBody UserCreateDTO dto) {
        if (userMapper.selectByUsername(dto.getUsername()) != null) {
            return Result.fail(400, "用户名已存在");
        }
        String violation = passwordPolicy.violationReason(dto.getPassword());
        if (violation != null) {
            return Result.fail(400, violation);
        }
        String roleCode = StringUtils.hasText(dto.getRole()) ? dto.getRole().trim() : "USER";
        Long roleId = userMapper.selectRoleIdByCode(roleCode);
        if (roleId == null) {
            return Result.fail(400, "角色不存在: " + roleCode);
        }

        User user = new User();
        user.setUsername(dto.getUsername().trim());
        user.setPassword(passwordEncoder.encode(dto.getPassword()));
        user.setRealName(dto.getRealName());
        user.setNickname(dto.getNickname());
        user.setPhone(dto.getPhone());
        user.setEmail(dto.getEmail());
        user.setAvatar(dto.getAvatar());
        user.setEmployeeNo(dto.getEmployeeNo());
        user.setDepartment(dto.getDepartment());
        user.setPosition(dto.getPosition());
        user.setManagerId(dto.getManagerId());
        user.setHireDate(dto.getHireDate());
        user.setStatus(dto.getStatus() == null ? 1 : dto.getStatus());
        user.setRole(roleCode);
        user.setRoleId(roleId);
        user.setTokenVersion(0);
        userMapper.insert(user);
        log.info("管理员 {} 创建用户 {} (role={})", UserContext.getUserId(), user.getUsername(), roleCode);
        if (auditService != null) {
            auditService.record("user.create", "user", String.valueOf(user.getId()), "SUCCESS",
                    java.util.Map.of("username", user.getUsername(), "role", roleCode));
        }
        return Result.ok();
    }

    /**
     * 更新用户
     */
    @PutMapping("/{id}")
    @Operation(summary = "更新用户")
    public Result<Void> update(@PathVariable Long id, @Valid @RequestBody UserUpdateDTO dto) {
        User existing = userMapper.selectById(id);
        if (existing == null) {
            return Result.fail(404, "用户不存在");
        }

        boolean revokeTokens = false;
        if (dto.getRealName() != null) existing.setRealName(dto.getRealName());
        if (dto.getNickname() != null) existing.setNickname(dto.getNickname());
        if (dto.getPhone() != null) existing.setPhone(dto.getPhone());
        if (dto.getEmail() != null) existing.setEmail(dto.getEmail());
        if (dto.getAvatar() != null) existing.setAvatar(dto.getAvatar());
        if (dto.getEmployeeNo() != null) existing.setEmployeeNo(dto.getEmployeeNo());
        if (dto.getDepartment() != null) existing.setDepartment(dto.getDepartment());
        if (dto.getPosition() != null) existing.setPosition(dto.getPosition());
        if (dto.getManagerId() != null) existing.setManagerId(dto.getManagerId());
        if (dto.getHireDate() != null) existing.setHireDate(dto.getHireDate());

        if (dto.getStatus() != null && !dto.getStatus().equals(existing.getStatus())) {
            existing.setStatus(dto.getStatus());
            if (dto.getStatus() != 1) {
                revokeTokens = true;
            }
        }

        if (StringUtils.hasText(dto.getRole())) {
            String roleCode = dto.getRole().trim();
            if (!roleCode.equals(existing.getRole())) {
                Long roleId = userMapper.selectRoleIdByCode(roleCode);
                if (roleId == null) {
                    return Result.fail(400, "角色不存在: " + roleCode);
                }
                existing.setRole(roleCode);
                existing.setRoleId(roleId);
                revokeTokens = true;
            }
        }

        if (StringUtils.hasText(dto.getPassword())) {
            String violation = passwordPolicy.violationReason(dto.getPassword());
            if (violation != null) {
                return Result.fail(400, violation);
            }
            existing.setPassword(passwordEncoder.encode(dto.getPassword()));
            revokeTokens = true;
        }

        if (revokeTokens) {
            existing.setTokenVersion((existing.getTokenVersion() == null ? 0 : existing.getTokenVersion()) + 1);
        }
        userMapper.updateById(existing);
        permissionService.evict(id);
        log.info("管理员 {} 更新用户 {}（角色/状态/密码变更时已吊销旧 Token={}）",
                UserContext.getUserId(), id, revokeTokens);
        return Result.ok();
    }

    /**
     * 删除用户
     */
    @DeleteMapping("/{id}")
    @Operation(summary = "删除用户")
    public Result<Void> delete(@PathVariable Long id) {
        if (id.equals(UserContext.getUserId())) {
            return Result.fail(400, "不能删除当前登录账号");
        }
        userMapper.deleteById(id);
        permissionService.evict(id);
        log.info("管理员 {} 删除用户 {}", UserContext.getUserId(), id);
        if (auditService != null) {
            auditService.record("user.delete", "user", String.valueOf(id), "SUCCESS", java.util.Map.of());
        }
        return Result.ok();
    }

    /**
     * 分配角色
     */
    @PutMapping("/{id}/role")
    @Operation(summary = "分配角色")
    public Result<Void> assignRole(@PathVariable Long id, @Valid @RequestBody AssignRoleDTO dto) {
        User existingUser = userMapper.selectById(id);
        if (existingUser == null) {
            return Result.fail(404, "用户不存在");
        }
        String roleCode = dto.getRole().trim();
        Long roleId = userMapper.selectRoleIdByCode(roleCode);
        if (roleId == null) {
            return Result.fail(400, "角色不存在: " + roleCode);
        }
        existingUser.setRole(roleCode);
        existingUser.setRoleId(roleId);
        existingUser.setTokenVersion((existingUser.getTokenVersion() == null ? 0 : existingUser.getTokenVersion()) + 1);
        userMapper.updateById(existingUser);
        // 角色变更后立即清除该用户的权限缓存并吊销旧 Token
        permissionService.evict(id);
        log.info("管理员 {} 将用户 {} 角色变更为 {}", UserContext.getUserId(), id, roleCode);
        if (auditService != null) {
            auditService.record("user.role.assign", "user", String.valueOf(id), "SUCCESS",
                    java.util.Map.of("role", roleCode));
        }
        return Result.ok();
    }

    @GetMapping("/{id}/permissions")
    @Operation(summary = "查询用户权限覆盖策略")
    public Result<List<SysUserPermission>> listPermissionOverrides(@PathVariable Long id) {
        if (sysUserPermissionMapper == null) {
            return Result.ok(List.of());
        }
        List<SysUserPermission> list = sysUserPermissionMapper.selectList(
                new LambdaQueryWrapper<SysUserPermission>()
                        .eq(SysUserPermission::getUserId, id)
                        .orderByAsc(SysUserPermission::getPermissionCode));
        return Result.ok(list);
    }

    @PutMapping("/{id}/permissions")
    @Operation(summary = "设置用户权限覆盖策略（ALLOW / DENY）")
    public Result<Void> savePermissionOverrides(@PathVariable Long id,
                                                @Valid @RequestBody com.mes.auth.dto.UserPermissionPolicyDTO dto) {
        if (sysUserPermissionMapper == null) {
            return Result.fail(503, "权限策略存储未配置");
        }
        User user = userMapper.selectById(id);
        if (user == null) {
            return Result.fail(404, "用户不存在");
        }
        List<com.mes.auth.dto.UserPermissionPolicyDTO.OverrideItem> items =
                dto == null || dto.getOverrides() == null ? List.of() : dto.getOverrides();
        java.util.Set<String> validCodes = new java.util.HashSet<>();
        if (permissionMapper != null) {
            permissionMapper.selectList(null).forEach(p -> {
                if (p != null && p.getPermissionCode() != null) {
                    validCodes.add(p.getPermissionCode());
                }
            });
        }
        List<SysUserPermission> toSave = new java.util.ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (com.mes.auth.dto.UserPermissionPolicyDTO.OverrideItem item : items) {
            String code = item.getPermissionCode() == null ? "" : item.getPermissionCode().trim();
            if (code.isEmpty() || !seen.add(code)) {
                continue;
            }
            if (!validCodes.isEmpty() && !validCodes.contains(code)) {
                return Result.fail(400, "权限码不存在: " + code);
            }
            SysUserPermission override = new SysUserPermission();
            override.setUserId(id);
            override.setPermissionCode(code);
            override.setEffect(item.getEffect().toUpperCase());
            override.setRemark(item.getRemark());
            override.setCreateBy(UserContext.getUserId());
            toSave.add(override);
        }
        sysUserPermissionMapper.delete(new LambdaQueryWrapper<SysUserPermission>()
                .eq(SysUserPermission::getUserId, id));
        for (SysUserPermission override : toSave) {
            sysUserPermissionMapper.insert(override);
        }
        permissionService.evict(id);
        if (auditService != null) {
            auditService.record("user.permissions.update", "user", String.valueOf(id), "SUCCESS",
                    java.util.Map.of("count", String.valueOf(toSave.size())));
        }
        return Result.ok();
    }
}
