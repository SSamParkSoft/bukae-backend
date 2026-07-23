package com.java.bukae.user.service.subscription;

import com.java.bukae.user.scheduler.SubscriptionRenewalScheduler;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class SubscriptionRenewalSchedulerTest {
    @Test
    void schedulerDelegatesToRenewalService() {
        SubscriptionRenewalService service = mock(SubscriptionRenewalService.class);
        SubscriptionRenewalScheduler scheduler = new SubscriptionRenewalScheduler(service);

        scheduler.run();

        verify(service).runOnce();
    }
}
