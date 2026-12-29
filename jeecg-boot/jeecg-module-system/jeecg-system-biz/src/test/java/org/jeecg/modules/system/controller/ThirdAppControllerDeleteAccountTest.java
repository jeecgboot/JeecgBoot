package org.jeecg.modules.system.controller;

import org.apache.shiro.SecurityUtils;
import org.apache.shiro.subject.Subject;
import org.jeecg.common.api.vo.Result;
import org.jeecg.common.exception.JeecgBootBizTipException;
import org.jeecg.common.system.vo.LoginUser;
import org.jeecg.modules.system.entity.SysThirdAccount;
import org.jeecg.modules.system.service.ISysTenantPackService;
import org.jeecg.modules.system.service.ISysThirdAccountService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 【issues/9950】deleteThirdAccount 的归属校验必须基于数据库中实际要删除的绑定记录，
 * 而不是请求体里的 sysUserId（调用方可控）。
 * <p>
 * 同时必须保留“企业微信绑定管理”页面由管理员为其他用户解绑的既有能力：
 * 前端该页面调用 deleteThirdAccount({id: 他人绑定id, sysUserId: 当前管理员id})。
 */
@DisplayName("第三方账号解绑的归属校验（issue #9950）")
class ThirdAppControllerDeleteAccountTest {

    private static final String ATTACKER = "attacker-id";
    private static final String VICTIM = "victim-id";

    private ISysThirdAccountService thirdAccountService;
    private ISysTenantPackService tenantPackService;
    private ThirdAppController controller;
    private MockedStatic<SecurityUtils> securityUtils;
    private Subject subject;

    @BeforeEach
    void setUp() {
        thirdAccountService = mock(ISysThirdAccountService.class);
        tenantPackService = mock(ISysTenantPackService.class);
        controller = new ThirdAppController();
        ReflectionTestUtils.setField(controller, "sysThirdAccountService", thirdAccountService);
        ReflectionTestUtils.setField(controller, "sysTenantPackService", tenantPackService);
        // 默认当前用户不是租户组织账户管理员；真正调用时该方法在无权限时抛异常
        doThrow(new JeecgBootBizTipException("not manager")).when(tenantPackService).izHaveManageUserAuth(anyString());

        LoginUser loginUser = new LoginUser();
        loginUser.setId(ATTACKER);
        subject = mock(Subject.class);
        when(subject.getPrincipal()).thenReturn(loginUser);
        securityUtils = mockStatic(SecurityUtils.class);
        securityUtils.when(SecurityUtils::getSubject).thenReturn(subject);
    }

    @AfterEach
    void tearDown() {
        securityUtils.close();
    }

    private SysThirdAccount binding(String id, String owner) {
        SysThirdAccount account = new SysThirdAccount();
        account.setId(id);
        account.setSysUserId(owner);
        account.setTenantId(1);
        return account;
    }

    @Test
    @DisplayName("请求体 sysUserId 填自己、id 填他人绑定时不能删除")
    void cannotDeleteOthersBindingBySpoofingSysUserId() {
        when(thirdAccountService.getById("victim-row")).thenReturn(binding("victim-row", VICTIM));
        SysThirdAccount request = binding("victim-row", ATTACKER);

        Result<String> result = controller.deleteThirdAccountById(request);

        assertFalse(result.isSuccess());
        verify(thirdAccountService, never()).removeById("victim-row");
    }

    @Test
    @DisplayName("请求体不传 sysUserId 也不能删除他人绑定")
    void cannotDeleteOthersBindingWithMissingSysUserId() {
        when(thirdAccountService.getById("victim-row")).thenReturn(binding("victim-row", VICTIM));
        SysThirdAccount request = new SysThirdAccount();
        request.setId("victim-row");

        Result<String> result = controller.deleteThirdAccountById(request);

        assertFalse(result.isSuccess());
        verify(thirdAccountService, never()).removeById("victim-row");
    }

    @Test
    @DisplayName("绑定记录属于当前用户时，即使请求体 sysUserId 不同也允许解绑")
    void canDeleteOwnBindingRegardlessOfRequestBody() {
        when(thirdAccountService.getById("own-row")).thenReturn(binding("own-row", ATTACKER));
        SysThirdAccount request = binding("own-row", VICTIM);

        Result<String> result = controller.deleteThirdAccountById(request);

        assertTrue(result.isSuccess());
        assertEquals("解绑成功", result.getMessage());
        verify(thirdAccountService).removeById("own-row");
    }

    @Test
    @DisplayName("绑定记录不存在时返回失败且不删除")
    void missingBindingIsNotDeleted() {
        when(thirdAccountService.getById("missing-row")).thenReturn(null);
        SysThirdAccount request = binding("missing-row", ATTACKER);

        Result<String> result = controller.deleteThirdAccountById(request);

        assertFalse(result.isSuccess());
        verify(thirdAccountService, never()).removeById("missing-row");
    }

    @Test
    @DisplayName("管理员仍可通过绑定管理页为其他用户解绑（原有管理功能）")
    void adminRoleCanUnbindOtherUsersBinding() {
        when(thirdAccountService.getById("victim-row")).thenReturn(binding("victim-row", VICTIM));
        when(subject.hasRole("admin")).thenReturn(true);
        // 绑定管理页前端当前传的是管理员自己的 id + 他人的绑定 id
        SysThirdAccount request = binding("victim-row", ATTACKER);

        Result<String> result = controller.deleteThirdAccountById(request);

        assertTrue(result.isSuccess());
        verify(thirdAccountService).removeById("victim-row");
    }

    @Test
    @DisplayName("拥有第三方配置编辑权限的用户可为其他用户解绑")
    void thirdConfigEditorCanUnbindOtherUsersBinding() {
        when(thirdAccountService.getById("victim-row")).thenReturn(binding("victim-row", VICTIM));
        when(subject.isPermitted("system:third:config:edit")).thenReturn(true);
        SysThirdAccount request = binding("victim-row", ATTACKER);

        Result<String> result = controller.deleteThirdAccountById(request);

        assertTrue(result.isSuccess());
        verify(thirdAccountService).removeById("victim-row");
    }

    @Test
    @DisplayName("本租户组织账户管理员可为其他用户解绑")
    void tenantOrgManagerCanUnbindOtherUsersBinding() {
        when(thirdAccountService.getById("victim-row")).thenReturn(binding("victim-row", VICTIM));
        doNothing().when(tenantPackService).izHaveManageUserAuth("1");
        SysThirdAccount request = binding("victim-row", ATTACKER);

        Result<String> result = controller.deleteThirdAccountById(request);

        assertTrue(result.isSuccess());
        verify(thirdAccountService).removeById("victim-row");
    }

    @Test
    @DisplayName("只有第三方配置查看权限的用户不能删除他人绑定")
    void queryOnlyUserCannotUnbindOtherUsersBinding() {
        when(thirdAccountService.getById("victim-row")).thenReturn(binding("victim-row", VICTIM));
        when(subject.isPermitted("system:third:config:query")).thenReturn(true);
        SysThirdAccount request = binding("victim-row", ATTACKER);

        Result<String> result = controller.deleteThirdAccountById(request);

        assertFalse(result.isSuccess());
        verify(thirdAccountService, never()).removeById("victim-row");
    }
}
