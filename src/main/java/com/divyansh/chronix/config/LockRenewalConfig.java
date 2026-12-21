
package com.divyansh.chronix.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

@Configuration
public class LockRenewalConfig {

    @Bean(destroyMethod = "shutdown")
    public ScheduledExecutorService lockRenewalExecutor() {
        return Executors.newScheduledThreadPool(2);
    }
}
