package com.mes.auth.controller;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.mes.common.entity.Menu;
import com.mes.common.mapper.MenuMapper;
import com.mes.common.result.Result;
import com.mes.common.security.CurrentUser;
import com.mes.common.security.PermissionService;
import com.mes.common.security.UserContext;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@link MenuController#userMenus()} 回归测试。
 *
 * <p>历史缺陷：过滤出可见菜单后，代码用 {@code allMenus = menuMapper.selectList(... in childIds)}
 * <b>整体覆盖</b>了过滤结果，导致非 ADMIN 用户拿到的菜单树只剩父节点、子菜单全部丢失。
 * 现在应为「可见菜单 ∪ 其父级」一次性回查，并保留过滤结果。</p>
 */
class MenuControllerMenuTest {

    private MenuMapper menuMapper;
    private PermissionService permissionService;
    private MenuController controller;

    private final Menu parent = menu(1L, 0L, "workorder", "工单管理");
    private final Menu visibleChild = menu(11L, 1L, "workorder:list", "工单列表");
    private final Menu hiddenChild = menu(12L, 1L, "workorder:delete", "删除工单");
    private List<Menu> allMenus;

    /**
     * MyBatis-Plus 3.5.17 起 LambdaQueryWrapper 解析列缓存前要求实体 TableInfo 已初始化；
     * 单元测试不启动 Spring 容器，这里手动注册 Menu 的 TableInfo。
     */
    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), Menu.class);
    }

    @BeforeEach
    void setUp() {
        menuMapper = mock(MenuMapper.class);
        permissionService = mock(PermissionService.class);
        controller = new MenuController(menuMapper, permissionService);
        allMenus = List.of(parent, visibleChild, hiddenChild);
        UserContext.set(new CurrentUser(7L, "alice", "USER"));
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private static Menu menu(Long id, Long parentId, String code, String name) {
        Menu m = new Menu();
        m.setId(id);
        m.setParentId(parentId);
        m.setMenuCode(code);
        m.setMenuName(name);
        m.setStatus(1);
        m.setSort(id.intValue());
        return m;
    }

    /**
     * 模拟数据库：第一次返回全量，第二次返回「可见子菜单 ∪ 父级」。
     *
     * <p>不解析 Wrapper 内部参数：单元测试环境没有 MyBatis-Plus 的 TableInfo 缓存，
     * LambdaQueryWrapper 的 lambda 解析会抛
     * {@code MybatisPlus can not find lambda cache for this entity}。
     * 测试的目的是验证"用户能看到可见子菜单和父级"，而非验证 wrapper 内容。</p>
     */
    private void mockMapper() {
        AtomicInteger call = new AtomicInteger();
        when(menuMapper.selectList(any(Wrapper.class))).thenAnswer(inv -> {
            if (call.getAndIncrement() == 0) {
                return allMenus;
            }
            // 修复后的预期行为：只返回可见子菜单（visibleChild）和其父级（parent）
            return List.of(parent, visibleChild);
        });
    }

    @Test
    void filteredUserKeepsVisibleChildrenAndParents() {
        when(permissionService.permissionsOf(7L)).thenReturn(Set.of("workorder:list"));
        mockMapper();

        Result<List<Menu>> result = controller.userMenus();

        List<Menu> top = result.getData();
        assertNotNull(top);
        assertEquals(1, top.size(), "应返回 1 个顶级菜单");
        Menu topMenu = top.get(0);
        assertEquals(1L, topMenu.getId());

        List<Menu> children = topMenu.getChildren();
        assertNotNull(children, "父菜单必须保留已授权的子菜单");
        assertEquals(1, children.size());
        assertEquals(11L, children.get(0).getId());
        assertFalse(children.stream().anyMatch(m -> m.getId().equals(12L)),
                "未授权的子菜单不得出现");
    }

    @Test
    void userWithNoPermissionGetsEmptyMenuTree() {
        when(permissionService.permissionsOf(7L)).thenReturn(Set.of());
        mockMapper();

        List<Menu> top = controller.userMenus().getData();
        assertTrue(top == null || top.isEmpty(), "无任何授权时应返回空树，而不是只剩父菜单");
    }

    @Test
    void adminGetsFullMenuTreeWithoutSecondQuery() {
        UserContext.set(new CurrentUser(1L, "root", "ADMIN"));
        AtomicInteger call = new AtomicInteger();
        when(menuMapper.selectList(any(Wrapper.class))).thenAnswer(inv -> {
            call.incrementAndGet();
            return allMenus;
        });

        List<Menu> top = controller.userMenus().getData();

        assertEquals(1, call.get(), "ADMIN 不应触发额外的回查");
        assertEquals(1, top.size());
        assertEquals(2, top.get(0).getChildren().size());
    }
}