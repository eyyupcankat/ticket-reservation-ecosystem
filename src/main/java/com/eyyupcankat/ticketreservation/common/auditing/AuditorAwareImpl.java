package com.eyyupcankat.ticketreservation.common.auditing;

import org.springframework.data.domain.AuditorAware;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Enterprise implementation of {@link AuditorAware} providing current user audit information.
 * <p>
 * Defaults to "SYSTEM". When Spring Security with JWT is integrated in Stage 3,
 * this bean will resolve the authenticated organizer's email from SecurityContextHolder.
 */
@Component("auditorAware")
public class AuditorAwareImpl implements AuditorAware<String> {

    @Override
    public Optional<String> getCurrentAuditor() {
        return Optional.of("SYSTEM");
    }
}

