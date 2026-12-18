package com.mes.auth.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.mes.common.entity.Menu;
import com.mes.common.mapper.MenuMapper;
import com.mes.common.result.Result;
import com.mes.common.security.PermissionService;
import com.mes.common.security.RequireRole;
import com.mes.common.security.UserContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 菜单管理控制器
 */
@RestController
@RequestMapping("/auth/menu")
@RequiredArgsConstructor
@Tag(name = "菜单管理", description = "菜单管理接口")
public class MenuController {

    private final MenuMapper menuMapper;
    private final PermissionService permissionService;

    /**
     * 获取当前用户菜单（按角色权限码过滤，ADMIN 全量）
     */
    @GetMapping("/user")
    @Operation(summary = "获取当前用户菜单")
    public Result<List<Menu>> userMenus() {
        List<Menu> allMenus = menuMapper.selectList(
            new LambdaQueryWrapper<Menu>()
                .eq(Menu::getStatus, 1)
                .orderByAsc(Menu::getSort)
        );

        if (UserContext.isAuthenticated() && !"ADMIN".equalsIgnoreCase(UserContext.getRole())) {
            Set<String> allowed = permissionService.permissionsOf(UserContext.getUserId());
            // 1) 先按权限码过滤出用户真正可见的菜单
            Set<Long> visibleIds = allMenus.stream()
                    .filter(m -> allowed.contains(m.getMenuCode()))
                    .map(Menu::getId)
                    .collect(Collectors.toSet());
            // 2) 收集这些菜单的父级 ID
            Set<Long> parentIds = allMenus.stream()
                    .filter(m -> visibleIds.contains(m.getId()))
                    .map(Menu::getParentId)
                    .filter(p -> p != null && p > 0 && !visibleIds.contains(p))
                    .collect(Collectors.toSet());
            // 3) 用「可见菜单 ∪ 其父级」一次性回查。
            //    注意：父级只用于补齐树形结构，不再按权限码过滤（否则父菜单若未单独授权会整棵丢失），
            //    也绝不覆盖掉已过滤的结果（历史实现把 allMenus 整体替换成父级，导致非 ADMIN 菜单树只剩父节点）。
            Set<Long> queryIds = new LinkedHashSet<>(visibleIds);
            queryIds.addAll(parentIds);
            if (queryIds.isEmpty()) {
                allMenus = List.of();
            } else {
                allMenus = menuMapper.selectList(
                        new LambdaQueryWrapper<Menu>()
                                .eq(Menu::getStatus, 1)
                                .in(Menu::getId, queryIds)
                                .orderByAsc(Menu::getSort)
                );
            }
        }

        List<Menu> topMenus = allMenus.stream()
            .filter(m -> m.getParentId() == null || m.getParentId() == 0)
            .collect(Collectors.toList());
        
        for (Menu menu : topMenus) {
            List<Menu> children = allMenus.stream()
                .filter(m -> menu.getId().equals(m.getParentId()))
                .collect(Collectors.toList());
            if (!children.isEmpty()) {
                menu.setChildren(children);
            }
        }
        
        return Result.ok(topMenus);
    }

    /**
     * 获取所有菜单列表（管理员）
     */
    @GetMapping("/list")
    @Operation(summary = "获取所有菜单")
    @RequireRole("ADMIN")
    public Result<List<Menu>> list() {
        List<Menu> menus = menuMapper.selectList(
            new LambdaQueryWrapper<Menu>()
                .orderByAsc(Menu::getSort)
        );
        return Result.ok(menus);
    }
    
    /**
     * 根据角色ID获取菜单
     */
    @GetMapping("/role/{roleId}")
    @Operation(summary = "根据角色获取菜单")
    @RequireRole("ADMIN")
    public Result<List<Menu>> roleMenus(@PathVariable Long roleId) {
        List<Menu> menus = menuMapper.selectList(
            new LambdaQueryWrapper<Menu>()
                .eq(Menu::getStatus, 1)
                .orderByAsc(Menu::getSort)
        );
        
        List<Menu> topMenus = menus.stream()
            .filter(m -> m.getParentId() == null || m.getParentId() == 0)
            .collect(Collectors.toList());
        
        for (Menu menu : topMenus) {
            List<Menu> children = menus.stream()
                .filter(m -> menu.getId().equals(m.getParentId()))
                .collect(Collectors.toList());
            if (!children.isEmpty()) {
                menu.setChildren(children);
            }
        }
        
        return Result.ok(topMenus);
    }

    /**
     * 创建菜单
     */
    @PostMapping
    @Operation(summary = "创建菜单")
    @RequireRole("ADMIN")
    public Result<Void> create(@RequestBody Menu menu) {
        menuMapper.insert(menu);
        return Result.ok();
    }

    /**
     * 更新菜单
     */
    @PutMapping
    @Operation(summary = "更新菜单")
    @RequireRole("ADMIN")
    public Result<Void> update(@RequestBody Menu menu) {
        menuMapper.updateById(menu);
        return Result.ok();
    }

    /**
     * 删除菜单
     */
    @DeleteMapping("/{id}")
    @Operation(summary = "删除菜单")
    @RequireRole("ADMIN")
    public Result<Void> delete(@PathVariable Long id) {
        menuMapper.deleteById(id);
        return Result.ok();
    }
}
