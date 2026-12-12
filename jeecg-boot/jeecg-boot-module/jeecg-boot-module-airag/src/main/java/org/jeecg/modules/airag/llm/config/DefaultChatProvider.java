package org.jeecg.modules.airag.llm.config;

import org.jeecg.ai.factory.AiModelFactory;
import org.jeecg.ai.prop.AiChatProperties;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.net.URI;

/**
 * 默认模型由 starter 从 AiChatProperties 取回供应商。未指定时它默认走 OPENAI，
 * 该分支不会处理 DeepSeek 的 returnThinking 和 sendThinking 参数。
 */
@Component
class DefaultChatProvider implements BeanPostProcessor {

    private final Environment environment;

    DefaultChatProvider(Environment environment) {
        this.environment = environment;
    }

    @Override
    public Object postProcessBeforeInitialization(Object bean, String beanName) {
        if (bean instanceof AiChatProperties chat
                && !environment.containsProperty(AiChatProperties.PREFIX + ".provider")
                && isDeepSeekEndpoint(chat.getApiHost())) {
            chat.setProvider(AiModelFactory.AIMODEL_TYPE_DEEPSEEK);
        }
        return bean;
    }

    private static boolean isDeepSeekEndpoint(String apiHost) {
        try {
            return apiHost != null && "api.deepseek.com".equalsIgnoreCase(URI.create(apiHost).getHost());
        } catch (IllegalArgumentException ignored) {
            // 地址无效时保留 starter 的原有处理。
            return false;
        }
    }
}
