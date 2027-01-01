package com.payflow.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.ProducerFactory;

/** Nenhum cliente da api pode chegar ao Kafka de desenvolvimento durante os testes. */
class KafkaIsolationIT extends IntegrationTest {

    @Autowired
    private ProducerFactory<?, ?> producers;

    @Autowired
    private ConsumerFactory<?, ?> consumers;

    @Autowired
    private KafkaAdmin admin;

    @Test
    void everyClientUsesTheTestContainer() {
        for (Map<String, Object> config : List.of(producers.getConfigurationProperties(),
                consumers.getConfigurationProperties(), admin.getConfigurationProperties())) {
            Object servers = config.get("bootstrap.servers");
            assertThat(servers instanceof List<?> list ? list : List.of(servers))
                    .isEqualTo(List.of(proxiedKafkaServers()));
        }
        assertThat(proxiedKafkaServers()).doesNotEndWith(":9092");
    }
}
