package com.ccc.management.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import com.ccc.management.CccManagementApplication;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

class WorkerRuntimeTest {

    @Test
    void startsWorkerWithoutWebServer() {
        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(
                        CccManagementApplication.class)
                .web(WebApplicationType.NONE)
                .profiles("worker")
                .properties("spring.main.banner-mode=off")
                .run()) {
            assertThat(context.getEnvironment().getProperty("app.runtime-role")).isEqualTo("worker");
            assertThat(context.getBeanNamesForType(org.springframework.web.context.WebApplicationContext.class))
                    .isEmpty();
        }
    }
}
