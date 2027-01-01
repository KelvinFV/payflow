package com.payflow.notification;

import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;

@Configuration
class NotificationConfig {

    private static final Logger log = LoggerFactory.getLogger(NotificationConfig.class);

    /**
     * Falha temporária: tenta a mesma mensagem para sempre, esperando de 1 s a 30 s. A espera mais os
     * 30 s de prazo por uma conexão do banco ficam longe do max.poll.interval.ms (5 min), e assim o
     * consumidor não é expulso do grupo.
     */
    @Bean
    DefaultErrorHandler kafkaErrorHandler() {
        ExponentialBackOff backOff = new ExponentialBackOff(1_000, 2);
        backOff.setMaxInterval(30_000);

        DefaultErrorHandler handler = new DefaultErrorHandler(backOff);
        // Nenhuma exceção é "definitiva" aqui: o que deve ser descartado já foi, no TransferEventListener
        handler.setClassifications(Map.of(), true);
        handler.setRetryListeners((message, ex, attempt) -> log.warn(
                "Falha temporária ao gravar notificações, tentativa {}: {} (tópico {}, partição {}, offset {})",
                attempt, rootName(ex), message.topic(), message.partition(), message.offset()));
        // O contêiner repetiria a falha com a pilha inteira a cada tentativa
        handler.setLogLevel(KafkaException.Level.DEBUG);
        return handler;
    }

    private static String rootName(Throwable ex) {
        // O Spring Kafka embrulha a exceção do consumidor
        return (ex.getCause() == null ? ex : ex.getCause()).getClass().getSimpleName();
    }
}
