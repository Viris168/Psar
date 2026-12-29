package com.psar.ai.service.tool;

import com.psar.common.exception.ForbiddenException;
import com.psar.user.service.UserLookupService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class ActiveActorResolver implements Actor.Resolver {
    private final UserLookupService users;

    @Override
    public Actor requireActive(long userId) {
        String role = users.activeRole(userId).orElseThrow(ForbiddenException::accountDisabled);
        return new Actor(userId, Actor.Role.valueOf(role));
    }
}
