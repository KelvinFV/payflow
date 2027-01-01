package com.payflow.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.TransientDataAccessResourceException;

/**
 * O contexto compartilhado roda com o agendamento desligado. Aqui um contexto mínimo, só com o
 * agendador e um publicador de mentira, cobre o que falta; não usa banco nem Kafka.
 */
@ExtendWith(OutputCaptureExtension.class)
class OutboxSchedulerTest {

    private final OutboxPublisher publisher = mock(OutboxPublisher.class);

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(OutboxConfig.class, OutboxScheduler.class)
            .withBean(OutboxPublisher.class, () -> publisher)
            .withPropertyValues("payflow.outbox.interval=10ms");

    @Test
    void keepsPublishingAfterFailuresAndWarnsOncePerOutage(CapturedOutput log) {
        when(publisher.publishPending())
                .thenThrow(new TransientDataAccessResourceException("detalhe-interno"))
                .thenThrow(new TransientDataAccessResourceException("detalhe-interno"))
                .thenReturn(1)
                .thenThrow(new TransientDataAccessResourceException("detalhe-interno"))
                .thenReturn(0);

        contextRunner.run(context -> verify(publisher, timeout(20_000).atLeast(6)).publishPending());

        assertThat(log.getAll().lines().filter(line -> line.contains("Falha ao publicar"))).hasSize(2);
        assertThat(log.getAll()).doesNotContain("detalhe-interno");
    }

    @Test
    void canBeTurnedOff() {
        contextRunner.withPropertyValues("payflow.outbox.scheduler-enabled=false")
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(OutboxScheduler.class));
    }
}
