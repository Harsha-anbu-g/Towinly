package com.towinly.common.seed;

import com.towinly.common.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DemoResetCoordinatorTest {

    @Test
    void aResetThatFailsIsTriedAgain() {
        DemoDataSeeder seeder = mock(DemoDataSeeder.class);
        UserRepository users = mock(UserRepository.class);
        UUID margaret = UUID.randomUUID();
        when(users.findIdsByEmailIn(any())).thenReturn(List.of(margaret));
        doThrow(new IllegalStateException("database is away")).doNothing().when(seeder).resetDemo();
        DemoResetCoordinator coordinator = new DemoResetCoordinator(seeder, users);
        ReflectionTestUtils.setField(coordinator, "resetEnabled", true);
        ReflectionTestUtils.setField(coordinator, "resetDelayMs", 20L);
        coordinator.start();
        try {
            coordinator.onDemoWrite(margaret);
            verify(seeder, timeout(3000).times(2)).resetDemo();
        } finally {
            coordinator.stop();
        }
    }
}
