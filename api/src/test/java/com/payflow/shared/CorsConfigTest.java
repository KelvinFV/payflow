package com.payflow.shared;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** A api não sobe com uma origem que liberaria mais do que o web. Não usa banco nem Kafka. */
class CorsConfigTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner().withUserConfiguration(CorsConfig.class);

    @ParameterizedTest
    @ValueSource(strings = {
        "*", "", "null", "http://*", "http://*.exemplo.com", "http://localhost:*",
        "http://localhost:3000,http://outro.exemplo", "http://localhost:3000 http://outro.exemplo",
        "http://localhost:3000/", "http://localhost:3000/contas", "localhost:3000", "ftp://localhost"
    })
    void refusesToStartWithAnythingButOneOrigin(String origin) {
        contextRunner.withPropertyValues("payflow.web.origin=" + origin).run(context ->
                assertThat(context).getFailure().rootCause().hasMessageContaining("PAYFLOW_WEB_ORIGIN"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://localhost:3000", "https://web.exemplo.com"})
    void startsWithOneOrigin(String origin) {
        contextRunner.withPropertyValues("payflow.web.origin=" + origin)
                .run(context -> assertThat(context).hasNotFailed());
    }
}
