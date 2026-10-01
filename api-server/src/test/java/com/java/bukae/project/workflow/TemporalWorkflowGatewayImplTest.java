package com.java.bukae.project.workflow;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import io.temporal.client.WorkflowClient;
import org.junit.jupiter.api.Test;
import java.lang.reflect.InvocationTargetException;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class TemporalWorkflowGatewayImplTest {
    @Test void everyLegacyStartAndSignalFailsBeforeTemporalInteraction() {
        WorkflowClient client = mock(WorkflowClient.class);
        for (TemporalWorkflowGateway gateway : new TemporalWorkflowGateway[] {
                new TemporalWorkflowGatewayImpl(client, new TemporalWorkflowProperties()), new NoopTemporalWorkflowGateway() }) {
            for (var method : TemporalWorkflowGateway.class.getDeclaredMethods()) {
                if (method.getName().equals("cancelProject")) continue;
                assertThatThrownBy(() -> method.invoke(gateway, new Object[] { null }))
                        .isInstanceOf(InvocationTargetException.class)
                        .cause().isInstanceOfSatisfying(BusinessException.class,
                                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.PROJECT_EXECUTION_RETIRED));
            }
        }
        verifyNoInteractions(client);
    }
    @Test void disabledTemporalDoesNotPreventLocalCancellation() {
        assertThatCode(() -> new NoopTemporalWorkflowGateway().cancelProject(UUID.randomUUID())).doesNotThrowAnyException();
    }
}
