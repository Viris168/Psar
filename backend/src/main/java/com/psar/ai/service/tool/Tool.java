package com.psar.ai.service.tool;

import com.psar.common.exception.ForbiddenException;

/** Bind the capability and implementation on the server. Inputs contain no actor data. */
@FunctionalInterface
public interface Tool<I, O> {
    O execute(Actor actor, I input);

    static <I, O> Tool<I, O> guarded(Actor.Resolver resolver, Actor.Capability required, Tool<I, O> tool) {
        return (identity, input) -> {
            Actor current = resolver.requireActive(identity.userId());
            if (!current.allows(required)) throw new ForbiddenException("Tool unavailable");
            // Implementations must scope resource queries to the resolved actor.
            return tool.execute(current, input);
        };
    }
}
