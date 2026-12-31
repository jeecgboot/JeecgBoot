package org.jeecg.test.security;

import org.jeecg.common.exception.JeecgSqlInjectionException;
import org.jeecg.common.system.query.QueryGenerator;
import org.jeecg.common.system.util.JeecgDataAutorUtils;
import org.jeecg.common.system.vo.SysPermissionDataRuleModel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mockStatic;

/**
 * 【issue/9951】QueryGenerator.installAuthJdbc 未做 SQL 注入过滤 — 回归测试
 *
 * installMplus / installAuthMplus 已对自定义 SQL 规则调用
 * SqlInjectionUtil.filterContent（#9434），但 installAuthJdbc 的
 * 自定义 SQL 分支与字段规则分支都没有过滤，规则值中由
 * X-Tenant-Id 请求头解析出的内容可直接拼入 WHERE 子句。
 */
@ExtendWith(PrintTestResultExtension.class)
public class Issue9951_InstallAuthJdbcSqlInjectionTest {

    public static class Demo {
        private String tenantId;

        public String getTenantId() {
            return tenantId;
        }

        public void setTenantId(String tenantId) {
            this.tenantId = tenantId;
        }
    }

    private SysPermissionDataRuleModel rule(String column, String conditions, String value) {
        SysPermissionDataRuleModel rule = new SysPermissionDataRuleModel();
        rule.setId("1");
        rule.setRuleColumn(column);
        rule.setRuleConditions(conditions);
        rule.setRuleValue(value);
        return rule;
    }

    private String installAuthJdbc(SysPermissionDataRuleModel rule) {
        try (MockedStatic<JeecgDataAutorUtils> mocked = mockStatic(JeecgDataAutorUtils.class)) {
            mocked.when(JeecgDataAutorUtils::loadDataSearchConditon)
                    .thenReturn(Collections.singletonList(rule));
            return QueryGenerator.installAuthJdbc(Demo.class);
        }
    }

    @Test
    @DisplayName("自定义 SQL 规则含注入关键词应被拦截")
    void sqlRulesBranchBlocked() {
        SysPermissionDataRuleModel rule = rule("tenant_id", "ext", "tenant_id = 'x' or '1'='1'");
        assertThrows(JeecgSqlInjectionException.class, () -> installAuthJdbc(rule));
    }

    @Test
    @DisplayName("字段规则值含注入关键词应被拦截")
    void fieldRuleBranchBlocked() {
        SysPermissionDataRuleModel rule = rule("tenantId", "eq", "x' or '1'='1");
        assertThrows(JeecgSqlInjectionException.class, () -> installAuthJdbc(rule));
    }

    @Test
    @DisplayName("字段规则值中的单引号应转义，不能逃逸字符串字面量")
    void fieldRuleQuoteEscaped() {
        SysPermissionDataRuleModel rule = rule("tenantId", "eq", "a'b");
        assertEquals(" and tenant_id = 'a''b' ", installAuthJdbc(rule));
    }

    @Test
    @DisplayName("正常字段规则不受影响")
    void normalFieldRuleUnaffected() {
        SysPermissionDataRuleModel rule = rule("tenantId", "eq", "1001");
        assertEquals(" and tenant_id = '1001' ", installAuthJdbc(rule));
    }

    @Test
    @DisplayName("正常自定义 SQL 规则不受影响")
    void normalSqlRuleUnaffected() {
        SysPermissionDataRuleModel rule = rule("tenant_id", "ext", "tenant_id = '1001'");
        assertEquals(" and tenant_id = '1001'", installAuthJdbc(rule));
    }
}
