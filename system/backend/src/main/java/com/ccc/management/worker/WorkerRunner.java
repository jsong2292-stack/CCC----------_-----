package com.ccc.management.worker;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("worker")
class WorkerRunner implements ApplicationRunner {

    private static final Logger LOGGER = LoggerFactory.getLogger(WorkerRunner.class);

    @Override
    public void run(ApplicationArguments args) {
        LOGGER.info("Worker role started; background tasks are not enabled in the engineering skeleton");
    }
}
