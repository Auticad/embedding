package it.embedding.ai;

import it.embedding.config.AppProperties;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
public class AiConfig {

    /** Solo in modalita' fake: embedding e chat locali (in modalita' openai li fornisce Spring AI). */
    @Bean
    @ConditionalOnProperty(name = "app.ai.mode", havingValue = "fake")
    EmbeddingModel fakeEmbeddingModel() {
        return new FakeEmbeddingModel();
    }

    @Bean
    @ConditionalOnProperty(name = "app.ai.mode", havingValue = "fake")
    ChatModel fakeChatModel() {
        return new FakeChatModel();
    }

    @Bean
    ChatClient chatClient(ChatModel chatModel) {
        return ChatClient.create(chatModel);
    }

    /** Pool dedicato all'ingestione: un upload alla volta per utente non blocca le richieste web. */
    @Bean(name = "ingestionExecutor")
    ThreadPoolTaskExecutor ingestionExecutor(AppProperties props) {
        ThreadPoolTaskExecutor ex = new ThreadPoolTaskExecutor();
        ex.setCorePoolSize(2);
        ex.setMaxPoolSize(2);
        ex.setQueueCapacity(20);
        ex.setThreadNamePrefix("ingest-");
        ex.initialize();
        return ex;
    }
}
