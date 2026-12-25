package com.psar.messaging.jobs;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.lang.annotation.*;

/** Keep the legacy path active unless both the broker and job migration are enabled. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Component
@ConditionalOnProperty(prefix = "app.messaging", name = {"enabled", "jobs-enabled"}, havingValue = "true")
public @interface QueuedJobs {}
