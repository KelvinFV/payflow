package com.payflow.notification;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Consome o tópico de transferências. Retornar normalmente confirma a mensagem; o que nunca vai dar
 * certo é descartado aqui, e qualquer outra exceção é tentada de novo (veja NotificationConfig).
 */
@Component
class TransferEventListener {

    private static final Logger log = LoggerFactory.getLogger(TransferEventListener.class);

    private final NotificationService notificationService;

    TransferEventListener(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @KafkaListener(topics = "${payflow.kafka.topic}")
    void onMessage(ConsumerRecord<String, String> message) {
        try {
            notificationService.record(TransferEventParser.parse(message.value()));
        } catch (InvalidEventException ex) {
            discard(message, ex.getMessage());
        } catch (DataIntegrityViolationException _) {
            // Conta inexistente, por exemplo. A exceção traz SQL, então não vai para o log
            discard(message, "dados recusados pelo banco");
        }
    }

    private static void discard(ConsumerRecord<String, String> message, String reason) {
        log.warn("Evento descartado: {} (tópico {}, partição {}, offset {})",
                reason, message.topic(), message.partition(), message.offset());
    }
}
