package com.payflow.shared;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** A api não sobe com uma lista de hosts que aceitaria qualquer nome. Não usa banco nem Kafka. */
class AllowedHostFilterTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            // O mesmo conversor da aplicação, que separa a lista pelas vírgulas
            .withInitializer(context -> context.getBeanFactory()
                    .setConversionService(ApplicationConversionService.getSharedInstance()))
            .withUserConfiguration(AllowedHostFilter.class);

    @ParameterizedTest
    @ValueSource(strings = {
        "*", "", ",", "localhost,*", "*.exemplo.com", "localhost,,127.0.0.1",
        "localhost:8080", "[::1]:8080", "::1", "http://localhost", "localhost/"
    })
    void refusesToStartWithAnythingButHostNames(String hosts) {
        contextRunner.withPropertyValues("payflow.web.allowed-hosts=" + hosts).run(context ->
                assertThat(context).getFailure().rootCause().hasMessageContaining("PAYFLOW_ALLOWED_HOSTS"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"localhost", "localhost,127.0.0.1,[::1]", "localhost, api.exemplo.com"})
    void startsWithHostNames(String hosts) {
        contextRunner.withPropertyValues("payflow.web.allowed-hosts=" + hosts)
                .run(context -> assertThat(context).hasNotFailed());
    }
}
