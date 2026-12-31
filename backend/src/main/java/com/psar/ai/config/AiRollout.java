package com.psar.ai.config;

import com.psar.ai.service.tool.Actor;
import com.psar.common.exception.ForbiddenException;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Restart-scoped pauses. Neither switch grants permissions or enables a provider. */
@ConfigurationProperties("app.ai.rollout")
public record AiRollout(boolean customerChatPaused, boolean purchaseProposalsPaused) {
    public void requireChat(Actor actor) {
        if (customerChatPaused && actor.role() == Actor.Role.CUSTOMER)
            throw new ForbiddenException("Customer chat paused");
    }

    public void requireProposals() {
        if (purchaseProposalsPaused)
            throw new ForbiddenException("Purchase proposals paused");
    }
}
