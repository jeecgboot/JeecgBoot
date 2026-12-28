package org.jeecg.modules.system.rule;

import com.alibaba.fastjson.JSONObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * OrderNumberRule 迁移到 commons-lang3 后，随机数范围与原 nextInt(90) + 10 保持一致（[10, 99]，恒为两位数）。
 */
@DisplayName("订单号填值规则（commons-lang3）")
class OrderNumberRuleTest {

    @Test
    @DisplayName("生成的前缀与时间戳格式不变，随机后缀为 [10, 99]")
    void generatesTwoDigitRandomSuffix() {
        OrderNumberRule rule = new OrderNumberRule();
        JSONObject params = new JSONObject();
        params.put("prefix", "CN");
        JSONObject formData = new JSONObject();
        formData.put("name", "demo");

        for (int i = 0; i < 500; i++) {
            String value = String.valueOf(rule.execute(params, formData));
            assertTrue(value.matches("CN\\d{16}demo"), "unexpected value: " + value);
            int random = Integer.parseInt(value.substring(16, 18));
            assertTrue(random >= 10 && random <= 99, "random out of range: " + random);
        }
    }

    @Test
    @DisplayName("未配置前缀且无附加名称时仍生成两位随机后缀")
    void suffixIsAlwaysTwoDigits() {
        OrderNumberRule rule = new OrderNumberRule();
        JSONObject params = new JSONObject();
        JSONObject formData = new JSONObject();

        for (int i = 0; i < 500; i++) {
            String value = String.valueOf(rule.execute(params, formData));
            assertTrue(value.matches("CN\\d{16}"), "unexpected value: " + value);
            int random = Integer.parseInt(value.substring(16));
            assertTrue(random >= 10 && random <= 99, "random out of range: " + random);
        }
    }
}
