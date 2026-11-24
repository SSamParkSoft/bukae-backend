package com.java.bukae.user.service.subscription;

import com.java.bukae.user.scheduler.SubscriptionRenewalScheduler;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class SubscriptionRenewalSchedulerTest {
    @Test
    void schedulerEndsExpiredGiftsAndProcessesRenewals() {
        SubscriptionRenewalService renewal = mock(SubscriptionRenewalService.class);
        SubscriptionEndingService ending = mock(SubscriptionEndingService.class);
        SubscriptionRenewalScheduler scheduler = new SubscriptionRenewalScheduler(renewal, ending);

        scheduler.run();

        verify(ending).endDueGiftDeferredSubscriptions();
        verify(renewal).runOnce();
    }

    @Test
    void giftEndingFailureDoesNotSkipRenewals() {
        SubscriptionRenewalService renewal = mock(SubscriptionRenewalService.class);
        SubscriptionEndingService ending = mock(SubscriptionEndingService.class);
        doThrow(IllegalStateException.class).when(ending).endDueGiftDeferredSubscriptions();

        new SubscriptionRenewalScheduler(renewal, ending).run();

        verify(renewal).runOnce();
    }
}
