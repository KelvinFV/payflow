package com.payflow.outbox;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.support.ProducerListener;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
class OutboxConfig {

    /** O ouvinte padrão registra o conteúdo do evento a cada falha; quem avisa da falha é o KafkaStatus. */
    @Bean
    ProducerListener<Object, Object> silentProducerListener() {
        return new ProducerListener<>() {};
    }
}
