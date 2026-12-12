package org.jeecg.modules.airag.llm.config;

import org.jeecg.ai.prop.AiChatProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

class DefaultChatProviderTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(ChatConfiguration.class, DefaultChatProvider.class)
            .withPropertyValues("jeecg.ai-chat.model=deepseek-v4-flash");

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(AiChatProperties.class)
    static class ChatConfiguration {
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://api.deepseek.com", "https://api.deepseek.com/v1"})
    void usesDeepSeekThinkingSupportForDefaultChat(String apiHost) {
        context.withPropertyValues("jeecg.ai-chat.apiHost=" + apiHost)
                .run(ctx -> assertThat(ctx.getBean(AiChatProperties.class).getProvider()).isEqualTo("DEEPSEEK"));
    }

    @Test
    void explicitProviderTakesPrecedence() {
        context.withPropertyValues("jeecg.ai-chat.api-host=https://api.deepseek.com/v1",
                        "jeecg.ai-chat.provider=OPENAI")
                .run(ctx -> assertThat(ctx.getBean(AiChatProperties.class).getProvider()).isEqualTo("OPENAI"));
    }

    @Test
    void leavesOpenAiCompatibleGatewaysUnchanged() {
        context.withPropertyValues("jeecg.ai-chat.api-host=https://api.deepseek.com.example.org/v1")
                .run(ctx -> assertThat(ctx.getBean(AiChatProperties.class).getProvider()).isEqualTo("OPENAI"));
    }
}
